const {test}=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),{JSDOM}=require('jsdom');
const source=fs.readFileSync('src/main/resources/static/js/personal-collaboration.js','utf8');
function fixture(accounts=2){
 const w=new JSDOM(`<main><details><summary class="context-switcher"><img class="context-brand-logo"><span data-collaboration-scope-initials></span><b id="collaboration-scope-label"></b><small id="collaboration-scope-caption"></small></summary><button data-collaboration-account="" data-name="All accounts"></button><button data-collaboration-account="a" data-name="Alpha" data-initials="AL" data-logo="/alpha.png"></button><button data-collaboration-account="a" data-collaboration-store="s1" data-name="Store One" data-logo="/alpha.png" data-initials="AL"></button>${accounts>1?'<button data-collaboration-account="b" data-name="Beta" data-initials="BE"></button>':''}</details><button class="personal-scope-toggle"><img><span class="personal-scope-initials"></span></button><div id="personal-columns"></div></main>`).window;
 const root=w.document.querySelector('main'),f=vm.createContext({root,account:{value:'a'},store:'s1',scope:'ASSIGNED',allowedAccounts:new Map(accounts>1?[['a','Alpha'],['b','Beta']]:[['a','Alpha']]),selectedAccounts:new Set(['a']),selectedAssignees:new Set(),selectedParticipants:new Set(),busy:false,pointerDrag:null,peopleFilterRequest:0,scopePeopleNotice:'',status:{},save(){},peopleScopeStamp(){return f.account.value+'|'+f.store;},load:async()=>true});
 vm.runInContext(source.slice(source.indexOf('    let returnScope=null;'),source.indexOf('    function personChips(')),f);
 vm.runInContext(source.slice(source.indexOf('    async function changeScope('),source.indexOf('    const selectedScope=')),f);
 const button=root.querySelector('[data-collaboration-store]');f.scopeIdentity(button);return{f,w,root,toggle:root.querySelector('.personal-scope-toggle')};
}
test('pressed account releases to All and restores exact store through the same selector',async()=>{
 const {f,w,root,toggle}=fixture();assert.equal(toggle.getAttribute('aria-pressed'),'true');assert.equal(toggle.querySelector('img').getAttribute('src'),'/alpha.png');
 await toggle.onclick();await new Promise(setImmediate);assert.equal(f.account.value,'');assert.equal(f.store,'');assert.equal(toggle.getAttribute('aria-pressed'),'false');assert.equal(toggle.querySelector('img').getAttribute('src'),'/images/next-ai-mark-transparent.png');assert.equal(root.querySelector('#collaboration-scope-label').textContent,'All accounts');
 await toggle.onclick();await new Promise(setImmediate);assert.equal(f.account.value,'a');assert.equal(f.store,'s1');assert.equal(toggle.getAttribute('aria-pressed'),'true');assert.match(toggle.getAttribute('aria-label'),/Alpha · Store One/);w.close();
});
test('top-right choice replaces return target; missing logo uses initials; one account hides toggle',async()=>{
 const {f,w,root,toggle}=fixture();await f.changeScope(root.querySelector('[data-collaboration-account=""]'));await f.changeScope(root.querySelector('[data-collaboration-account="b"]'));assert.equal(toggle.querySelector('img').hidden,true);assert.equal(toggle.querySelector('span').textContent,'BE');await f.changeScope(root.querySelector('[data-collaboration-account=""]'));toggle.onclick();await new Promise(setImmediate);assert.equal(f.account.value,'b');assert.equal(f.store,'');w.close();const one=fixture(1);assert.equal(one.toggle.hidden,true);one.w.close();
});
test('failed scope read keeps old results hidden; overlapping reads cannot reveal stale table',async()=>{
 const {f,w,root}=fixture();f.load=async()=>{throw Error('read failed');};await f.changeScope(root.querySelector('[data-collaboration-account=""]'));assert.equal(root.querySelector('#personal-columns').hidden,true);assert.match(f.status.textContent,/could not be loaded/);
 const pending=[];f.load=()=>new Promise(resolve=>pending.push(resolve));const first=f.changeScope(root.querySelector('[data-collaboration-account="a"]'));const second=f.changeScope(root.querySelector('[data-collaboration-account="b"]'));pending[0]();await first;assert.equal(root.querySelector('#personal-columns').hidden,true);pending[1]();await second;assert.equal(root.querySelector('#personal-columns').hidden,false);assert.equal(f.account.value,'b');w.close();
});
test('initial selected workspace overrides saved All account mode without modifying tab selection',()=>{
 const f=vm.createContext({account:{value:''},store:'',root:{dataset:{workspaceAccount:'a',workspaceStore:'s1'}}});const start=source.indexOf('    if(root.dataset.workspaceAccount){');vm.runInContext(source.slice(start,source.indexOf('\n',start)),f);assert.equal(f.account.value,'a');assert.equal(f.store,'s1');
});
test('header composition retains the same scope button inside the frame before Active',()=>{
 const template=fs.readFileSync('src/main/resources/templates/personal-collaboration.html','utf8'),nav=template.match(/<nav data-table-tabs[\s\S]*?<\/nav>/)[0];
 const w=new JSDOM(`<main data-header-pilot="collaboration"><header class="workspace-header"><div><h1>Collaborate</h1></div></header><section class="data-card"><header class="card-toolbar">${nav}</header><div class="table-standard-toolbar"><div class="table-widget-tools"><details class="table-filter-control"></details></div></div><div class="table-header-tabs"></div></section></main>`).window;
 const button=w.document.querySelector('.personal-scope-toggle');let clicks=0;button.onclick=()=>clicks++;
 w.NextAiTablePrepaint={canPresent:()=>true};w.NextAiTableWidget={presentControlRow(){}};
 const context=vm.createContext({window:w,document:w.document,MutationObserver:class{observe(){}},requestAnimationFrame:()=>{}});vm.runInContext(fs.readFileSync('src/main/resources/static/js/header-pilot.js','utf8'),context);w.NextAiHeaderPilot.refresh();
 assert.equal(button.parentElement,w.document.querySelector('.collaboration-view-tabs'));assert.equal(button.nextElementSibling.textContent,'Active');assert.equal(w.document.querySelectorAll('.personal-scope-toggle').length,1);button.click();assert.equal(clicks,1);w.close();
});

test('one scope button follows the selected title without rebuilding links or taking link focus',()=>{
 const {f,w,root,toggle}=fixture();const nav=w.document.createElement('nav');root.append(nav);nav.append(toggle);
 for(const value of ['ACTIVE','ASSIGNED','PRIVATE','CLOSED']){const a=w.document.createElement('a');a.href='#'+value;a.dataset.personalScope=value;a.textContent=value;nav.append(a);}
 const original=[...nav.querySelectorAll('a')];let clicks=0;toggle.onclick=()=>clicks++;
 for(const value of ['ASSIGNED','PRIVATE','CLOSED','ACTIVE']){f.scope=value;const chosen=nav.querySelector('[data-personal-scope="'+value+'"]');chosen.focus();f.placeScopeToggle();assert.equal(toggle.nextElementSibling,chosen);assert.equal(w.document.activeElement,chosen);assert.equal(nav.querySelectorAll('.personal-scope-paired').length,1);assert.deepEqual([...nav.querySelectorAll('a')],original);}
 toggle.click();assert.equal(clicks,1);assert.equal(root.querySelectorAll('.personal-scope-toggle').length,1);w.close();
});
