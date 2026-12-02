(() => {
 'use strict';
 const csrf=document.getElementById('hunter-csrf'), message=document.querySelector('[data-hunter-message]');
 try{sessionStorage.removeItem('sku-hunter-file-task-once');}catch{} // Retired one-use task handoffs must never open a conversation.
 function closeFileChooser(modal){modal.close();modal._hunterOpener?.focus();}
 document.addEventListener('click',event=>{const open=event.target.closest?.('[data-hunter-files]');if(open&&!open.disabled){event.preventDefault();event.stopPropagation();const modal=document.getElementById(open.dataset.filesDialog);if(modal){modal._hunterOpener=open;modal.showModal();}}const close=event.target.closest?.('[data-hunter-files-close]');if(close){const modal=close.closest('dialog');closeFileChooser(modal);}},true);
 document.querySelectorAll('dialog[id^="hunter-files-"]').forEach(modal=>modal.addEventListener('cancel',event=>{event.preventDefault();closeFileChooser(modal);}));
 document.addEventListener('keydown',event=>{if((event.key==='Enter'||event.key===' ')&&event.target.matches?.('img[data-hunter-facts]')){event.preventDefault();event.target.click();}});
 document.querySelectorAll('[data-hunter-download-menu]').forEach(menu=>{
  const trigger=menu.querySelector('summary'),panel=menu.querySelector('.table-warning-panel');
  const close=()=>{menu.open=false;if(panel.hidePopover&&panel.matches(':popover-open'))panel.hidePopover();};
  menu.addEventListener('click',event=>{if(event.target.closest('[data-hunter-menu-close]')){close();trigger.focus();}else if(event.target.closest('[data-hunter-download]'))close();event.stopPropagation();});
  menu.addEventListener('toggle',()=>{if(!menu.open){if(panel.hidePopover&&panel.matches(':popover-open'))panel.hidePopover();return;}panel.style.position='fixed';panel.style.inset='auto';panel.style.margin='0';panel.showPopover?.();const rect=trigger.getBoundingClientRect();panel.style.left=Math.max(12,Math.min(rect.right+8,innerWidth-panel.offsetWidth-12))+'px';panel.style.top=Math.max(12,Math.min(rect.bottom+6,innerHeight-panel.offsetHeight-12))+'px';});
  menu.addEventListener('keydown',event=>{if(event.key==='Escape'){event.preventDefault();close();trigger.focus();}});
 });
 const actionPending=new Set();
 function report(text){message.textContent=text;message.hidden=false;}
 async function post(id,action,body,isFile=false){
  const headers={'Content-Type':'application/json'};if(csrf)headers[csrf.dataset.header]=csrf.value;
  const response=await fetch('/app/sku-hunter/'+(action==='acknowledge'?'candidates/':isFile?'files/':'')+encodeURIComponent(id)+'/'+action,{method:'POST',credentials:'same-origin',headers,body:JSON.stringify(body||{})});
  if(!response.ok){let error;try{error=(await response.json()).error;}catch(_){}throw new Error(error||'Could not update this work. Please try again.');}return response;
 }
 document.addEventListener('click',async event=>{
  const button=event.target.closest('[data-hunter-download]');
  if(!button||button.disabled)return;const row=button.closest('[data-file],[data-batch]');if(!row)return;
  const isFile=Boolean(row.dataset.file),id=row.dataset.file||row.dataset.batch;
  const actionKey=(isFile?'file:':'batch:')+id;if(actionPending.has(actionKey))return;actionPending.add(actionKey);const related=[...document.querySelectorAll('[data-hunter-download]')].filter(control=>{const owner=control.closest('[data-file],[data-batch]');return owner&&(owner.dataset.file||owner.dataset.batch)===id;}).map(control=>[control,control.disabled]);related.forEach(([control])=>control.disabled=true);button.disabled=true;
  try{
   if(button.hasAttribute('data-hunter-download')){
    const response=await post(id,isFile&&button.dataset.original==='true'?'original':'template',{},isFile);const blob=await response.blob();
    const sha=response.headers.get('X-Template-SHA256');if(isFile&&response.headers.get('X-Template-File-Id')!==id)throw new Error('The received file does not match this template. Please retry.');if(!blob.size||!sha)throw new Error('The template could not be received. Please retry.');
    const filename=response.headers.get('Content-Disposition')?.match(/filename="([^"]+)"/)?.[1]||'Amazon-template';
    const url=URL.createObjectURL(blob),link=document.createElement('a');link.href=url;link.download=filename;link.click();setTimeout(()=>URL.revokeObjectURL(url),60000);
    // Receiving the response is not proof that the OS saved the file or Amazon created a SKU.
    report(button.dataset.original==='true'?'Original workbook downloaded for historical reference.':'Template downloaded. Amazon creation is confirmed separately from synchronized SKU evidence.');
   }
  }catch(error){report(error.message);}finally{actionPending.delete(actionKey);related.forEach(([control,disabled])=>control.disabled=disabled);button.disabled=false;}
 },true); // Shared row Actions stop bubbling; handle only explicit Hunter controls in capture.

 const groups=new Map();
 document.querySelectorAll('.hunter-brand-row').forEach(parent=>{
  const id=parent.dataset.hunterGroup,control=parent.nextElementSibling,detail=document.querySelector('[data-hunter-detail="'+id+'"]'),button=control?.querySelector('[data-hunter-expand]');
  if(control&&detail&&button)groups.set(id,{parent,control,detail,button});
 });
 function syncGroups(){groups.forEach(({parent,control,detail,button})=>{
  if(parent.nextElementSibling!==control)parent.after(control);if(control.nextElementSibling!==detail)control.after(detail);
  const hidden=parent.hidden||parent.classList.contains('table-data-hidden')||parent.style.display==='none';
  if(control.hidden!==hidden)control.hidden=hidden;const detailHidden=hidden||button.getAttribute('aria-expanded')!=='true';if(detail.hidden!==detailHidden)detail.hidden=detailHidden;
  const columns=[...parent.closest('table').tHead.rows[0].cells].filter(cell=>!cell.hidden&&getComputedStyle(cell).display!=='none').length;if(control.cells[0].colSpan!==columns)control.cells[0].colSpan=columns;if(detail.cells[0].colSpan!==columns)detail.cells[0].colSpan=columns;
  const stripe=parent.dataset.tableStripe==='even'?'var(--table-stripe-even)':'var(--table-stripe-odd)';if(control.style.getPropertyValue('--table-row-surface')!==stripe)control.style.setProperty('--table-row-surface',stripe);
 });}
 document.querySelectorAll('[data-hunter-expand]').forEach(button=>button.addEventListener('click',()=>{const open=button.getAttribute('aria-expanded')!=='true';button.setAttribute('aria-expanded',String(open));button.setAttribute('aria-label',open?'Collapse included SKUs':'Expand included SKUs');syncGroups();}));
 const tbody=document.querySelector('.sku-hunter-workspace tbody');if(tbody)new MutationObserver(syncGroups).observe(tbody,{childList:true,subtree:true,attributes:true,attributeFilter:['hidden','class','style','data-table-stripe']});syncGroups();
 function humanStatus(value){const names={OFFER_ELIGIBILITY_UNVERIFIED:'Offer eligibility needs verification',PRIOR_LOCAL_TEST_ONLY_CHECK_FRESH_COVERAGE:'Earlier local test; review current account coverage',EXCLUDE_ALREADY_ACTIVE:'Earlier account offer recorded',RESTRICTED_NEW:'Seller restriction recorded',IDENTITY_REVIEW:'Product identity needs review',WHOLE_FOODS_RETAIL_LEAD:'Retail research lead'};return String(value||'').replace(/[A-Z][A-Z_]{3,}/g,word=>names[word]||word.toLowerCase().replaceAll('_',' '));}
 document.querySelectorAll('[data-hunter-human]').forEach(node=>{node.title=node.textContent;node.textContent=humanStatus(node.textContent);});
 function friendlySource(value){const raw=String(value||'');if(raw.startsWith('/')){const parts=raw.split(' · ');return 'KEHE · '+parts[0].split('/').pop()+(parts.length>1?' · '+parts.slice(1).join(' · '):'');}try{return new URL(raw).hostname.replace(/^www\./,'');}catch{return raw;}}
 function checkedDate(value){const date=new Date(String(value).slice(0,10)+'T12:00:00Z');return Number.isNaN(date.getTime())?'Date unavailable':new Intl.DateTimeFormat('en-US',{month:'short',day:'numeric',year:'numeric',timeZone:'UTC'}).format(date);}
 document.querySelectorAll('[data-hunter-date]').forEach(node=>{const raw=node.textContent.trim();if(raw==='—')return;const date=new Date(raw);if(Number.isNaN(date.getTime())){node.textContent='—';return;}node.dataset.eventInstant=raw;node.title=node.title?node.title+' · '+raw:raw;node.textContent=new Intl.DateTimeFormat('en-US',{month:'2-digit',day:'2-digit',year:'2-digit',hour:'numeric',minute:'2-digit'}).format(date);});
 const factsDialog=document.getElementById('hunter-facts-dialog');let factsRevision=0,factsOpener=null,factsRows=[],factsUrl=null,factsLoadedRevision=0,factsSaving=false;
 document.addEventListener('click',async event=>{const button=event.target.closest?.('[data-hunter-facts]');if(!button||button.disabled||factsSaving)return;event.preventDefault();event.stopPropagation();const revision=++factsRevision;factsRows=[];factsUrl=null;factsLoadedRevision=0;const form=factsDialog.querySelector('[data-facts-correction]');if(form){form.reset();form.hidden=true;form.querySelector('[name=previous]').replaceChildren();}factsOpener=button;factsDialog.querySelector('[data-facts-identity]').textContent=button.dataset.productTitle;const feedback=factsDialog.querySelector('[data-facts-feedback]'),values=factsDialog.querySelector('[data-facts-values]');feedback.textContent='Loading sourced attributes…';values.replaceChildren();factsDialog.showModal();try{const store=document.querySelector('[data-hunter-store]').dataset.hunterStore;const requestedUrl='/app/catalog/enrichment/'+encodeURIComponent(store)+'/'+encodeURIComponent(button.dataset.candidateId);const response=await fetch(requestedUrl);if(!response.ok)throw new Error('Product attributes could not be loaded. Please retry.');const rows=await response.json();if(revision!==factsRevision)return;factsRows=rows;factsUrl=requestedUrl;factsLoadedRevision=revision;const select=factsDialog.querySelector('[name=previous]');if(select){select.replaceChildren();rows.forEach(f=>{const option=document.createElement('option');option.value=f.id;option.textContent=window.RecordedProductFacts.label(f.field_key)+' · '+f.value;select.append(option);});factsDialog.querySelector('[data-facts-correction]').hidden=!rows.length;}feedback.textContent=rows.length?'':'No sourced attributes recorded for this product.';window.RecordedProductFacts.render(values,rows);}catch(error){if(revision===factsRevision)feedback.textContent=error.message;}
 },true);
 document.querySelector('[data-facts-correction]')?.addEventListener('submit',async event=>{event.preventDefault();const form=event.currentTarget,button=form.querySelector('[type=submit]');if(button.disabled||factsSaving||!factsUrl||factsLoadedRevision!==factsRevision)return;const previous=factsRows.find(f=>f.id===form.elements.previous.value);if(!previous)return;button.disabled=true;factsSaving=true;const revision=factsRevision,saveUrl=factsUrl;const feedback=factsDialog.querySelector('[data-facts-feedback]');try{const csrf=document.getElementById('hunter-csrf');const response=await fetch(saveUrl,{method:'POST',headers:{'Content-Type':'application/json',[csrf.dataset.header]:csrf.value},body:JSON.stringify({field:previous.field_key,value:form.elements.value.value,unit:previous.unit,basis:previous.basis,market:previous.market,pack:previous.pack,sourceKind:'USER_INPUT',sourceReference:form.elements.source.value,checkedDate:form.elements.checked.value,identityVerified:false,status:'CORRECTION',supersedes:previous.id})});if(!response.ok){const error=await response.json().catch(()=>({}));throw new Error(error.error||'The correction could not be saved.');}if(revision===factsRevision)feedback.textContent='Draft correction saved. Accepted catalogue values are unchanged.';}catch(error){if(revision===factsRevision)feedback.textContent=error.message;}finally{factsSaving=false;button.disabled=false;}});
 function closeFacts(){if(factsSaving)return;factsDialog.close();++factsRevision;factsRows=[];factsUrl=null;factsLoadedRevision=0;factsOpener?.focus();}
 document.querySelectorAll('[data-facts-close]').forEach(button=>button.addEventListener('click',closeFacts));factsDialog?.addEventListener('cancel',event=>{event.preventDefault();closeFacts();});
 // Remove only this page's generated generic subtitle; keep the shared adapter intact.
 function menuHeadings(){document.querySelectorAll('.sku-hunter-workspace [data-context-menu]').forEach(menu=>menu.closest('.table-warning-panel')?.querySelector('.table-action-heading small')?.remove());}
 menuHeadings();document.addEventListener('DOMContentLoaded',menuHeadings);
 const estimateDialog=document.getElementById('hunter-estimate-dialog');let estimateOpener=null,estimateRequest=0;
 function closeEstimate(){estimateRequest++;estimateDialog.close();estimateOpener?.focus();}
 estimateDialog.querySelectorAll('[data-estimate-close]').forEach(button=>button.addEventListener('click',closeEstimate));
 estimateDialog.addEventListener('cancel',event=>{event.preventDefault();closeEstimate();});
 const money=value=>value==null?'Not calculated':new Intl.NumberFormat('en-US',{style:'currency',currency:'USD'}).format(value);
 async function readEstimate(row,candidate){const response=await fetch(row.dataset.match?'/app/sku-hunter/matches/'+encodeURIComponent(row.dataset.match)+'/estimate':'/app/sku-hunter/'+(row.dataset.file?'files/'+encodeURIComponent(row.dataset.file):encodeURIComponent(row.dataset.batch))+'/candidates/'+encodeURIComponent(candidate)+'/estimate',{credentials:'same-origin',cache:'no-store',headers:{Accept:'application/json'}});if(!response.ok)throw new Error('Could not load estimated costs. Please try again.');return response.json();}
 document.addEventListener('click',async event=>{
  const button=event.target.closest('[data-hunter-estimate]');if(!button)return;const row=button.closest('[data-batch]');if(!row)return;estimateOpener=button;const request=++estimateRequest;
  const feedback=estimateDialog.querySelector('[data-estimate-feedback]'),totals=estimateDialog.querySelector('[data-estimate-totals]'),missing=estimateDialog.querySelector('[data-estimate-missing]');
  totals.replaceChildren();missing.replaceChildren();estimateDialog.querySelector('[data-estimate-source]').textContent='';estimateDialog.querySelector('[data-estimate-identity]').textContent='';feedback.textContent='Loading estimated costs…';estimateDialog.showModal();
  try{
   const view=await readEstimate(row,button.dataset.candidateId);if(request!==estimateRequest)return;
   const candidate=view.item.candidate,result=view.estimate;estimateDialog.querySelector('[data-estimate-identity]').textContent=candidate.product+' · '+(candidate.packLabel||'Pack needs review');feedback.textContent=view.fulfillment==='FBA'?(result.priceWarning?result.priceWarning+' · Catalog-size estimate; not a recommended listing price.':result.price==null||result.fulfillmentFee==null||result.referralFee==null?'FBA estimate unavailable until exact-price Amazon fees are verified.':'FBA estimate at the exact quoted price.'):view.partial?(view.currentRatePlanning?'Planning estimate · current account package rate · before unconfirmed packing costs.':'SKU Hunter forecast · before unconfirmed packing costs.'):'Prospective estimate only. No listing price or stock changes.';
   const costLines=view.fulfillment==='FBA'?[['Exact-price Amazon fee basis',result.price],['Product cost / SKU',result.productCost],['Amazon FBA fulfillment fee',result.fulfillmentFee],['Amazon referral fee',result.referralFee],['Other Amazon fees',result.otherFees],['Amazon fee total · charged once',result.totalFees],['Inbound shipping + placement estimate',result.inbound],['Estimated profit / SKU',result.profit]]:[[view.partial?(view.currentRatePlanning?'Planning listing price · current account rate':'SKUH forecast listing price'):'Calculated listing price',result.price],['Product cost / SKU',result.productCost],['Package / shipping',result.shipping],[view.partial?(view.currentRatePlanning?(view.extrasAssumed?'Planning extra-cost assumption':'Recorded extra costs'):'Forecast extra-cost assumption'):'Packing / coolant extras',result.extras],[view.partial?'Scenario landed cost':'Landed cost',result.landed],['Referral fee',result.referralFee],['Target profit',result.targetProfit],['Estimated profit / SKU',result.profit]];
   for(const [label,value] of costLines){const dt=document.createElement('dt'),dd=document.createElement('dd');dt.textContent=label;dd.textContent=money(value);if(label==='Estimated profit / SKU'){dt.className=dd.className='profit-result';if(value<0){dd.classList.add('profit-loss');dd.append(' · Estimated loss');}}totals.append(dt,dd);}
   for(const text of [...(view.warnings||[]),...(result.missing||[])]){const li=document.createElement('li');li.textContent=text;missing.append(li);}
   const sourceBox=estimateDialog.querySelector('[data-estimate-source]');sourceBox.replaceChildren();
   const note=document.createElement('small');note.className='profit-cost-evidence';note.textContent='Markup on landed cost: '+(view.markup==null?'not set':Number(view.markup)*100+'%')+'. '+(candidate.note||'');sourceBox.append(note);
   for(const source of view.sources||[]){const evidence=document.createElement('small');evidence.className='profit-cost-evidence';evidence.tabIndex=0;evidence.dataset.tooltip=source;evidence.setAttribute('aria-label',source);
    if(source.includes('raw Wholesale'))evidence.textContent='KEHE wholesale · per retail unit';
    else if(source.startsWith('Product cost checked ')){const at=new Date(source.slice('Product cost checked '.length));evidence.textContent='Cost checked '+at.toLocaleString('en-US',{month:'short',day:'numeric',hour:'numeric',minute:'2-digit'});}
    else if(source.includes('Grocery planning fee'))evidence.textContent='Referral: USD Grocery planning estimate · 8% / 15%, not an Amazon quote';
    else if(source.startsWith('Owner Nov26'))evidence.textContent='Owner-approved Beecher’s markup policy';
    else if(source.includes('BuyBox'))evidence.textContent='Observed Buy Box · exact single pack, Nov 26';
    else if(source.startsWith('SKU Hunter forecast:'))evidence.textContent=source.split(' · ').slice(0,4).join(' · ');
    else if(source.startsWith('Other cost:'))evidence.textContent=source;
    else if(source.includes('account planning rate'))evidence.textContent=source;
    else evidence.textContent='Package / cost evidence';sourceBox.append(evidence);
   }
  }catch(error){if(request===estimateRequest)feedback.textContent=error.message;}
 });
})();
