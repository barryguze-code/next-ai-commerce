const {test}=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');const {JSDOM}=require('jsdom');
const source=fs.readFileSync('src/main/resources/static/js/collaboration-task-dates.js','utf8');
function fixture(fetch=async()=>{throw Error('No write expected');},{native=true}={}){
 const dom=new JSDOM('<body><dialog open id="contextual-thread-dialog"><button id="draft"><span>Due date</span></button><button data-edit-due data-thread-due data-review-id="r" data-due-date="2026-12-08" data-time-zone="America/Los_Angeles"><span>Due 12/08/26</span></button></dialog><div id="home"><div id="collaboration-due-editor" class="task-date-inline" hidden><form><input type="hidden" name="_csrf" value="test"><input type="date" name="dueDate"><input type="hidden" name="timeZone"><button type="submit">Save</button><button type="button" data-date-cancel>Cancel</button><p data-date-error hidden></p></form></div></div></body>');
 const w=dom.window;let pickerCalls=0;w.HTMLElement.prototype.showPopover=function(){this._open=true;};w.HTMLElement.prototype.hidePopover=function(){this._open=false;};const original=w.Element.prototype.matches;w.Element.prototype.matches=function(s){return s===':popover-open'?!!this._open:original.call(this,s);};if(native)w.HTMLInputElement.prototype.showPicker=function(){if(!this.closest('[popover]')?.matches(':popover-open'))throw Error('Native input must be rendered');pickerCalls++;};
 const context=vm.createContext({window:w,document:w.document,Intl,Date,Event:w.Event,setTimeout,innerWidth:1024,innerHeight:768,fetch,FormData:w.FormData,setInterval:()=>0});const shared=fs.readFileSync('src/main/resources/static/js/ux-components.js','utf8');vm.runInContext(shared.slice(shared.indexOf('// Explicit state adapters'),shared.indexOf('function installDialogDrag'))+'\nwindow.NextAiDialogs={registerDismissal};',context);vm.runInContext(source,context);w.document.dispatchEvent(new w.Event('DOMContentLoaded'));
 const editor=w.document.getElementById('collaboration-due-editor'),form=editor.querySelector('form');return {w,editor,form,input:form.elements.dueDate,api:w.CollaborationTaskDates,get pickerCalls(){return pickerCalls;},dom};
}
const tick=()=>new Promise(resolve=>setImmediate(resolve));
test('draft opens the existing native picker from its trigger and stages one ISO choice with no request',async()=>{
 const f=fixture(),trigger=f.w.document.getElementById('draft');let value;
 assert.equal(f.api.openDraft(trigger,{value:'2026-12-08',onSelect:date=>value=date}),true);assert.equal(f.pickerCalls,1);assert.equal(f.editor.parentElement.id,'contextual-thread-dialog');assert.equal(trigger.hidden,false);
 f.input.value='2026-12-09';f.input.dispatchEvent(new f.w.Event('change'));await tick();assert.equal(value,'2026-12-09');assert.equal(f.editor.hidden,true);assert.equal(f.editor.parentElement.id,'home');
});
test('unsupported native picker exposes the same short-date form in an anchored popup, not inline',async()=>{
 const f=fixture(undefined,{native:false}),trigger=f.w.document.getElementById('draft');let selected;
 f.api.openDraft(trigger,{onSelect:value=>selected=value});assert.equal(f.editor.matches(':popover-open'),true);assert.equal(f.editor.classList.contains('is-native-draft'),false);assert.notEqual(f.editor.previousElementSibling,trigger);
 f.input.value='2026-12-10';f.form.dispatchEvent(new f.w.Event('submit',{bubbles:true,cancelable:true}));await tick();assert.equal(selected,'2026-12-10');
});
test('existing task keeps explicit Save, CSRF and timezone and waits for authoritative success',async()=>{
 let posts=0,posted;const f=fixture(async(url,options)=>{posts++;posted={url,body:options.body};return{ok:true,status:200,json:async()=>({id:'r',dueDate:'2026-12-09',dueTimeZone:'America/Los_Angeles',status:'ACTIVE',dueAt:'2026-12-10T07:59:59Z'})};});
 const trigger=f.w.document.querySelector('[data-edit-due]');trigger.click();f.input.value='2026-12-09';f.input.dispatchEvent(new f.w.Event('change'));assert.equal(posts,0);assert.equal(trigger.querySelector('span').textContent,'Due 12/08/26');
 f.form.dispatchEvent(new f.w.Event('submit',{cancelable:true}));await tick();assert.equal(posts,1);assert.equal(posted.body.get('_csrf'),'test');assert.equal(posted.body.get('timeZone'),'America/Los_Angeles');assert.equal(posted.body.get('dueDate'),'2026-12-09');assert.equal(trigger.querySelector('span').textContent,'Due 12/09/26');assert.equal(f.editor.hidden,true);
});
test('lost acknowledgement preserves input, never retries POST and blocks a second save until refresh',async()=>{
 let posts=0;const f=fixture(async()=>{posts++;throw Error('Lost response');});f.w.document.querySelector('[data-edit-due]').click();f.input.value='2026-12-09';f.form.dispatchEvent(new f.w.Event('submit',{cancelable:true}));await tick();assert.equal(posts,1);assert.equal(f.input.value,'2026-12-09');assert.equal(f.form.querySelector('[type=submit]').disabled,true);assert.match(f.editor.querySelector('[data-date-error]').textContent,/Refresh the task/);f.form.dispatchEvent(new f.w.Event('submit',{cancelable:true}));await tick();assert.equal(posts,1);
});

test('native calendar pointer stays browser-owned until its change event stages the date',async()=>{
 const f=fixture(),trigger=f.w.document.getElementById('draft');let selected;f.w.NextAiDialogs.registerDismissal(f.w.document.getElementById('contextual-thread-dialog'),{canDismiss:()=>false,close:()=>assert.fail('Underlying draft must not close')});f.api.openDraft(trigger,{onSelect:value=>selected=value});
 const nativePointer=new f.w.MouseEvent('pointerdown',{bubbles:true,cancelable:true,button:0,clientX:200,clientY:250});f.editor.dispatchEvent(nativePointer);
 assert.equal(nativePointer.defaultPrevented,false);assert.equal(f.editor.matches(':popover-open'),true);
 f.input.value='2026-12-09';f.input.dispatchEvent(new f.w.Event('change'));await tick();assert.equal(selected,'2026-12-09');assert.equal(f.editor.hidden,true);
});
test('existing native calendar retarget belongs to its date surface while real outside dirty clicks stay guarded',()=>{
 const f=fixture();f.w.document.querySelector('[data-edit-due]').click();
 const cellPointer=new f.w.MouseEvent('pointerdown',{bubbles:true,cancelable:true,button:0,clientX:200,clientY:250});f.editor.dispatchEvent(cellPointer);
 assert.equal(cellPointer.defaultPrevented,false);assert.equal(f.editor.matches(':popover-open'),true);
 f.input.value='2026-12-09';f.input.dispatchEvent(new f.w.Event('change'));const outside=f.w.document.createElement('button');f.w.document.body.append(outside);
 const outsidePointer=new f.w.MouseEvent('pointerdown',{bubbles:true,cancelable:true,button:0,clientX:600,clientY:600});outside.dispatchEvent(outsidePointer);
 assert.equal(outsidePointer.defaultPrevented,true);assert.equal(f.editor.matches(':popover-open'),true);
});
