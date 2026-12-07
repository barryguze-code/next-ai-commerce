const {test}=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const {JSDOM}=require('jsdom');
const source=fs.readFileSync('src/main/resources/static/js/ux-components.js','utf8');
function fixture(){
 const dom=new JSDOM('<body><details open id="filter"><summary>Filters</summary><input id="field" value="original"><input type="search" id="search"><button aria-controls="portal">Options</button></details><div id="portal"><button id="option">Choice</button></div><button id="outside">Outside action</button></body>');
 const w=dom.window,context=vm.createContext({window:w,document:w.document,Event:w.Event,setTimeout});
 vm.runInContext(source.slice(source.indexOf('// Explicit state adapters'),source.indexOf('function installDialogDrag'))+'\nwindow.api={registerDismissal,trackClean};',context);
 const el=id=>w.document.getElementById(id),pointer=target=>{target.dispatchEvent(new w.MouseEvent('pointerdown',{bubbles:true,cancelable:true,button:0,clientX:500,clientY:500}));target.dispatchEvent(new w.MouseEvent('click',{bubbles:true,cancelable:true,button:0}));};
 return {w,el,pointer,api:w.api};
}
test('untouched panel closes outside and consumes the underlying action click',()=>{
 const f=fixture();let activated=0;f.el('outside').onclick=()=>activated++;
 f.api.registerDismissal(f.el('filter'),{canDismiss:()=>true,close:()=>f.el('filter').open=false});
 f.pointer(f.el('outside'));assert.equal(f.el('filter').open,false);assert.equal(activated,0);
});
test('dirty or pending panels remain open and never submit underneath',()=>{
 const f=fixture();let busy=false,dirty=true,activated=0;f.el('outside').onclick=()=>activated++;
 f.api.registerDismissal(f.el('filter'),{canDismiss:()=>!dirty&&!busy,close:()=>f.el('filter').open=false});
 f.pointer(f.el('outside'));assert.equal(f.el('filter').open,true);dirty=false;busy=true;
 f.pointer(f.el('outside'));assert.equal(f.el('filter').open,true);assert.equal(activated,0);
});
test('portalled aria-controls child is inside, and an upper surface protects lower layers',()=>{
 const f=fixture();f.api.registerDismissal(f.el('filter'),{canDismiss:()=>true,close:()=>f.el('filter').open=false});
 f.pointer(f.el('option'));assert.equal(f.el('filter').open,true);
 f.api.registerDismissal(f.el('portal'),{isOpen:()=>true,canDismiss:()=>true,close:()=>{throw Error('inside must not close');}});
 f.pointer(f.el('option'));assert.equal(f.el('filter').open,true);
});
test('captured form baseline detects a restored edit and ignores search-only text',()=>{
 const f=fixture();let pending=false;
 f.api.trackClean(f.el('filter'),{canDismiss:()=>!pending,close:()=>f.el('filter').open=false});
 f.el('field').value='edited';f.pointer(f.el('outside'));assert.equal(f.el('filter').open,true);
 f.el('field').value='original';f.el('search').value='find';pending=true;f.pointer(f.el('outside'));assert.equal(f.el('filter').open,true);
 pending=false;f.pointer(f.el('outside'));assert.equal(f.el('filter').open,false);
});
