/* Purchasing plans are internal records; no vendor requests or stock movements. */
(()=>{
 'use strict';
 if(typeof document==='undefined')return;
 document.querySelectorAll('[data-po-remove]').forEach(button=>{if(window.NextAiIcons?.create)button.replaceChildren(window.NextAiIcons.create('action:listRemove'));});
 const rows=[...document.querySelectorAll('[data-replenishment-row]')],basket=new Map();
 let legacyZeroRows=false;
 const $=s=>document.querySelector(s),text=(tag,value)=>{const n=document.createElement(tag);n.textContent=value;return n;};
 const formatCases=value=>Number.isInteger(value)?String(value):value>0&&value<0.005?value.toFixed(8).replace(/0+$/,''):value.toFixed(2);
 const money=(value,currency='USD')=>new Intl.NumberFormat('en-US',{style:'currency',currency}).format(value);
 const scope=$('[data-basket-scope]')?.dataset.basketScope;
 const displayCases=value=>value>0&&value<0.01?'<0.01':(Math.abs(value*100-Math.round(value*100))>0.000001?'≈ ':'')+new Intl.NumberFormat(undefined,{maximumFractionDigits:2}).format(value);
 function updateDemand(row){const total=row.querySelector('[data-demand-total]'),pack=Number(row.dataset.pack),units=Number(total?.dataset.demandUnits);if(total&&Number.isFinite(units)&&Number.isFinite(pack)&&pack>0){total.textContent=displayCases(units/pack)+' '+(units/pack===1?'case':'cases');total.setAttribute('aria-label',units+' units / '+pack+' units per case = '+(units/pack)+' cases');}}
 rows.forEach(updateDemand);
 const storageKey=scope?'replenishment-basket:v1:'+scope:null;
 let noticeTimer;function showNotice(message,transient=false){clearTimeout(noticeTimer);const notice=$('.rp-notice');if(!notice)return;notice.textContent=message;notice.hidden=!message;if(message&&transient)noticeTimer=setTimeout(()=>{notice.hidden=true;notice.textContent='';},5000);}
 function persistBasket(){try{if(storageKey)sessionStorage.setItem(storageKey,JSON.stringify([...basket.values()]));}catch{showNotice('Browser storage is unavailable. Keep this page open to retain your basket.');}}
 try{const saved=storageKey?JSON.parse(sessionStorage.getItem(storageKey)||'[]'):[];
  if(Array.isArray(saved))saved.forEach(item=>{if(item&&typeof item.id==='string'&&Number.isFinite(item.pack)&&item.pack>0&&Number.isSafeInteger(item.each)&&item.each>=0){if(item.each===0)legacyZeroRows=true;else basket.set(item.id,item);}});
 }catch{/* A damaged or unavailable browser cache must not prevent planning. */}
 const expanded=new Map(),collapsedControls=new Map(),detailRequests=new Map();let pageGeneration=0,pageRequest=null,pageSequence=0,committedUrl=typeof location==='undefined'?'':location.href;
 function initializeSkuControls(){
  if(!document.querySelector('main[data-purchasing-status="other"]'))return;
  for(const parent of rows){const button=parent.querySelector('[data-sku-details-url]');if(!button||collapsedControls.has(parent.dataset.item))continue;const control=document.createElement('tr'),cell=document.createElement('td');control.className='rp-toggle-row';cell.colSpan=parent.cells.length;control.append(cell);cell.append(button);button.setAttribute('aria-expanded','false');button.setAttribute('aria-controls','rp-skus-'+parent.dataset.item);button.setAttribute('aria-label','Expand SKU rows');button.title='Expand SKU rows';collapsedControls.set(parent.dataset.item,{parent,control});parent.after(control);}
  syncDetails();
 }
 let skuLayoutFrame=0;
 const observedSkuHeaders=new WeakSet(),skuLayoutObserver=typeof ResizeObserver==='undefined'?null:new ResizeObserver(queueSkuLayout);
 function queueSkuLayout(){if(skuLayoutFrame)return;skuLayoutFrame=requestAnimationFrame(()=>{skuLayoutFrame=0;expanded.forEach(({parent,section,child})=>{if(parent.isConnected&&!child.hidden&&!section.hidden)syncSkuColumns(parent,section);});});}
 function syncSkuColumns(parent,section){
  const table=parent.closest('table'),grid=section.querySelector('[data-purchasing-sku-layout]');if(!table?.tHead||!grid)return;
  const bounds=grid.getBoundingClientRect();if(bounds.width<=0)return;
  const headers=[...table.tHead.rows[0].cells].filter(cell=>!cell.hidden&&cell.getBoundingClientRect().width>0);
  for(const header of headers){if(skuLayoutObserver&&!observedSkuHeaders.has(header)){observedSkuHeaders.add(header);skuLayoutObserver.observe(header);}}
  const tracks=headers.map(cell=>{const box=cell.getBoundingClientRect();return Math.max(0,Math.min(bounds.right,box.right)-Math.max(bounds.left,box.left));});
  const widths=tracks.map(width=>width.toFixed(3)+'px').join(' ');if(grid.style.getPropertyValue('--rp-sku-tracks')!==widths)grid.style.setProperty('--rp-sku-tracks',widths);
  let identityEnd=0;while(identityEnd<headers.length&&['record-context','product','vendor'].includes(headers[identityEnd].dataset.column))identityEnd++;
  const product=headers.findIndex((cell,index)=>cell.dataset.column==='product'&&tracks[index]>0),fallback=headers.reduce((best,cell,index)=>['record-context','vendor'].includes(cell.dataset.column)&&tracks[index]>(tracks[best]||0)?index:best,-1);let identityStart=0;if(product<0||product>=identityEnd||!tracks.slice(0,identityEnd).some(width=>width>0)){identityStart=product>=0?product:Math.max(0,fallback);identityEnd=identityStart+1;}
  const mapping={available:'level',stock:'availability',demand:'demand',profit:'suggested',price:'recommendation'};
  for(const row of grid.querySelectorAll('.rp-sku-line')){
   const cells=[...row.children].filter(cell=>cell.hasAttribute('data-sku-column'));
   for(const cell of cells){const key=cell.dataset.skuColumn,index=key==='identity'?identityStart:headers.findIndex(header=>header.dataset.column===mapping[key]),hidden=index<0||key!=='identity'&&tracks[index]<=0;if(cell.hidden!==hidden)cell.hidden=hidden;const column=key==='identity'?(identityStart+1)+' / '+(identityEnd+1):String(index+1);if(!hidden&&cell.style.gridColumn!==column)cell.style.gridColumn=column;}
   const order=cell=>cell.dataset.skuColumn==='identity'?identityStart:headers.findIndex(header=>header.dataset.column===mapping[cell.dataset.skuColumn]);
   const sorted=[...cells].sort((a,b)=>order(a)-order(b));if(sorted.some((cell,index)=>cell!==cells[index]))row.append(...sorted);
  }
 }
 window.addEventListener('resize',queueSkuLayout,{passive:true});
 function syncDetails(){collapsedControls.forEach(({parent,control},id)=>{if(expanded.has(id))return;const hidden=parent.hidden||parent.classList.contains('table-data-hidden')||parent.style.display==='none';if(control.hidden!==hidden)control.hidden=hidden;if(parent.nextElementSibling!==control)parent.after(control);const span=parent.closest('table').tHead.rows[0].cells.length;if(control.cells[0].colSpan!==span)control.cells[0].colSpan=span;const stripe=parent.dataset.tableStripe==='even'?'var(--table-stripe-even)':'var(--table-stripe-odd)';if(control.style.getPropertyValue('--table-row-surface')!==stripe)control.style.setProperty('--table-row-surface',stripe);});expanded.forEach(({parent,control,child,section})=>{
  const stripe=parent.dataset.tableStripe==='even'?'var(--table-stripe-even)':'var(--table-stripe-odd)';
  if(control.style.getPropertyValue('--table-row-surface')!==stripe)control.style.setProperty('--table-row-surface',stripe);
  if(parent.nextElementSibling!==control)parent.after(control);
  if(control.nextElementSibling!==child)control.after(child);
  const parentHidden=parent.hidden||parent.classList.contains('table-data-hidden')||parent.style.display==='none';
  if(control.hidden!==parentHidden)control.hidden=parentHidden;
  const hide=section.hidden||parentHidden;
  if(child.hidden!==hide)child.hidden=hide;
  const span=parent.closest('table').tHead.rows[0].cells.length;
  if(child.cells[0].colSpan!==span)child.cells[0].colSpan=span;
  if(control.cells[0].colSpan!==span)control.cells[0].colSpan=span;
 });queueSkuLayout();}
 const body=document.querySelector('[data-table-widget="replenishment-draft"] tbody')||rows[0]?.parentElement;
 if(body)new MutationObserver(syncDetails).observe(body,{childList:true,subtree:true,attributes:true,attributeFilter:['class','hidden','style','data-table-stripe']});
 function toggleSkus(id){
  const parent=rows.find(row=>row.dataset.item===id);if(!parent)return;let section=document.getElementById('rp-skus-'+id);const detailUrl=(parent.querySelector('[data-sku-details-url]')||collapsedControls.get(id)?.control.querySelector('[data-sku-details-url]'))?.dataset.skuDetailsUrl;
  if(!section&&detailUrl){section=document.createElement('section');section.id='rp-skus-'+id;section.className='rp-sku-details';section.dataset.rpSales='';section.hidden=true;document.body.append(section);}if(!section)return;
  if(!expanded.has(id)){
   const child=document.createElement('tr'),cell=document.createElement('td'),control=collapsedControls.get(id)?.control||document.createElement('tr'),controlCell=control.cells[0]||document.createElement('td');
   child.className='rp-detail-row';control.className='rp-toggle-row';
   cell.colSpan=controlCell.colSpan=parent.cells.length;
   if(!controlCell.parentElement)control.append(controlCell);const toggle=parent.querySelector('.rp-sku-toggle');if(toggle)controlCell.append(toggle);
   child.append(cell);cell.append(section);expanded.set(id,{parent,control,child,section});
  }
  section.hidden=!section.hidden;
  document.querySelectorAll('[data-skus-open]').forEach(button=>{if(button.dataset.skusOpen===id){button.setAttribute('aria-expanded',String(!section.hidden));button.setAttribute('aria-controls',section.id);button.setAttribute('aria-label',section.hidden?'Expand SKU rows':'Collapse SKU rows');button.setAttribute('title',section.hidden?'Expand SKU rows':'Collapse SKU rows');}});
  syncDetails();if(!section.hidden&&detailUrl&&!section.dataset.detailsLoaded)loadSkuDetails(parent,section,detailUrl);
 }
 async function loadSkuDetails(parent,section,url){
  const id=parent.dataset.item;if(detailRequests.has(id))return;const controller=new AbortController(),generation=pageGeneration;detailRequests.set(id,controller);section.setAttribute('aria-busy','true');const message=text('small','Loading SKU details…');message.className='cell-note';message.setAttribute('role','status');section.replaceChildren(message);const timer=setTimeout(()=>controller.abort(),15000);
  try{const target=new URL(url,location.href);if(target.origin!==location.origin||target.pathname!=='/app/inventory/replenishment/items/'+id+'/skus')throw Error('Invalid product request.');const response=await fetch(target,{signal:controller.signal,cache:'no-store',credentials:'same-origin',headers:{Accept:'text/html'}});if(!response.ok||response.redirected)throw Error('SKU details could not be loaded.');const doc=new DOMParser().parseFromString(await response.text(),'text/html'),incoming=doc.querySelector('.rp-sku-details');if(!incoming||incoming.dataset.detailsScope!==scope||incoming.dataset.detailsItem!==id)throw Error('Workspace or product changed.');if(generation!==pageGeneration||!parent.isConnected||!section.isConnected)return;section.replaceChildren(...incoming.childNodes);section.dataset.detailsLoaded='true';window.NextAiTableWidget?.prepareMetrics?.(section);window.NextAiPlatformControls?.enhance(section);syncDetails();}
  catch(error){if(generation!==pageGeneration||!parent.isConnected||!section.isConnected)return;message.textContent='Could not load SKU details. ';const retry=text('button','Retry');retry.type='button';retry.className='text-button';retry.dataset.skuRetry=id;section.replaceChildren(message,retry);}
  finally{clearTimeout(timer);if(detailRequests.get(id)===controller)detailRequests.delete(id);section.removeAttribute('aria-busy');}
 }
 function settings(section){if(section==='vendors'){document.dispatchEvent(new CustomEvent('rp:vendors-open'));return;}$('#rp-settings').showModal();window.NextAiStandardTables?.enhance();document.getElementById('rp-'+section)?.scrollIntoView({block:'start'});}
 const metaKey=storageKey?storageKey+':plan':null;
 const defaultPlanName=()=>{const d=new Date();return 'PO-'+[d.getMonth()+1,d.getDate(),d.getFullYear()%100].map(n=>String(n).padStart(2,'0')).join('')+'-'+[d.getHours(),d.getMinutes()].map(n=>String(n).padStart(2,'0')).join('')+'-Draft';};
 let plan={id:null,revision:0,name:defaultPlanName(),createdAt:null,status:'DRAFT'},busy=false;
 try{const saved=JSON.parse(sessionStorage.getItem(metaKey)||'null');if(saved&&typeof saved.name==='string'&&['DRAFT','SUBMITTED'].includes(saved.status)&&Number.isSafeInteger(saved.revision)&&saved.revision>=0)plan=saved;}catch{}
 if(!plan.id&&['Suggested PO','Purchase plan'].includes(plan.name))plan.name=defaultPlanName();
 const persistPlan=()=>{try{if(metaKey)sessionStorage.setItem(metaKey,JSON.stringify({...plan,localDirty:typeof dirty!=='undefined'&&dirty}));}catch{}};
 const initialKey=storageKey?storageKey+':suggested-initialized':null;
 let initialized=!!basket.size||!!plan.id;
 try{initialized=initialized||sessionStorage.getItem(initialKey)==='1';}catch{}
 // Current zero edits remove a line. Legacy placeholder rows are not an edited draft.
 if(legacyZeroRows&&!basket.size&&!plan.id)initialized=false;
 function markInitialized(){initialized=true;try{if(initialKey)sessionStorage.setItem(initialKey,'1');}catch{}}
 if(initialized)markInitialized();
 let dirty=plan.localDirty===true,saveFailed=false,savePrompted=false,saving=false,autoSaveTimer;
 const hasSavedPo=()=>Boolean(plan.id&&plan.revision>0);
 let cleanState=null;try{cleanState=JSON.parse(sessionStorage.getItem(metaKey+':clean')||'null');}catch{}
 function rememberCleanPo(){cleanState={plan:{...plan,localDirty:false},items:[...basket.values()].map(i=>({...i}))};try{sessionStorage.setItem(metaKey+':clean',JSON.stringify(cleanState));}catch{}}
 async function discardPoEdits(){busy=true;controls();try{let restored;
  if(hasSavedPo()){const saved=await api('/'+plan.id);if(saved.id!==plan.id||!['DRAFT','SUBMITTED'].includes(saved.status)||!Number.isSafeInteger(saved.revision)||saved.revision<1||!Array.isArray(saved.lines)||!saved.lines.every(i=>typeof i.id==='string'&&Number.isFinite(i.pack)&&i.pack>0&&Number.isSafeInteger(i.each)&&i.each>0))throw Error('Saved PO could not be restored. Your changes are retained.');restored={plan:{id:saved.id,name:saved.name,status:saved.status,revision:saved.revision,createdAt:saved.createdAt,pos:saved.pos},items:saved.lines};}
  else restored=cleanState&&!cleanState.plan?.id&&Array.isArray(cleanState.items)?cleanState:{plan:{id:null,revision:0,name:defaultPlanName(),createdAt:null,status:'DRAFT'},items:[]};
  plan={...restored.plan};basket.clear();restored.items.forEach(i=>basket.set(i.id,{...i}));dirty=false;saveFailed=false;savePrompted=false;rememberCleanPo();basketView();return true;
 }catch(error){showNotice(error.message||'Changes could not be discarded. Your current PO is retained.');return false;}finally{busy=false;controls();}}

 const validSavedName=name=>typeof name==='string'&&name.trim().length>0&&name.trim().length<=160&&!/draft/i.test(name);
 function updatePoIdentity(){const name=$('[data-current-po-name]'),state=$('[data-current-po-state]');if(name)name.textContent=hasSavedPo()?plan.name:"Initial suggestions";const save=$('[data-po-title-save]');if(save){save.hidden=false;save.setAttribute('aria-label',hasSavedPo()?'PO updates save automatically':'Save PO');save.title=hasSavedPo()?'Updates save automatically':'Save PO';}if(save)save.disabled=hasSavedPo()||busy||readOnly()||!basket.size||$('#rp-basket')?.dataset.planCanEdit==='false';const add=$('[data-po-add-item]');if(add)add.disabled=busy||readOnly()||$('#rp-basket')?.dataset.planCanEdit==='false';const status=busy?(saving?'Saving…':'Updating…'):saveFailed?'Not saved · retry':readOnly()?'Submitted · read-only':hasSavedPo()?(dirty?'Unsaved changes':'Saved'):'Not saved';if(state&&state.textContent!==status)state.textContent=status;}
 function promptPoName(){const dialog=$('#rp-name-po');if(!dialog)return;const input=$('[data-po-save-name]');if(!dialog.open){input.value=plan.name.replace(/draft/ig,'').replace(/[-\s]+$/,'').trim();$('[data-po-name-error]').textContent='';dialog.showModal();input.focus();input.select();}savePrompted=true;}
 function commitPoEdit(){dirty=true;persistPlan();updatePoIdentity();if(!hasSavedPo()){if(!savePrompted)promptPoName();return;}clearTimeout(autoSaveTimer);autoSaveTimer=setTimeout(()=>savePlan(false),250);}
 $('[data-po-name-form]')?.addEventListener('submit',async event=>{event.preventDefault();const input=$('[data-po-save-name]');if(!validSavedName(input.value)){input.setCustomValidity('Choose a PO name without “Draft”.');input.reportValidity();return;}input.setCustomValidity('');plan.name=input.value.trim();$('[data-plan-name]').value=plan.name;const button=event.target.querySelector('[type=submit]');button.disabled=true;try{await savePlan(false);}finally{button.disabled=false;}});
 $('[data-po-save-name]')?.addEventListener('input',event=>event.target.setCustomValidity(''));
 document.addEventListener('wheel',event=>{if(event.target.matches('[data-po-cases],.rp-basket-line input[type=number]'))event.preventDefault();},{passive:false});
 document.addEventListener('click',event=>{document.querySelectorAll('.rp-case-edit[open]').forEach(editor=>{if(editor.contains(event.target)||editor.querySelector('form')?.dataset.saving==='true')return;const row=editor.closest('[data-replenishment-row]'),input=editor.querySelector('[name=units]');if(input)input.value=row.dataset.pack;editor.open=false;});});
 document.addEventListener('keydown',event=>{if(event.key!=='Escape')return;const editor=event.target.closest('.rp-case-edit[open]');if(editor&&editor.querySelector('form')?.dataset.saving!=='true'){editor.open=false;editor.querySelector('summary').focus();}});
 let navigatingAway=false;
 document.addEventListener('click',async event=>{const link=event.target.closest('a[href]');if(!dirty||!link||event.defaultPrevented||event.button!==0||event.metaKey||event.ctrlKey||event.shiftKey||event.altKey||link.target==='_blank'||link.hasAttribute('download'))return;const target=new URL(link.href,location.href);if(target.origin!==location.origin||target.href===location.href||target.hash&&target.pathname===location.pathname&&target.search===location.search)return;event.preventDefault();event.stopImmediatePropagation();if(navigatingAway||busy)return;navigatingAway=true;clearTimeout(autoSaveTimer);try{const accepted=window.NextAiConfirm&&await window.NextAiConfirm({title:'Leave unsaved PO changes?',message:'Leave this page without saving? Your saved POs will not be changed.',accept:'Discard changes',cancel:'Stay'});if(!accepted||!await discardPoEdits())return;if(ownsPage(target))await loadOtherPage(target);else location.assign(target.href);}finally{navigatingAway=false;}},true);
 window.addEventListener('beforeunload',event=>{if(dirty){event.preventDefault();event.returnValue='';}});
 async function initializePoView(){
  if(!$('#rp-basket')||$('#rp-basket').dataset.planCanEdit==='false')return;
  let internal=false;try{internal=sessionStorage.getItem(storageKey+':entered')==='1'&&(performance.getEntriesByType('navigation')[0]?.type==='reload'||new URL(document.referrer).pathname==='/app/inventory/replenishment');sessionStorage.setItem(storageKey+':entered','1');}catch{}
  if(internal){startSuggestedPo();return;}
  try{const values=await api('?status=DRAFT');if(!Array.isArray(values))throw Error('PO selection could not be loaded.');if(values.length){savedPlans('DRAFT',values);return;}startSuggestedPo();}catch{showNotice('Saved POs could not be checked. Your current PO is retained. Use Load saved PO to retry.');}
 }
 function rowItem(row){const d=row.dataset;return {id:d.item,name:d.name,code:d.code||'',image:d.image,vendor:d.vendor,vendorId:d.vendorId||null,upc:d.upc||'',currency:'USD',dc:d.dc,pack:Number(d.pack),each:0,cost:d.cost!=null&&d.cost!==''&&Number.isFinite(+d.cost)&&+d.cost>=0?+d.cost:null};}
 function syncPoRows(){updatePoIdentity();for(const row of rows){const input=row.querySelector('[data-po-cases]');if(!input)continue;const item=basket.get(row.dataset.item),pack=item?.pack||Number(row.dataset.pack),each=item?.each||0;if(document.activeElement!==input)input.value=formatCases(each/pack);input.setCustomValidity('');input.disabled=busy||readOnly()||$('#rp-basket')?.dataset.planCanEdit==='false';const remove=row.querySelector('[data-po-remove]');if(remove)remove.disabled=input.disabled||each===0;const note=row.querySelector('[data-po-each]');if(note)note.textContent=each+' each · ';}}
 const quantityCueTimers=new WeakMap();
 function changePoQuantity(row,units){clearTimeout(autoSaveTimer);markInitialized();dirty=true;if(units===0)basket.delete(row.dataset.item);else{const item=basket.get(row.dataset.item)||rowItem(row);item.each=units;basket.set(item.id,item);}basketView();}
 const quantityFocusStart=new WeakMap();
 function confirmPoQuantity(input){window.NextAiTooltips?.notify(input,'Basket Updated');clearTimeout(quantityCueTimers.get(input));input.classList.add('rp-quantity-updated');quantityCueTimers.set(input,setTimeout(()=>input.classList.remove('rp-quantity-updated'),600));const status=$('[data-po-update-status]');if(status)status.textContent='Basket Updated';}
 document.addEventListener('focusin',event=>{const input=event.target.closest('[data-po-cases]');if(input)quantityFocusStart.set(input,basket.get(input.closest('[data-replenishment-row]').dataset.item)?.each||0);});
 document.addEventListener('focusout',event=>{const input=event.target.closest('[data-po-cases]');if(!input||input.disabled||busy||readOnly())return;const row=input.closest('[data-replenishment-row]'),value=Number(input.value),pack=basket.get(row.dataset.item)?.pack||Number(row.dataset.pack),units=Math.round(value*pack),start=quantityFocusStart.get(input);quantityFocusStart.delete(input);if(input.value===''||!Number.isFinite(value)||value<0||!Number.isSafeInteger(units)||units>100000000)return;if(start!==undefined&&start!==units){confirmPoQuantity(input);commitPoEdit();}});


 let suggestedRetry;
 async function startSuggestedPo(explicit=false,confirmed=false){
  clearTimeout(autoSaveTimer);
  if(!$('#rp-basket')||busy||(!explicit&&initialized)||$('#rp-basket').dataset.planCanEdit==='false')return;
  if(explicit&&!confirmed&&(basket.size||plan.id)){
   const accepted=window.NextAiConfirm?await window.NextAiConfirm({title:'Start a new suggested PO?',message:'Fill a new working draft with all positive suggestions from the latest forecast, across all pages. Your current unsaved basket changes will be replaced. Saved drafts stay available.',accept:'Start new PO'}):window.confirm('Start a new suggested PO? Unsaved basket changes will be replaced. Saved drafts stay available.');if(!accepted)return;
  }
  busy=true;controls();
  try{let result;for(let attempt=0;attempt<10;attempt++){result=await api('',undefined,'/app/inventory/replenishment/suggested-po');if(result.ready)break;showNotice('Preparing suggested PO…');if(attempt<9)await new Promise(resolve=>setTimeout(resolve,2000));}
   if(!result.ready){if(!explicit) suggestedRetry=setTimeout(()=>{if(!forecastStopped)startSuggestedPo();},5000);throw Error('Forecast is still preparing. Your draft is unchanged.');}
   if(!Array.isArray(result.items)||!result.items.every(i=>i.id&&Number.isFinite(i.pack)&&i.pack>0&&Number.isSafeInteger(i.each)&&i.each>0))throw Error('Suggestions could not be verified. Your current draft is unchanged.');
   basket.clear();result.items.forEach(i=>basket.set(i.id,i));plan={id:null,revision:0,name:defaultPlanName(),createdAt:null,status:'DRAFT'};if(result.items.length||explicit)markInitialized();showNotice('');basketView();feedback('');if(explicit)showNotice('Suggested PO ready · '+basket.size+' items.',true);
   dirty=false;savePrompted=false;rememberCleanPo();persistPlan();updatePoIdentity();
  }catch(error){showNotice(error.message);}
  finally{busy=false;controls();syncPoRows();}
 }
 const feedback=value=>{const target=$('[data-plan-feedback]');if(target)target.textContent=value;};
 const readOnly=()=>plan.status==='SUBMITTED';
 function controls(){
  syncPoRows();const newPo=$('[data-po-new]');if(newPo)newPo.disabled=busy;
  if(!$('[data-plan-submit]'))return;
  const vendors=new Set([...basket.values()].filter(i=>i.each>0).map(i=>i.vendorId||i.vendor));
  $('[data-plan-submit]').textContent=vendors.size>1?'Submit '+vendors.size+' POs':'Submit PO';
  for(const key of ['save','submit'])$('[data-plan-'+key+']').disabled=busy||readOnly()||(!basket.size&&(key==='submit'||!hasSavedPo()))||$('#rp-basket').dataset.planCanEdit==='false';
  $('#rp-basket').querySelectorAll('input,button[data-close-dialog],button[data-plan-list],button[data-plan-history]').forEach(el=>el.disabled=busy||((el.matches('[data-plan-list],[data-plan-history]'))&&$('#rp-basket').dataset.planCanEdit==='false'));
  $('#rp-basket').querySelectorAll('.rp-basket-line input,.rp-basket-line button').forEach(el=>el.disabled=busy||readOnly());
 }
 let manualGeneration=0,manualTimer;
 function manualPicture(item){const frame=text('span','');frame.className='rp-po-picture';const fallback=()=>{frame.replaceChildren(text('span',item.name.trim().split(/\s+/).slice(0,2).map(w=>w[0]).join('').toUpperCase()));};if(item.image){const image=document.createElement('img');image.src=item.image;image.alt='';image.onerror=fallback;frame.append(image);}else fallback();return frame;}
 function quantityField(line,item,label){return window.NextAiCaseUnitFields.field(line,item.name,label);}
 function focusPoItem(id){const line=[...document.querySelectorAll('.rp-basket-line[data-po-item]')].find(e=>e.dataset.poItem===id);line?.querySelector('input')?.focus();}
 function productAdder(host){
  const generation=++manualGeneration;clearTimeout(manualTimer);
  if(readOnly()||$('#rp-basket').dataset.planCanEdit==='false')return;
  const wrap=text('div','');wrap.className='rp-po-add';
  const trigger=text('button','');trigger.type='button';trigger.className='rp-po-add-trigger';const plus=text('span','+');plus.setAttribute('aria-hidden','true');trigger.append(plus,text('span','Add item to this PO'));wrap.append(trigger);
  const panel=text('div','');panel.className='rp-po-add-panel';panel.hidden=true;
  const controls=text('div','');controls.className='rp-po-add-controls';const label=text('label','Add item to this PO'),search=document.createElement('input');search.type='search';search.placeholder='Search product, brand, UPC or item code';label.append(search);controls.append(label);panel.append(controls);
  const results=text('div',''),message=text('p','');message.className='cell-note';message.setAttribute('role','status');results.className='rp-po-product-results';panel.append(results,message);
  const cancel=text('button','Cancel');cancel.type='button';cancel.className='secondary-button';controls.append(cancel);wrap.append(panel);host.append(wrap);
  const current=()=>generation===manualGeneration&&$('#rp-basket').open&&!readOnly();
  trigger.onclick=()=>{if(busy)return;panel.hidden=false;trigger.hidden=true;search.focus();};
  cancel.onclick=()=>{++request;clearTimeout(manualTimer);panel.hidden=true;trigger.hidden=false;results.replaceChildren();search.value='';message.textContent='';trigger.focus();};
  let request=0;
  search.oninput=()=>{clearTimeout(manualTimer);const version=++request,q=search.value.trim();results.replaceChildren();message.textContent=q.length<2?'':'Searching…';if(q.length<2)return;
   manualTimer=setTimeout(async()=>{try{const choices=await api('/catalogue?'+new URLSearchParams({q,vendor:$('[data-plan-vendor]').value}));if(!current()||version!==request||panel.hidden)return;message.textContent=choices.length===20?'Refine your search to find more products.':choices.length?'':'No account products match.';
    choices.forEach(choice=>{const item={...choice.item,image:choice.image,brand:choice.brand,manualProduct:true};const pick=text('button','');pick.type='button';pick.className='rp-po-product-option';const image=manualPicture(item);const copy=text('span','');copy.append(text('strong',item.name),text('small',[item.brand,item.code,item.vendor,item.pack+' / case'].filter(Boolean).join(' · ')));pick.append(image,copy);pick.onclick=()=>stage(item);results.append(pick);});
   }catch(e){if(current()&&version===request)message.textContent=e.message;}},200);
  };
  function stage(item){
   if(basket.has(item.id)){feedback('');cancel.onclick();const duplicate=text('span','Already in this PO.');duplicate.className='rp-po-add-status';duplicate.setAttribute('role','status');wrap.append(duplicate);focusPoItem(item.id);return;}
   results.replaceChildren();message.textContent='';const line=text('div','');line.className='rp-basket-line';line.dataset.accountItem=item.id;line.append(manualPicture(item));const name=text('div','');name.className='rp-basket-product';const title=text('a',item.name);title.className='inventory-product-detail-link';title.href='/app/inventory/ledger?itemId='+encodeURIComponent(item.id);name.append(title);name.append(text('small',[item.brand,item.code,item.vendor,item.pack+' / case'].filter(Boolean).join(' · ')));line.append(name);
   const cases=quantityField(line,item,'Cases'),each=quantityField(line,item,'Each'),cost=text('strong',item.cost==null?'Cost needed':'');line.append(cost);
   const update=isCases=>{const input=isCases?cases:each,value=Number(input.value),units=isCases?Math.round(value*item.pack):value;if(input.value===''||!Number.isSafeInteger(units)||units<=0||units>100000000){input.setCustomValidity('Enter a positive whole item quantity.');return null;}cases.setCustomValidity('');each.setCustomValidity('');if(isCases)each.value=units;else cases.value=formatCases(units/item.pack);cost.textContent=item.cost==null?'Cost needed':money(units*item.cost,item.currency||'USD');return units;};cases.oninput=()=>update(true);each.oninput=()=>update(false);
   const add=text('button','Add to PO');add.type='button';add.className='primary-button';add.onclick=()=>{if(busy||readOnly()||!current())return;if(!cases.reportValidity()||!each.reportValidity())return;const units=update(false);if(units===null){each.reportValidity();return;}if(basket.has(item.id)){feedback('');cancel.onclick();const duplicate=text('span','Already in this PO.');duplicate.className='rp-po-add-status';duplicate.setAttribute('role','status');wrap.append(duplicate);focusPoItem(item.id);return;}const previous=[...basket.values()];basket.clear();basket.set(item.id,{...item,each:units});previous.forEach(i=>basket.set(i.id,i));markInitialized();dirty=true;basketView();commitPoEdit();feedback('');const announcement=text('span','Product added to PO.');announcement.className='rp-po-announcement';announcement.setAttribute('role','status');host.append(announcement);focusPoItem(item.id);};line.classList.add('rp-po-selected');line.append(add);results.append(line);cases.focus();
  }
 }
 async function markLoadedManualRows(loaded){
  try{const forecast=await api('',undefined,'/app/inventory/replenishment/suggested-po');if(plan!==loaded||!forecast.ready||!Array.isArray(forecast.items))return;const ids=new Set(forecast.items.map(i=>i.id));basket.forEach(i=>{if(!ids.has(i.id))i.manualProduct=true;});syncManualRows();syncPoRows();}catch{/* The selected PO remains usable without the forecast. */}
 }
 function syncManualRows(){
  if(document.querySelector('main[data-purchasing-status="other"]'))return;
  const table=$('[data-table-widget="replenishment-draft"]'),tbody=table?.tBodies[0];if(!tbody)return;
  for(const row of [...rows])if(row.dataset.manualPo==='true'&&!basket.has(row.dataset.item)){row.remove();rows.splice(rows.indexOf(row),1);}
  for(const item of basket.values()){
   if(!item.manualProduct||rows.some(row=>row.dataset.item===item.id))continue;
   const row=document.createElement('tr');row.dataset.replenishmentRow='';row.dataset.manualPo='true';Object.assign(row.dataset,{item:item.id,name:item.name,pack:String(item.pack),code:item.code||'',vendor:item.vendor,vendorId:item.vendorId||'',cost:String(item.cost??''),image:item.image||''});
   const identity=text('td',''),link=text('a',item.name);link.href='/app/inventory/ledger?itemId='+encodeURIComponent(item.id);link.className='rp-item-name inventory-product-detail-link';row.dataset.accountItem=item.id;identity.append(link,text('small','Added to this PO'));row.append(identity,text('td',item.vendor));
   for(let i=0;i<3;i++)row.append(text('td','—'));
   const suggestion=text('td','—');suggestion.append(text('small','Not suggested'));row.append(suggestion);
   const quantity=text('td',''),wrap=text('div','');wrap.className='rp-po-quantity';const label=text('label','Cases'),input=document.createElement('input');input.type='number';input.min='0';input.step='any';input.inputMode='decimal';input.dataset.poCases='';input.setAttribute('aria-label','PO cases for '+item.name);label.append(input);wrap.append(label);quantity.append(wrap);const note=text('small','');note.className='cell-note';note.dataset.poEach='';quantity.append(note);row.append(quantity,text('td',''));tbody.append(row);rows.push(row);
  }
 }
 function basketView(){
  syncManualRows();
  const host=$('[data-basket-body]');if(!host)return;host.replaceChildren();productAdder(host);
  if(!basket.size)host.append(text('p','Your basket is empty.'));
  const name=$('[data-plan-name]');name.value=plan.name;name.readOnly=true;name.tabIndex=-1;name.hidden=true;const display=$('[data-plan-display]');if(display){display.textContent=plan.name;display.hidden=false;}$('[data-plan-rename]').hidden=readOnly()||$('#rp-basket').dataset.planCanEdit==='false';
  $('[data-plan-created]').hidden=!plan.createdAt;
  $('[data-plan-created]').textContent=plan.createdAt?'Created '+new Date(plan.createdAt).toLocaleString()+(readOnly()?' · Submitted':''):'';
  const choice=$('[data-plan-vendor]'),selected=choice.value;choice.replaceChildren(new Option('All vendors',''));
  const vendors=[...new Set([...basket.values()].map(i=>i.vendor))];vendors.forEach(v=>{const option=new Option(v,v);option.dataset.choiceNoEdit=String(![...basket.values()].some(i=>i.vendor===v&&i.vendorId));choice.add(option)});choice.value=vendors.includes(selected)?selected:'';
  const groups=new Map();basket.forEach(item=>{if(choice.value&&choice.value!==item.vendor)return;const key=item.vendor+' · '+(item.dc?'DC '+item.dc:'No DC')+' · '+(item.currency||'USD');if(!groups.has(key))groups.set(key,[]);groups.get(key).push(item);});
  groups.forEach((items,vendor)=>{
   const symbol=new Intl.NumberFormat('en-US',{style:'currency',currency:items[0].currency||'USD'}).formatToParts(0).find(p=>p.type==='currency').value;const heading=text('h3',items[0].vendor+(items[0].dc?' · DC '+items[0].dc:'')+' · '+symbol);host.append(heading);
   const summary=text('p','');summary.className='rp-basket-total';
   const updateSummary=()=>{const known=items.filter(i=>i.cost!=null);summary.textContent='Subtotal: '+money(known.reduce((a,i)=>a+i.each*i.cost,0),items[0].currency||'USD')+(known.length<items.length?' · Cost needed':'')+' · Before tax and freight';};
   items.forEach(item=>{
    const line=text('div','');line.className='rp-basket-line';line.dataset.accountItem=item.id;line.dataset.poItem=item.id;
    if(item.manualProduct)line.append(manualPicture(item));else{const image=document.createElement('img');image.src=item.image||'/app/catalog/products/'+item.id+'/image';image.alt='';image.loading='lazy';line.append(image);}
    const name=text('div','');name.className='rp-basket-product';const title=text('a',item.name);title.className='inventory-product-detail-link';title.href='/app/inventory/ledger?itemId='+encodeURIComponent(item.id);name.append(title);name.append(text('small',item.code+' · '+item.pack+' / case'));line.append(name);
    const cases=quantityField(line,item,'Cases'),each=quantityField(line,item,'Each'),cost=text('strong','');line.append(cost);
    const sync=()=>{cases.setCustomValidity('');each.setCustomValidity('');cases.value=formatCases(item.each/item.pack);cases.title=item.each/item.pack<0.000001?'Less than 0.000001 cases; see the exact Each quantity.':'';each.value=item.each;cost.textContent=item.cost==null?'Cost needed':money(item.each*item.cost,item.currency||'USD');updateSummary();};sync();
    const change=(input,isCases)=>{const value=Number(input.value),units=isCases?Math.round(value*item.pack):value;if(input.value===''||!Number.isSafeInteger(units)||units<0||units>100000000){input.setCustomValidity('Enter a nonnegative whole quantity.');input.reportValidity();return false;}input.setCustomValidity('');markInitialized();if(units===0){basket.delete(item.id);basketView();return true;}item.each=units;persistBasket();sync();syncPoRows();return true;};
    cases.onchange=()=>{if(change(cases,true))commitPoEdit();};each.onchange=()=>{if(change(each,false))commitPoEdit();};
    const remove=text('button','');remove.type='button';remove.className='list-remove-action';remove.title='Remove '+item.name+' from suggested PO';remove.setAttribute('aria-label','Remove '+item.name+' from suggested PO');if(window.NextAiIcons?.create)remove.append(window.NextAiIcons.create('action:listRemove'));else{const art=document.createElement('img');art.src='/images/platform/actions/listRemove.svg';art.dataset.platformIcon='action:listRemove';art.alt='';remove.append(art);}remove.onclick=()=>{markInitialized();basket.delete(item.id);basketView();dirty=true;commitPoEdit();};line.append(remove);host.append(line);
   });
   updateSummary();host.append(summary);
  });
  if(readOnly()&&plan.pos?.length)host.append(text('p',plan.pos.map(p=>p.po_number).join(' · ')));
  $('[data-basket-count]').textContent=basket.size;controls();persistBasket();persistPlan();window.NextAiPlatformControls?.enhance($('#rp-basket'));
 }
 async function api(path='',body,base='/app/inventory/replenishment/plans'){
  const headers={Accept:'application/json','X-Workspace-Account':scope.split(':')[0]},abort=new AbortController(),timer=setTimeout(()=>abort.abort(),20000);
  if(body){headers['Content-Type']='application/json';const token=$('[data-plan-csrf] input');if(token)headers['X-CSRF-TOKEN']=token.value;}
  try{const response=await fetch(base+path,{method:body?'POST':'GET',headers,body:body?JSON.stringify(body):undefined,signal:abort.signal,cache:'no-store'});const value=await response.json().catch(()=>{throw Error('Your session ended or the response was incomplete. Your basket is retained. Sign in and retry.');});if(!response.ok)throw Error(value.detail||value.message||'Could not save. Your basket is unchanged.');return value;}
  catch(e){if(e.name==='AbortError')throw Error('The response timed out. Your basket is retained; retry the same save safely.');throw e;}finally{clearTimeout(timer);}
 }
 async function savePlan(submit){
  clearTimeout(autoSaveTimer);
  if(busy||readOnly()||(!basket.size&&!hasSavedPo()))return false;
  if(!hasSavedPo()&&!validSavedName(plan.name)){promptPoName();return false;}
  for(const input of document.querySelectorAll('[data-po-cases],#rp-basket .rp-basket-line input'))if(!input.reportValidity()){feedback('Correct the quantity before saving.');return false;}
  const name=$('[data-plan-name]');if(!validSavedName(name.value)){promptPoName();return false;}
  plan.name=name.value.trim();if(!plan.id)plan.id=crypto.randomUUID();persistPlan();busy=true;saving=true;controls();feedback('Saving…');
  try{let termsRevision=null;
   if(submit){const quote=await api('/quote',[...basket.values()].map(i=>({id:i.id,each:i.each})));if(!Array.isArray(quote.lines)||!quote.revision)throw Error('Buying terms could not be verified. Your basket is retained.');
    const changed=quote.lines.some(i=>{const old=basket.get(i.id);return !old||String(old.vendorId||'')!==String(i.vendorId||'')||Number(old.cost)!==Number(i.cost)||(old.cost==null)!==(i.cost==null)||old.pack!==i.pack||(old.currency||'USD')!==i.currency;});
    quote.lines.forEach(i=>basket.set(i.id,i));termsRevision=quote.revision;basketView();if(changed){feedback('Buying terms refreshed. Review the vendor, quantities and costs, then submit again.');return;}
   }
   const result=await api(submit?'/submit':'',{termsRevision,id:plan.id,revision:plan.revision,name:plan.name,lines:[...basket.values()].map(i=>({id:i.id,each:i.each}))});
   markInitialized();if(result.id!==plan.id||!Number.isInteger(result.revision)||result.revision<1||result.status!==(submit?'SUBMITTED':'DRAFT')||!Array.isArray(result.lines)||result.lines.length!==basket.size||(submit&&(!Array.isArray(result.pos)||result.pos.length!==new Set(result.lines.map(i=>i.vendorId)).size)))throw Error('Save confirmation was incomplete. Your basket is retained; retry safely.');
   dirty=false;saveFailed=false;plan={id:result.id,revision:result.revision,name:result.name,createdAt:result.createdAt,status:result.status,pos:result.pos};rememberCleanPo();persistPlan();basketView();feedback('');$('#rp-name-po')?.close();
   if(submit){$('#rp-basket').close();showNotice('PO submitted internally. Available in Submitted history. Nothing sent to vendors.',true);}else showNotice('');return true;
  }catch(error){saveFailed=true;const nameError=$('[data-po-name-error]');if(nameError)nameError.textContent=error.message;feedback(error.message);showNotice('PO not saved. Your changes are retained. Open the PO and retry Save PO.');return false;}finally{busy=false;saving=false;controls();}
 }
 async function loadPlan(value){
  if(busy)return;clearTimeout(autoSaveTimer);const chooser=$('#rp-saved-plans');
  if(dirty&&!(await confirmDiscard()))return;
  busy=true;controls();
  try{const saved=await api('/'+value.id);
   if(saved.id!==value.id||!['DRAFT','SUBMITTED'].includes(saved.status)||!Number.isInteger(saved.revision)||!Array.isArray(saved.lines)||!saved.lines.every(i=>typeof i.id==='string'&&Number.isFinite(i.pack)&&i.pack>0&&Number.isSafeInteger(i.each)&&i.each>0))throw Error('Saved PO could not be verified. Your current PO is retained.');
   markInitialized();plan={id:saved.id,name:saved.name,status:saved.status,revision:saved.revision,createdAt:saved.createdAt,pos:saved.pos};basket.clear();saved.lines.forEach(i=>basket.set(i.id,i));dirty=false;saveFailed=false;savePrompted=false;rememberCleanPo();persistPlan();basketView();feedback(readOnly()?'Submitted POs are read-only.':'');chooser.close();markLoadedManualRows(plan);
  }catch(e){showNotice(e.message);const host=$('[data-plan-saved-list]');host.prepend(text('p',e.message));}finally{busy=false;controls();}
 }
 async function confirmDiscard(){return window.NextAiConfirm?window.NextAiConfirm({title:'Leave current PO changes?',message:'Your unsaved changes will be discarded. To keep them, cancel and save this PO first.',accept:'Discard changes'}):window.confirm('Discard current unsaved PO changes?');}
 function chooserRow(value,submitted=false){const button=text('button','');button.type='button';button.className='rp-chooser-option';const image=document.createElement('img');image.src='/images/platform/table/rp-basket.png';image.alt='';const copy=text('span','');copy.append(text('strong',value.name),text('small',(submitted?'Submitted · ':'Updated · ')+new Date((submitted?value.submitted_at:null)||value.updated_at||value.created_at).toLocaleString()+' · '+value.items+(Number(value.items)===1?' item':' items')));button.append(image,copy);button.onclick=()=>loadPlan(value);return button;}
 async function savedPlans(status='DRAFT',provided){
  const host=$('[data-plan-saved-list]');host.replaceChildren(text('p','Loading…'));$('#rp-saved-title').textContent='Choose a PO';$('#rp-saved-plans').showModal();
  try{const values=provided||await api('?status=DRAFT');if(!Array.isArray(values))throw Error('Saved POs could not be loaded.');host.replaceChildren();
   const initial=text('button','');initial.type='button';initial.className='rp-chooser-option';const copy=text('span','');copy.append(text('strong','Initial suggestions'),text('small','Start an unsaved PO from the latest forecast'));initial.append(copy);initial.onclick=async()=>{if(busy)return;if(dirty&&!(await confirmDiscard()))return;$('#rp-saved-plans').close();await startSuggestedPo(true,true);};host.append(initial);
   values.filter(v=>v.status!=='SUBMITTED').forEach(v=>{const row=text('div','');row.className='rp-saved-plan';row.append(chooserRow(v));const remove=text('button','Delete');remove.type='button';remove.className='rp-text-button rp-delete-draft';remove.setAttribute('aria-label','Delete PO '+v.name);remove.onclick=async()=>{if(busy)return;const accepted=window.NextAiConfirm?await window.NextAiConfirm({title:'Delete saved PO?',message:'Delete “'+v.name+'”? Your working quantities stay unchanged.',accept:'Delete PO'}):window.confirm('Delete this saved PO?');if(!accepted)return;busy=true;controls();try{const result=await api('/'+v.id+'/delete',{revision:v.revision});if(result.deleted!==true)throw Error('Deletion was not confirmed.');if(plan.id===v.id){plan={...plan,id:null,revision:0,name:defaultPlanName(),createdAt:null};dirty=true;persistPlan();updatePoIdentity();}row.remove();if(!host.querySelector('.rp-saved-plan'))host.insertBefore(text('p','No saved POs.'),host.querySelector('.rp-po-history'));}catch(e){const message=text('p',e.message);message.setAttribute('role','alert');row.append(message);}finally{busy=false;controls();}};row.append(remove);host.append(row);});
   if(!values.length)host.append(text('p','No saved POs.'));
   const history=text('details','');history.className='rp-po-history';const summary=text('summary','Submitted history'),list=text('div','');history.append(summary,list);host.append(history);let loaded=false;
   history.addEventListener('toggle',async()=>{if(!history.open||loaded)return;loaded=true;list.replaceChildren(text('p','Loading…'));try{const entries=await api('?status=SUBMITTED');if(!Array.isArray(entries))throw Error('History could not be loaded.');list.replaceChildren(...entries.map(v=>chooserRow(v,true)));if(!entries.length)list.append(text('p','No submitted POs.'));}catch(e){loaded=false;list.replaceChildren(text('p',e.message));}});if(status==='SUBMITTED')history.open=true;
  }catch(e){host.replaceChildren(text('p',e.message));}
 }
 function exportBasket(){
  const cell=value=>{let s=value==null?'':String(value);if(/^[\s]*[=+@-]/.test(s)||/^[\t\r]/.test(s))s="'"+s;return '"'+s.replaceAll('"','""')+'"';};
  const selected=$('[data-plan-vendor]').value,items=[...basket.values()].filter(i=>!selected||i.vendor===selected);
  const data=[['Plan','Vendor','Vendor item code','UPC / EAN','Product','Units per case','Cases','Each','Unit cost','Currency','Line total'],...items.map(i=>[plan.name,i.vendor,i.code,i.upc||'',i.name,i.pack,formatCases(i.each/i.pack),i.each,i.cost??'',i.currency||'USD',i.cost==null?'':(i.each*i.cost).toFixed(2)])].map(row=>row.map(cell).join(',')).join('\r\n')+'\r\n';
  const url=URL.createObjectURL(new Blob(['\uFEFF'+data],{type:'text/csv;charset=utf-8'})),link=document.createElement('a');link.href=url;link.download='purchase-plan.csv';link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
 }
 $('[data-plan-vendor]')?.addEventListener('change',basketView);
 document.addEventListener('rp:vendors-updated',event=>{const choice=$('[data-plan-vendor]'),selected=choice.value;let replacement=selected;for(const vendor of event.detail.vendors){for(const item of basket.values())if(item.vendorId===vendor.id){if(item.vendor===selected)replacement=vendor.name;item.vendor=vendor.name;}document.querySelectorAll('#rp-vendors tr[data-picture-id]').forEach(row=>{if(row.dataset.pictureId===vendor.id)row.querySelector('.rp-vendor-identity strong').textContent=vendor.name;});}persistBasket();basketView();choice.value=[...choice.options].some(o=>o.value===replacement)?replacement:'';choice.dispatchEvent(new Event('platform-choice-sync'));basketView();});
 $('[data-po-title-save]')?.addEventListener('click',()=>promptPoName());
 $('[data-plan-save]')?.addEventListener('click',()=>{if(!hasSavedPo())promptPoName();else savePlan(false);});$('[data-plan-submit]')?.addEventListener('click',()=>{if(!hasSavedPo()){promptPoName();feedback('Save and name this PO before submitting.');}else savePlan(true);});
 $('[data-plan-export]')?.addEventListener('click',exportBasket);$('[data-plan-list]')?.addEventListener('click',()=>savedPlans('DRAFT'));$('[data-plan-history]')?.addEventListener('click',()=>savedPlans('SUBMITTED'));
 $('[data-plan-name]')?.addEventListener('input',event=>{plan.name=event.target.value;persistPlan();});
 let titleBeforeEdit;
 $('[data-plan-rename]')?.addEventListener('click',()=>{promptPoName();});
 $('[data-plan-name]')?.addEventListener('blur',event=>{event.target.readOnly=true;event.target.tabIndex=-1;event.target.hidden=true;const display=$('[data-plan-display]');if(display){display.textContent=event.target.value;display.hidden=false;}});
 $('[data-plan-name]')?.addEventListener('keydown',event=>{if(event.key==='Enter'){event.preventDefault();event.target.blur();}else if(event.key==='Escape'&&!event.target.readOnly){event.preventDefault();event.stopPropagation();event.target.value=titleBeforeEdit;plan.name=titleBeforeEdit;persistPlan();event.target.blur();}});
 $('#rp-basket')?.addEventListener('cancel',event=>{if(busy)event.preventDefault();});
 document.addEventListener('submit',async event=>{
  const form=event.target.closest('.rp-case-edit form');if(!form)return;
  event.preventDefault();const row=form.closest('[data-replenishment-row]'),button=form.querySelector('[type="submit"]');
  if(button.disabled)return;
  let message=form.querySelector('[role="status"]');if(!message){message=text('small','');message.setAttribute('role','status');form.append(message);}
  button.disabled=true;message.textContent='Saving…';
  try{
   form.dataset.saving='true';const data=new FormData(form);data.set('inline','true');
   const response=await fetch(form.action,{method:'POST',body:data,headers:{Accept:'application/json'}});
   if(!response.ok)throw new Error('Save failed');
   const result=await response.json(),pack=Number(result.pack);
   if(!Number.isFinite(pack)||pack<=0)throw new Error('Invalid case size');
   row.dataset.pack=String(pack);
   form.querySelector('[name="units"]').value=String(pack);
   form.closest('details').querySelector('summary span').textContent=pack+' / case';
   const item=basket.get(row.dataset.item);if(item){item.pack=pack;persistBasket();}
   // Preserve ordered eaches while displaying the revised account case pack.
   if(Number.isFinite(result.cases)&&Number.isFinite(result.each)){
    row.dataset.cases=String(result.cases);const suggestion=row.querySelector('[data-suggested-cases]');if(suggestion)suggestion.textContent=formatCases(result.cases);const eachNote=row.querySelector('[data-suggested-each]');if(eachNote)eachNote.textContent=result.each+' each';
    syncPoRows();
   }
   updateDemand(row);window.NextAiTableWidget?.updateWeeklyScale?.(row);row.querySelectorAll('.item-weekly-sales .weekly-sales span[data-value]').forEach(bar=>{const lines=(bar.dataset.tooltip||bar.title).split('\n');if(lines.length===3){lines[0]=displayCases(Number(bar.dataset.value)/pack)+' case ('+bar.dataset.value+' unit)';const years=bar.getAttribute('aria-label')?.match(/ · \d{4}–\d{4}$/)?.[0]||'';bar.title=lines.join('\n');bar.setAttribute('aria-label',bar.title+' · '+Number(bar.dataset.value)+' units / '+pack+' units per case = '+(Number(bar.dataset.value)/pack)+' cases'+years);}});message.textContent='Case size saved. Basket quantities are unchanged.';form.closest('details').open=false;form.closest('details').querySelector('summary').focus();
  }catch{message.textContent='Could not save case size. Your basket and table position are unchanged. Please retry.';}
  finally{button.disabled=false;delete form.dataset.saving;}
 });
 if($('[data-basket-count]'))basketView();
 window.addEventListener('pageshow',event=>{
  if(!event.persisted||!storageKey)return;
  try{const saved=JSON.parse(sessionStorage.getItem(storageKey)||'[]');if(!Array.isArray(saved))return;const savedPlan=JSON.parse(sessionStorage.getItem(metaKey)||'null');if(savedPlan)plan=savedPlan;
   basket.clear();saved.forEach(item=>{if(item&&typeof item.id==='string'&&Number.isFinite(item.pack)&&item.pack>0&&Number.isSafeInteger(item.each)&&item.each>=0)basket.set(item.id,item);});basketView();
  }catch{/* Keep the currently visible basket when browser storage is unavailable. */}
 });
 document.addEventListener('click',event=>{
  const menuEntry=event.target.closest('.sidebar a[href="/app/inventory/replenishment"]');if(menuEntry){try{sessionStorage.removeItem(storageKey+':entered');}catch{}}
  const detailRetry=event.target.closest('[data-sku-retry]');if(detailRetry){const parent=rows.find(row=>row.dataset.item===detailRetry.dataset.skuRetry),section=document.getElementById('rp-skus-'+detailRetry.dataset.skuRetry);if(parent&&section)loadSkuDetails(parent,section,(parent.querySelector('[data-sku-details-url]')||collapsedControls.get(parent.dataset.item)?.control.querySelector('[data-sku-details-url]'))?.dataset.skuDetailsUrl);return;}
  const open=event.target.closest('[data-skus-open]');if(open){toggleSkus(open.dataset.skusOpen);return;}
  const skuTable=event.target.closest('.rp-sku-details');
  if(skuTable&&!event.target.closest('a,button,input,select,textarea')){toggleSkus(skuTable.id.slice('rp-skus-'.length));return;}
  if(event.target.closest('[data-close-dialog]')&&!busy)event.target.closest('dialog')?.close();
  const setting=event.target.closest('[data-settings-open]');if(setting)settings(setting.dataset.settingsOpen);
  const removePo=event.target.closest('[data-po-remove]');if(removePo&&!busy&&!readOnly()){window.NextAiTooltips?.hide();changePoQuantity(removePo.closest('[data-replenishment-row]'),0);commitPoEdit();}
  if(event.target.closest('[data-po-choose]'))savedPlans();
  if(event.target.closest('[data-po-add-item]')){basketView();$('#rp-basket').showModal();$('#rp-basket .rp-po-add-trigger')?.click();}
  if(event.target.closest('[data-po-new]'))startSuggestedPo(true);
  if(event.target.closest('[data-basket-open]')){basketView();$('#rp-basket').showModal();}

 });
 function applyPoCases(event){const input=event.target.closest('[data-po-cases]');if(!input||input.disabled||busy||readOnly())return;const row=input.closest('[data-replenishment-row]'),pack=basket.get(row.dataset.item)?.pack||Number(row.dataset.pack),value=Number(input.value),units=Math.round(value*pack);if(input.value===''||!Number.isFinite(value)||value<0||!Number.isSafeInteger(units)||units>100000000){if(event.type==='change'){input.setCustomValidity('Enter a nonnegative quantity up to 100,000,000 each.');input.reportValidity();}return;}input.setCustomValidity('');changePoQuantity(row,units);if(event.type==='change')input.value=formatCases(units/pack);}
 document.addEventListener('input',applyPoCases);
 document.addEventListener('change',applyPoCases);
 document.addEventListener('keydown',event=>{
  if(event.target.matches('[data-po-cases],.rp-basket-line input[type=number]')&&['ArrowUp','ArrowDown'].includes(event.key)){event.preventDefault();return;}
  const header=event.target.closest('.rp-sku-head[data-skus-open]');
  if(header&&(event.key==='Enter'||event.key===' ')){event.preventDefault();toggleSkus(header.dataset.skusOpen);}
 });
 if(location.hash==='#vendors')settings('vendors');
 // Wait for shared table setup, then show every item's picture-free SKU lines.
 const openAll=()=>{if(document.querySelector('main[data-purchasing-status=other]')){initializeSkuControls();return;}rows.forEach(row=>{if(document.getElementById('rp-skus-'+row.dataset.item)?.hidden)toggleSkus(row.dataset.item);});};
 const refreshForm=document.querySelector('form[action$="/replenishment/refresh"]'),syncButton=refreshForm?.querySelector('[data-rp-sync]'),refreshCommand=document.querySelector('[data-rp-refresh]');
 refreshCommand?.addEventListener('click',()=>{if(syncButton&&!syncButton.disabled)refreshForm.requestSubmit(syncButton);});
 refreshForm?.addEventListener('submit',event=>{if(refreshForm.dataset.submitting){event.preventDefault();return;}refreshForm.dataset.submitting='true';refreshForm.setAttribute('aria-busy','true');requestAnimationFrame(()=>{syncButton.disabled=true;if(refreshCommand)refreshCommand.disabled=true;syncButton.querySelector('[data-sync-label]').textContent='Preparing…';});});
 const enableRefresh=label=>{if(syncButton){syncButton.disabled=false;syncButton.querySelector('[data-sync-label]').textContent=label;}if(refreshCommand)refreshCommand.disabled=false;};
 const forecastRoot=document.querySelector('[data-forecast-pending]'),viewKey=scope?'replenishment-view:v1:'+scope:null;
 const rememberView=()=>{if(!viewKey)return;try{sessionStorage.setItem(viewKey,JSON.stringify({url:location.pathname+location.search,y:scrollY,closed:rows.filter(row=>document.getElementById('rp-skus-'+row.dataset.item)?.hidden).map(row=>row.dataset.item)}));}catch{}};
 document.querySelector('#thread-conversation-start')?.addEventListener('submit',rememberView);
 document.addEventListener('table:search-navigation',event=>{rememberView();if(!viewKey)return;try{const saved=JSON.parse(sessionStorage.getItem(viewKey));saved.url=event.detail.url;sessionStorage.setItem(viewKey,JSON.stringify(saved));}catch{}});
 function restoreView(){if(!viewKey)return;try{const saved=JSON.parse(sessionStorage.getItem(viewKey)||'null');sessionStorage.removeItem(viewKey);if(!saved||saved.url!==location.pathname+location.search)return;for(const id of saved.closed||[]){const section=document.getElementById('rp-skus-'+id);if(section&&!section.hidden)toggleSkus(id);}requestAnimationFrame(()=>window.scrollTo(0,saved.y||0));}catch{}}
 const pageTable=document.querySelector('[data-table-widget="replenishment-draft"]'),pageCard=pageTable?.closest('.data-card');
 const ownsPage=url=>{try{const target=new URL(url,location.href);return forecastRoot?.dataset.purchasingStatus==='other'&&target.origin===location.origin&&target.pathname==='/app/inventory/replenishment'&&target.searchParams.get('status')==='other';}catch{return false;}};
 async function loadOtherPage(url,{replace=false,pop=false}={}){
  const target=new URL(url,location.href);if(!ownsPage(target))return;if(pageRequest?.url===target.href)return;pageRequest?.controller.abort();const controller=new AbortController(),ticket=++pageSequence;pageRequest={controller,url:target.href};const searchInput=pageCard.querySelector('.rp-search input[name="q"]'),searchAtStart=searchInput?.value;pageTable.setAttribute('aria-busy','true');showNotice('Loading products…');const timer=setTimeout(()=>controller.abort(),15000);
  try{const response=await fetch(target,{signal:controller.signal,cache:'no-store',credentials:'same-origin',headers:{Accept:'text/html','X-Replenishment-Page':'rows'}});if(!response.ok||response.redirected)throw Error('Products could not be loaded.');const doc=new DOMParser().parseFromString(await response.text(),'text/html'),incoming=doc.querySelector('[data-purchasing-scope]'),table=incoming?.querySelector('[data-table-widget="replenishment-draft"]'),pager=incoming?.querySelector('.rp-pagination'),oldPager=pageCard.querySelector('.rp-pagination');if(!incoming||incoming.dataset.purchasingScope!==scope||incoming.dataset.purchasingStatus!=='other'||(incoming.dataset.query||'')!==(target.searchParams.get('q')||'')||!table?.tBodies[0]||!pager||!oldPager)throw Error('Workspace or results changed.');const page=Number(pager.dataset.page),pages=Number(pager.dataset.pageMax),size=Number(pager.dataset.pageSize),requested=Math.max(0,Number(target.searchParams.get('page')||0));if(!Number.isSafeInteger(page)||!Number.isSafeInteger(pages)||pages<1||![25,50,100].includes(size)||page!==Math.min(requested,pages-1)||table.querySelectorAll('[data-replenishment-row]').length>size)throw Error('Invalid page response.');if(ticket!==pageSequence||!pageTable.isConnected||!ownsPage(target))return;
   const canonical=new URL(target);canonical.searchParams.set('page',String(page));canonical.searchParams.set('size',String(size));table.querySelectorAll('[data-replenishment-row]').forEach(row=>row.dataset.parentUrl=canonical.pathname+canonical.search);window.NextAiTableWidget.prepareIncomingRows(table,pageTable);
   ++pageGeneration;detailRequests.forEach(request=>request.abort());detailRequests.clear();expanded.clear();collapsedControls.clear();body.replaceChildren(...table.tBodies[0].childNodes);body.querySelectorAll('td[colspan]').forEach(cell=>cell.colSpan=pageTable.tHead.rows[0].cells.length);rows.splice(0,rows.length,...body.querySelectorAll('[data-replenishment-row]'));rows.forEach(updateDemand);initializeSkuControls();for(const key of ['page','pageMax','pageSize'])oldPager.dataset[key]=pager.dataset[key];if(oldPager.firstElementChild&&pager.firstElementChild)oldPager.firstElementChild.textContent=pager.firstElementChild.textContent;
   pageCard.querySelectorAll('.rp-status-tabs [data-status]').forEach(tab=>{const fresh=incoming.querySelector('.rp-status-tabs [data-status="'+tab.dataset.status+'"] b');if(fresh&&tab.querySelector('b'))tab.querySelector('b').textContent=fresh.textContent;});for(const key of ['forecastPending','forecastFailed']){forecastRoot.dataset[key]=incoming.dataset[key];pageCard.dataset[key]=incoming.dataset[key];}const oldTime=pageCard.querySelector('[data-forecast-time]'),newTime=incoming.querySelector('[data-forecast-time]');if(oldTime&&newTime){oldTime.dateTime=newTime.dateTime;oldTime.textContent=newTime.textContent;oldTime.title=newTime.title;}
   if(!pop){if(replace)history.replaceState(history.state,'',canonical);else history.pushState(history.state,'',canonical);}else if(canonical.href!==location.href)history.replaceState(history.state,'',canonical);committedUrl=canonical.href;if(searchInput&&searchInput.value===searchAtStart)searchInput.value=canonical.searchParams.get('q')||'';pageTable.dispatchEvent(new Event('table:page-loaded'));pageTable.dispatchEvent(new Event('table:rows-replaced'));window.NextAiPlatformControls?.enhance(body);window.NextAiStandardTables?.enhance();basketView();syncPoRows();pageTable.dispatchEvent(new Event('table:refresh'));showNotice('');
  }catch(error){if(ticket!==pageSequence||!pageTable.isConnected)return;if(pop&&committedUrl)history.replaceState(history.state,'',committedUrl);if(searchInput&&searchInput.value===searchAtStart)searchInput.value=new URL(committedUrl,location.href).searchParams.get('q')||'';showNotice('Could not load products. Your current page and PO are retained. ');const retry=text('button','Retry');retry.type='button';retry.className='text-button';retry.onclick=()=>loadOtherPage(target,{replace,pop});$('.rp-notice')?.append(retry);}
  finally{clearTimeout(timer);if(pageRequest?.controller===controller){pageRequest=null;pageTable.removeAttribute('aria-busy');}}
 }
 pageTable?.addEventListener('table:page-navigation',event=>{if(!ownsPage(event.detail?.url))return;event.preventDefault();loadOtherPage(event.detail.url);});
 document.addEventListener('table:search-navigation',event=>{if(!ownsPage(event.detail?.url))return;event.preventDefault();loadOtherPage(event.detail.url);});
 window.addEventListener('popstate',()=>{if(ownsPage(location.href))loadOtherPage(location.href,{pop:true});else if(forecastRoot?.dataset.purchasingStatus==='other')location.reload();});
 window.addEventListener('pagehide',()=>{++pageSequence;++pageGeneration;pageRequest?.controller.abort();detailRequests.forEach(request=>request.abort());detailRequests.clear();});
 let forecastStopped=false;window.addEventListener('pagehide',()=>{forecastStopped=true;clearTimeout(suggestedRetry);});window.addEventListener('pageshow',event=>{if(event.persisted&&forecastRoot?.dataset.forecastPending==='true'){forecastStopped=false;checkForecast();}});
 async function checkForecast(){
  if(forecastStopped)return;
  try{const response=await fetch('/app/inventory/replenishment/forecast-state',{headers:{Accept:'application/json'},cache:'no-store',signal:AbortSignal.timeout(10000)});if(!response.ok)throw Error();const state=await response.json();
   if(state.failed){enableRefresh('Retry forecast');return;}
   if(state.ready&&!state.pending&&!busy&&!document.querySelector('dialog[open]')&&!document.activeElement?.matches('input,textarea,select')){rememberView();if(forecastRoot.dataset.purchasingStatus==='other')await loadOtherPage(location.href,{replace:true});else location.reload();return;}
  }catch{enableRefresh('Sync now');return;}
  setTimeout(checkForecast,2000);
 }
 const ready=()=>{const prepared=$('[data-forecast-time]');if(prepared){const date=new Date(prepared.dateTime);if(Number.isFinite(date.getTime())){prepared.textContent='Prepared '+(window.NextAiTableComposition?.formatInstant(prepared.dateTime)||new Intl.DateTimeFormat(undefined,{month:'short',day:'numeric',hour:'numeric',minute:'2-digit'}).format(date));prepared.title=prepared.dateTime;}}openAll();restoreView();initializePoView();if(forecastRoot?.dataset.forecastPending==='true'&&forecastRoot.dataset.forecastFailed!=='true')setTimeout(checkForecast,2000);};
 if(document.readyState==='complete')ready();else window.addEventListener('load',ready,{once:true});
})();
