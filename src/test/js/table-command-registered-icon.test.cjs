const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs');const {JSDOM}=require('jsdom');
const src=fs.readFileSync('src/main/resources/static/js/table-data-tools.js','utf8');const block=src.slice(src.indexOf('function presentTableCommands(group)'),src.indexOf('// Local prototype:'));
const icons=fs.readFileSync('src/main/resources/static/js/platform-icons.js','utf8');
for(const late of [false,true])test('explicit registered table action uses professional theme treatment; legacy artwork is preserved'+(late?' with late icon initialization':''),async()=>{
 const dom=new JSDOM('<html data-theme="dark"><body><div id="group"><button data-action-icon="action:settings" data-action-image="/images/platform/actions/settings.svg">Virtual Inventory Config</button><button data-preserve-platform-art data-action-image="/images/platform/table/rp-refresh.png">Refresh FBA inventory</button></div></body></html>',{runScripts:'outside-only'}),w=dom.window;
 if(!late)w.eval(icons);w.eval(block+'\npresentTableCommands(document.getElementById("group"));');if(late)w.eval(icons);await new Promise(r=>setImmediate(r));
 const gear=w.document.querySelector('[data-action-icon] img');assert.equal(gear.dataset.platformIcon,'action:settings');assert.equal(gear.classList.contains('professional-action-art'),true);assert.match(gear.src,/actions\/settings\.svg/);
 const legacy=w.document.querySelector('button:not([data-action-icon]) img');assert.equal(legacy.dataset.platformIcon,undefined);assert.match(legacy.src,/rp-refresh\.png/);assert.equal(w.document.querySelectorAll('.table-action-label').length,2);w.close();
});
