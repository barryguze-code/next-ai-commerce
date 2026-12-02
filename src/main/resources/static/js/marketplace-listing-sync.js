/* Manual listing request only. Polling observes its server state; it never starts collection. */
(() => {
 'use strict';
 const form=document.querySelector('[data-sku-sync-form]');if(!form)return;
 const cluster=form.closest('.sku-sync-status'),button=form.querySelector('.sku-sync-button'),label=button.querySelector('[data-sku-sync-label]'),badge=cluster.querySelector('.sku-sync-indicator'),feedback=cluster.querySelector('[data-sku-sync-feedback]'),checked=cluster.querySelector('[data-sku-last-check]');
 let pending=false,timer=null,closed=false;
 const busy=()=>{pending=true;button.disabled=true;button.setAttribute('aria-disabled','true');form.setAttribute('aria-busy','true');label.textContent='Syncing…';badge.textContent='Syncing';badge.classList.add('syncing');badge.setAttribute('aria-live','polite');};
 const message=text=>{feedback.classList.remove('sku-visually-hidden');feedback.textContent=text;feedback.hidden=!text;};
 const read=async()=>{const response=await fetch(form.dataset.statusUrl,{credentials:'same-origin',cache:'no-store',headers:{Accept:'application/json'}});if(!response.ok)throw new Error('Sync status is unavailable. Refresh this page before trying again.');return response.json();};
 function state(value){
  if(closed)return;const running=value.running||value.stage==='QUEUED';pending=running;button.disabled=running||!value.allowed;button.setAttribute('aria-disabled',String(button.disabled));form.setAttribute('aria-busy',String(running));label.textContent=running?'Syncing…':'Sync now';badge.textContent=value.statusLabel;badge.title=value.message;badge.classList.toggle('syncing',running);badge.classList.toggle('paused',value.stage==='DISABLED');badge.classList.toggle('not-synced',!value.lastCompleted&&!running&&value.stage!=='DISABLED');button.title=value.message;if(checked){checked.dataset.updatedAt=value.lastCompleted||'';const at=checked.dataset.marketplace==='ATVPDKIKX0DER'?window.NextAiMarketplaceUpdateTime?.format(value.lastCompleted):null;checked.textContent=checked.dataset.marketplace==='ATVPDKIKX0DER'?(at?'Updated at '+at:'Not yet updated'):value.lastCheck;if(at)checked.title='SKU update time · America/Los_Angeles (Pacific time)';}
  message(value.error||(!value.allowed?value.message:''));clearTimeout(timer);if(running)timer=setTimeout(poll,3000);
 }
 async function poll(){try{state(await read());}catch(error){if(!closed){busy();message('Sync status is unavailable. Refresh this page before trying again.');}}}
 form.addEventListener('submit',async event=>{
  event.preventDefault();if(pending||button.disabled)return;busy();message('');
  try{const response=await fetch(form.action,{method:'POST',credentials:'same-origin',headers:{Accept:'application/json'},body:new URLSearchParams(new FormData(form))});let value;try{value=await response.json();}catch{throw new Error('The sync request could not be confirmed.');}if(!response.ok&&!value.stage)throw new Error(value.error||'The sync request could not be accepted.');state(value);}
  catch(error){try{const current=await read();state(current);message(error.message);}catch{if(!closed){busy();message('The sync request could not be confirmed. Refresh this page to check its status before retrying.');}}}
 });
 window.addEventListener('pagehide',()=>{closed=true;clearTimeout(timer);});
 if(['QUEUED','RUNNING'].includes(form.dataset.syncStage)){busy();poll();}
})();
