const {test}=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const {JSDOM}=require('jsdom');
const source=fs.readFileSync('src/main/resources/static/js/personal-collaboration.js','utf8');
test('confirmed move highlights only its two affected rows and clears each at one second',()=>{
 const dom=new JSDOM('<table><tbody id="root"><tr id="REVIEWa" data-card-id="REVIEWa"><td>A</td></tr><tr id="REVIEWb" data-card-id="REVIEWb"><td>B</td></tr><tr id="REVIEWc" data-card-id="REVIEWc"><td>C</td></tr></tbody></table>');
 let now=1000;const timers=new Map();let serial=0;
 const ctx=vm.createContext({window:dom.window,document:dom.window.document,root:dom.window.document.getElementById('root'),reorderHighlights:new Map(),reorderHighlightTimer:null,Date:{now:()=>now},getComputedStyle:dom.window.getComputedStyle,clearTimeout:id=>timers.delete(id),setTimeout:(fn,delay)=>{timers.set(++serial,{fn,delay});return serial;}});
 vm.runInContext(source.slice(source.indexOf('    function paintReorderHighlights'),source.indexOf('    async function reorder'))+'\nwindow.confirm=confirmReorderHighlight;window.paint=paintReorderHighlights;',ctx);
 const row=id=>dom.window.document.getElementById('REVIEW'+id),active=id=>row(id).classList.contains('personal-priority-saved');
 assert.equal(active('a'),false);dom.window.confirm({type:'REVIEW',id:'a'},{type:'REVIEW',id:'b'});
 assert.equal(active('a'),true);assert.equal(active('b'),true);assert.equal(active('c'),false);
 now=1500;dom.window.confirm({type:'REVIEW',id:'b'},{type:'REVIEW',id:'c'});now=2000;dom.window.paint();
 assert.equal(active('a'),false);assert.equal(active('b'),true);assert.equal(active('c'),true);
 now=2500;dom.window.paint();assert.equal(active('b'),false);assert.equal(active('c'),false);
});
