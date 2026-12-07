// Entry-point adapter only. Markup, movement loading and drawer styling are shared with Available Inventory.
(() => {
 let request,positions=[],source,components=[],designPreview=false,returnFocus;
 const ledgerUrl=link=>new URL(link.dataset.inventoryLedgerUrl||link.href,location.origin);
 const picker=document.getElementById('history-position-picker'),select=document.getElementById('history-position-select');
 const drawer=document.getElementById('inventory-history-dialog');
 if(!drawer)return;
 // Orders without a mapped item retain the ledger frame without claiming stock data.
 function emptyOrderLedger(title,context={}){
  request?.abort();request=null;positions=[];components=[];source=null;
  const body=drawer.querySelector('.inventory-position-body');if(!body)return;
  const prior={hidden:body.hidden,inert:body.inert,display:body.style.getPropertyValue('display'),priority:body.style.getPropertyPriority('display')};body.hidden=true;body.inert=true;body.style.setProperty('display','none','important');
  const note=document.createElement('p');note.className='dialog-body cell-note';note.textContent=context.message||'Map this SKU to view inventory history.';body.before(note);
  const row=title.closest('tr,.order-item,.rp-basket-line'),stage=row?.querySelector('[data-picture-actions]');
  document.getElementById('history-title').textContent=title.textContent;
  document.getElementById('history-subtitle').textContent=context.sku||stage?.dataset.sellerSku||row?.querySelector('[data-copy-sku]')?.dataset.copySku||'';
  const picture=document.getElementById('history-picture'),image=stage?.querySelector('img')||row?.querySelector('.table-overview-picture img,.product-avatar img,.product-image-upload img');picture.replaceChildren();picture.style.backgroundImage='';picture.classList.remove('has-image','ledger-has-photo');
  if(image){picture.classList.add('ledger-has-photo');const clone=image.cloneNode(true);clone.alt='';clone.className='ledger-position-photo';picture.append(clone);}else picture.textContent=(title.textContent||'P').trim().charAt(0).toUpperCase();
  for(const id of ['location-item','location-source','location-expiration']){const field=document.getElementById(id);if(field)field.value='';}
  drawer.addEventListener('close',()=>{note.remove();body.hidden=prior.hidden;body.inert=prior.inert;if(prior.display)body.style.setProperty('display',prior.display,prior.priority);else body.style.removeProperty('display');if(title.isConnected)title.focus({preventScroll:true});},{once:true});
  drawer.showModal();
 }
 window.openUnmappedOrderInventoryLedger=emptyOrderLedger;
 window.openUnmappedProductInventoryLedger=emptyOrderLedger;
 function chooseItem(items,sku,active,origin){
  return new Promise(resolve=>{
   const modal=document.createElement('dialog');modal.className='invite-dialog bundle-ledger-choice';modal.setAttribute('aria-labelledby','bundle-ledger-title');
   modal.innerHTML='<div class="dialog-shell"><header class="dialog-header"><div><h2 id="bundle-ledger-title">Choose an inventory item</h2><p class="bundle-ledger-context"></p></div><button type="button" class="dialog-close" aria-label="Close item selection">×</button></header><div class="dialog-body"><p>This bundle contains multiple items. Which inventory ledger would you like to open?</p><div class="bundle-ledger-options"></div></div><footer class="dialog-actions"><button type="button" class="secondary-button">Cancel</button></footer></div>';
   modal.querySelector('.bundle-ledger-context').textContent=sku;
   let chosen=null;
   items.forEach(item=>{const button=document.createElement('button');button.type='button';button.className='bundle-ledger-option';const name=document.createElement('strong'),code=document.createElement('span');name.textContent=item.productName||'Inventory item';code.textContent=(item.vendorItemCode||item.accountSku||'')+(item.quantity!=null?' × '+item.quantity:'');button.append(name,code);button.onclick=()=>{chosen=item.itemId;modal.close();};modal.querySelector('.bundle-ledger-options').append(button);});
   modal.querySelectorAll('.dialog-close,.dialog-actions button').forEach(button=>button.onclick=()=>modal.close());
   modal.addEventListener('click',event=>{if(event.target===modal)modal.close();});
   const abort=()=>{chosen=null;modal.close();};active.signal.addEventListener('abort',abort,{once:true});
   modal.addEventListener('close',()=>{active.signal.removeEventListener('abort',abort);modal.remove();if(!chosen&&origin?.isConnected)origin.focus();resolve(chosen);},{once:true});
   document.body.append(modal);modal.showModal();
  });
 }
 window.NextAiInventoryPositionContext={accept(row){request?.abort();request=null;positions=[{...row.dataset}];components=[];designPreview=true;source=document.createElement('a');source.href='/app/inventory/ledger?itemId='+encodeURIComponent(row.dataset.item);select.replaceChildren(new Option((row.dataset.locationCode||'Location')+' · '+(row.dataset.expiration||'No expiration'),'0'));select.value='0';}};
 const itemPicker=document.createElement('label'),itemSelect=document.createElement('select');
 itemPicker.className='history-item-picker';itemPicker.hidden=true;itemPicker.append('Mapped item ',itemSelect);picker.before(itemPicker);
 itemSelect.setAttribute('aria-label','Mapped inventory item');itemSelect.dataset.standardChoice='';
 async function loadItem(id,active){
  window.setManagedLocationLoadState?.('loading');
  const response=await fetch('/app/inventory/'+encodeURIComponent(id)+'/history-panel',{signal:active.signal,headers:{Accept:'application/json'}});
  if(!response.ok)throw new Error();const context=await response.json();if(active.signal.aborted||request!==active)return;
  if(!Array.isArray(context.locations))throw Error('Account locations unavailable');window.hydrateManagedLocations?.(context.locations);positions=context.positions;if(!positions.length)throw new Error();
  const destination=document.getElementById('location-destination');destination.replaceChildren();
  context.locations.filter(location=>location.status==='ACTIVE').forEach(location=>{const option=new Option(location.code+' · '+location.name,location.id);option.dataset.warehouse=location.warehouseId||'';destination.add(option);});
  select.replaceChildren();positions.forEach((position,index)=>select.add(new Option((position.locationCode||'No location')+' · '+(position.expiration?window.NextAiShortDates.display(position.expiration):'No expiration'),index)));
  select.value='0';openPosition(0);window.NextAiLedgerDesignPreview?.positions(positions);itemPicker.hidden=components.length<2;window.NextAiPlatformControls?.enhance(itemPicker);itemSelect.dispatchEvent(new Event('platform-choice-sync'));
 }
 itemSelect.addEventListener('change',async()=>{
  request?.abort();const active=request=new AbortController();const previous=document.getElementById('location-item').value;
  const sidebar=drawer.querySelector('.position-sidebar');if(sidebar)sidebar.inert=true;
  itemSelect.setAttribute('aria-busy','true');
  try{await loadItem(itemSelect.value,active);}catch(error){if(error.name!=='AbortError'){window.setManagedLocationLoadState?.('error',()=>itemSelect.dispatchEvent(new Event('change')));itemSelect.value=previous;itemSelect.dispatchEvent(new Event('platform-choice-sync'));const message=document.createElement('p');message.className='history-error';message.setAttribute('role','alert');message.textContent='Could not load the selected item. Previous inventory remains displayed.';itemPicker.after(message);}}
  finally{if(request===active){if(sidebar)sidebar.inert=false;itemSelect.removeAttribute('aria-busy');}}
 });
 function openPosition(index){
  if(!positions[index]?.item)return;
  const sidebar=drawer.querySelector('.position-sidebar');if(sidebar)sidebar.inert=false;
  drawer.querySelectorAll('.history-error').forEach(message=>message.remove());
  const row=document.createElement('div');
  Object.assign(row.dataset,positions[index]);row.dataset.ledgerDesignPreview=String(designPreview);
  const itemId=source?ledgerUrl(source).searchParams.get('itemId'):null;
  const parent=source?.closest('[data-replenishment-row]')||[...document.querySelectorAll('[data-replenishment-row]')].find(row=>row.dataset.item===itemId);
  const pictureForm=parent?.querySelector('.product-image-upload');
  if(pictureForm)row.append(pictureForm.cloneNode(true));
  window.openInventoryHistory(row);
  picker.hidden=positions.length<2;
 }
 select.addEventListener('change',()=>openPosition(Number(select.value)));
 window.refreshInventoryHistoryContext=async()=>{const id=document.getElementById('location-item').value;if(!id)throw Error('Inventory context unavailable');if(!source){source=document.createElement('a');source.href='/app/inventory/ledger?itemId='+encodeURIComponent(id);}request?.abort();const active=request=new AbortController();try{await loadItem(id,active);}catch(error){window.setManagedLocationLoadState?.('error',()=>window.refreshInventoryHistoryContext());throw error;}};
 async function openLedger(link,choose=false,origin=link,renderedItems){
  request?.abort();request=new AbortController();const active=request;
  source=link;returnFocus=origin.closest('details.table-row-warning')?.querySelector('summary')||origin;designPreview=true;link.setAttribute('aria-busy','true');
  document.querySelector('[data-history-entry-error]')?.remove();
  try{
   const url=ledgerUrl(link);let id=url.searchParams.get('itemId');components=[];
   if(choose&&renderedItems?.length){components=renderedItems;id=components.length===1?components[0].itemId:await chooseItem(components,origin.textContent.trim(),active,origin);if(active.signal.aborted||!id)return;}
   else if(!id){const response=await fetch('/app/marketplace-skus/mappings/components?sku='+encodeURIComponent(url.searchParams.get('sku')||''),{signal:active.signal,headers:{Accept:'application/json'}});if(!response.ok)throw new Error();components=await response.json();if(active.signal.aborted)return;const code=choose?null:url.searchParams.get('code');const matches=code?components.filter(item=>item.vendorItemCode===code||item.accountSku===code):[];id=matches.length===1?matches[0].itemId:components.length===1?components[0].itemId:null;if(!id&&components.length>1)id=await chooseItem(components,url.searchParams.get('sku'),active,origin);if(active.signal.aborted||!id)return;}
   itemSelect.replaceChildren();components.forEach(item=>itemSelect.add(new Option((item.vendorItemCode||item.accountSku||'Item')+' · '+(item.productName||'Inventory item'),item.itemId)));itemSelect.value=id;
   await loadItem(id,active);if(!active.signal.aborted){const menu=origin.closest('details.table-row-warning');if(menu)menu.open=false;}
  }catch(error){
   if(error.name==='AbortError')return;
   window.setManagedLocationLoadState?.('error',()=>openLedger(link,choose,origin,renderedItems));
   const message=document.createElement('span');message.dataset.historyEntryError='';message.className='history-error';message.setAttribute('role','alert');
   message.textContent='Inventory history could not be opened. Please try again.';link.after(message);
  }finally{link.removeAttribute('aria-busy');}
 }
 window.openMappedInventoryLedger=openLedger;
 document.addEventListener('click',event=>{
  const adjust=event.target.closest('button[data-purchasing-adjust]');if(adjust){event.preventDefault();const menu=adjust.closest('details.table-row-warning'),opener=menu?.querySelector('summary')||adjust;document.getElementById('stock-editor')?.addEventListener('close',()=>{if(opener.isConnected)opener.focus({preventScroll:true});},{once:true});if(menu)menu.open=false;window.openSharedInventoryAdjustment({dataset:{item:adjust.dataset.purchasingAdjust}});return;}
  const link=event.target.closest('button[data-inventory-ledger-url],a[href*="/app/inventory/ledger?itemId="],a[href*="/app/marketplace-skus/mappings/ledger?"]');
  if(!link||event.ctrlKey||event.metaKey||event.shiftKey||event.altKey||ledgerUrl(link).origin!==location.origin)return;
  event.preventDefault();openLedger(link);
 },true);
 drawer.addEventListener('click',event=>{if(event.target===drawer)drawer.close();});
 drawer.addEventListener('close',()=>{request?.abort();if(returnFocus?.isConnected)returnFocus.focus({preventScroll:true});});
})();
