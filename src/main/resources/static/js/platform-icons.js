(()=>{
 if(window.NextAiIcons)return;
 // Semantic names are the single source for shared action artwork.
 const assets={"mapping":"sku-mapped","unmapped":"sku-not-mapped","sku-mapping":"sku-mapped","inventory":"adjust-inventory","price":"change-sku-price","sku-set-price":"change-sku-price","sale":"send-sales-price","sku-sale-price":"send-sales-price","collaboration":"collaboration-default","collaboration-blue":"collaboration-default","collaboration-assigned-dots":"collaboration-assigned-red","collaboration-create-lightning":"collaboration-new","collaboration-online":"huddle","collaboration-original-redirect":"collaboration-open-original-record","print":"print-packing-slip","printClicked":"print-packing-slip","print-packing-slip-simple":"print-packing-slip","undoShipped":"undo-mark-as-shipped","mark-as-shipped-undo":"undo-mark-as-shipped","pending-final":"pending","unshipped-final":"unshipped","waiting-for-pickup-truck":"waiting-for-pickup","po-remove":"remove-from-basket","po-update":"update-basket-quantity","replenishment-add-cart":"add-to-basket","actions":"ai-action-required","alert":"ai-action-required","actions-ai-human":"ai-action-required","actions-ai-human-alert":"ai-action-required","actionable-items":"ai-action-required","table-actions":"ai-action-required","table-columns":"columns"};
 const optimized=new Set(["ibcore-logo","unshipped","shipping-truck","huddle","mark-as-shipped","sku-not-mapped","collaboration-assigned-red","print-packing-slip","collaboration-default","change-sku-price","delivery-exception","sku-mapped","remove-from-basket","columns","undo-mark-as-shipped","ai-action-required","collaboration-no-message-gray","delivered","collaboration-open-original-record","profit-calculator","waiting-for-pickup","amazon-account-manager-agent","human-ai","collaboration-new","inventory-transfer","edit-image","update-basket-quantity","adjust-inventory","collaboration-complete","send-sales-price","add-to-basket","pending","collaboration-unread-blue"]);
 const actionAliases={"actions":"actions","alert":"actions","actions-ai-human":"actions","actions-ai-human-alert":"actions","actionable-items":"actions","table-actions":"actions","actions-inactive":"actions","ai-action-required":"actions","inventory":"adjust","adjust-inventory":"adjust","mapping":"mapping","sku-mapping":"mapping","sku-mapped":"mapping","unmapped":"unmapping","sku-not-mapped":"unmapping","price":"price","sku-set-price":"price","change-sku-price":"price","sale":"sale","sku-sale-price":"sale","send-sales-price":"publish","print":"print","printClicked":"print","print-packing-slip":"print","print-packing-slip-simple":"print","undoShipped":"shippedUndo","mark-as-shipped-undo":"shippedUndo","undo-mark-as-shipped":"shippedUndo","edit-image":"imageEdit","profit-calculator":"profit","inventory-transfer":"transfer","add-to-basket":"basketAdd","replenishment-add-cart":"basketAdd","remove-from-basket":"basketRemove","po-remove":"listRemove","update-basket-quantity":"basketUpdate","po-update":"basketUpdate","collaboration":"conversation","collaboration-default":"conversation","collaboration-blue":"conversation","collaboration-new":"conversationAdd","collaboration-create-lightning":"conversationAdd","collaboration-open-original-record":"source","collaboration-original-redirect":"source","huddle":"conversation","collaboration-online":"conversation","inventory-add-vendor":"vendorAdd","rp-refresh":"refresh","rp-vendors":"vendor","rp-settings":"settings","rp-basket":"basket","manage-packages-owner":"productEdit","map-product-owner":"mapping","inventory-physical-count":"count","inventory-locations":"location","inventory-receive-unlisted":"unlisted","inventory-shelf-life":"shelf","decrease-stock-settings-gear":"settings","decrease-single-stock":"decrease","fba-decrease-many-owner":"decrease","fba-decrease-one-owner":"decrease","catalogue-upload-owner":"catalogUpload","catalogue-add-product-owner":"productAdd","receiving-upload-owner":"receiveFile","clear-selection-owner":"clear","receive-documents-owner":"receiveAll","receive-document-owner":"receiveSelected","adjust-inventory-owner":"adjust","print-packing-slip-owner":"print","actions-owner-20261111":"actions","receive-item-owner":"receive","catalogue-template-owner":"template","fba-hide-owner":"hide","human-ai":"actions","collaboration-complete":"conversationDone"};
 const actionNames=new Set(["listRemove","warehouse","forecastDetails","stockFees","basket","columns", "transfer", "search", "shippedUndo", "vendorEdit", "userAdd", "basketRemove", "locationAdd", "hold", "show", "vendorAdd", "receiveSelected", "clear", "carrier", "receiveAll", "vendor", "lock", "product", "countUpload", "catalogUpload", "settings", "download", "messageSend", "actions", "planClear", "basketAdd", "sale", "decrease", "unlisted", "expiration", "conversationAdd", "catalog", "external", "receive", "document", "access", "unmapping", "close", "copy", "refresh", "hide", "save", "donate", "due", "basketUpdate", "shelf", "publish", "conversationDone", "trash", "template", "source", "unlock", "adjust", "imageEdit", "productAdd", "select", "clock", "profit", "location", "returnVendor", "conversation", "remove", "undo", "mapping", "filter", "count", "shipped", "upload", "receiveFile", "taskAdd", "productEdit", "assign", "price", "print"]);
 function actionSource(name){return '/images/platform/actions/'+name+'.svg?v=20261112-professional';}
 const legacy={amazon:'amazon.com-logo',printClicked:'print-packing-clicked'};
 const version='20261109-icons32-1';
 function source(name){if(['mapping','sku-mapping','sku-mapped'].includes(name))return actionSource('mapping');if(['unmapped','sku-not-mapped'].includes(name))return actionSource('unmapping');if(name.startsWith('action:')&&actionNames.has(name.slice(7)))return actionSource(name.slice(7));if(name==='sku-mapped')return '/images/platform/table/map-product-owner.png?v=20261112';if(name==='adjust-inventory')return '/images/platform/table/adjust-inventory-owner.png?v=20261112';if(name==='print'||name==='printClicked'||name==='print-packing-slip'||name==='print-packing-slip-simple')return '/images/platform/optimized32/print-packing-slip-owner.png?v=20261109-printer';const file=assets[name]||legacy[name]||name;if(file==='sku-mapped')return '/images/platform/table/map-product-owner.png?v=20261112';if(file==='adjust-inventory')return '/images/platform/table/adjust-inventory-owner.png?v=20261112';if(file==='ai-action-required')return '/images/platform/optimized32/actions-owner-20261111.png?v=1.14.4';return '/images/platform/'+(optimized.has(file)?'optimized32/':'table/')+file+'.png?v='+version;}
 function create(name){if(actionAliases[name]&&!/^(?:human-ai$|collaboration|sku-mapping$|sku-mapped$|sku-not-mapped$)/.test(name))name='action:'+actionAliases[name];if(name==='columns'||name==='table-columns'){const svg=document.createElementNS('http://www.w3.org/2000/svg','svg');svg.setAttribute('class','platform-icon table-columns-art');svg.setAttribute('viewBox','0 0 24 24');svg.setAttribute('fill','none');svg.setAttribute('stroke','currentColor');svg.setAttribute('stroke-width','1.7');svg.setAttribute('stroke-linecap','round');svg.setAttribute('stroke-linejoin','round');svg.setAttribute('aria-hidden','true');svg.innerHTML='<rect x="3" y="4" width="18" height="16" rx="2"></rect><path d="M9 4v16M15 4v16"></path>';return svg;}const img=document.createElement('img');img.dataset.platformIcon=name;img.src=source(name);img.alt='';img.decoding='async';img.className='platform-icon';return img;}
 function prepareCenter(img){
  if(!/\/images\/platform\/(?:optimized32|actions)\//.test(img.getAttribute('src')||''))return;
  const parent=img.parentElement;if(!parent)return;
  if(img.dataset.platformIcon==='action:actions'&&parent.matches('button,summary,a')&&parent.closest('.table-widget')){
   parent.classList.add('platform-action-control');
   const attention=parent.classList.contains('needs-attention')||Boolean(parent.closest('.order-item')?.querySelector('[data-action-required=true]'));
   parent.classList.toggle('platform-action-control-attention',attention);
  }
  if(parent.matches('.table-action-icon,.order-picture-symbol,.order-status-art,.sku-identifier-icon,.order-identifier-market'))parent.classList.add('platform-art-slot');
  if(parent.matches('button,summary,a')){
   const text=[...parent.childNodes].filter(n=>n!==img&&!(n.nodeType===1&&n.matches('svg,b,.collaboration-message-count,.collaboration-direct-count,.collaboration-indirect-count'))).map(n=>n.textContent).join('').trim();
   parent.classList.toggle('platform-art-only',!text);
  }
 }
 function center(img,measured){
  if(!/\/images\/platform\/(?:optimized32|actions)\//.test(img.getAttribute('src')||''))return;
  const parent=img.parentElement;if(!parent)return;
  if(img.dataset.platformIcon==='action:actions'&&parent.matches('button,summary,a')&&parent.closest('.table-widget')){
   const width=measured?.width||0,height=measured?.height||0;
   const rowWidth=width>0?width:40,rowHeight=height>0?height:40;
   for(const name of ['width','min-width'])parent.style.setProperty(name,rowWidth+'px','important');
   for(const name of ['height','min-height'])parent.style.setProperty(name,rowHeight+'px','important');
   parent.style.setProperty('padding',Math.max(0,(Math.min(rowWidth,rowHeight)-22)/2)+'px','important');parent.style.boxSizing='border-box';
   for(const name of ['width','height','max-width','max-height'])img.style.setProperty(name,'20px','important');
  }

 }
 function refreshMany(roots){
  const selector='img[data-platform-icon],img[src*="/images/platform/"]';
  const images=[...new Set(roots.flatMap(root=>[...(root.matches?.(selector)?[root]:[]),...root.querySelectorAll(selector)]))];
  images.forEach(img=>{
   const host=img.closest('button,a,summary,.profit-price-link,.table-action-icon,.order-picture-symbol');
   if(host&&!img.closest('[data-preserve-platform-art]')&&!img.closest('.order-status-art,.order-status,.shipping-record-visual,.order-identifier-market,.sku-identifier-market')){
    const file=(img.getAttribute('src')||'').split('/').pop().split('?')[0].replace(/\.png$/,'');
    const original=actionAliases[file]?file:img.dataset.platformIcon||file;
    const stateArtwork=/^collaboration/.test(original)&&!['collaboration-new','collaboration-create-lightning','collaboration-open-original-record','collaboration-original-redirect','collaboration-complete'].includes(original);
    const name=stateArtwork?null:(actionAliases[original]||(original==='mark-as-shipped'?'shipped':null));
    if(name)img.dataset.platformIcon='action:'+name;
   }
   if(img.dataset.platformIcon?.startsWith('action:')){img.classList.add('professional-action-art');}
   if(img.dataset.platformIcon){const src=source(img.dataset.platformIcon);if(img.getAttribute('src')!==src)img.setAttribute('src',src);}});
  // Normalize every parent before measuring any peer; apply dimensions only after all reads.
  images.forEach(prepareCenter);const sizes=new Map();
  for(const img of images){const parent=img.parentElement;if(img.dataset.platformIcon!=='action:actions'||!parent?.matches('button,summary,a')||!parent.closest('.table-widget'))continue;const rail=parent.closest('.table-overview-rail,.order-engagement'),chat=rail?.querySelector('.collaboration-row-button'),style=chat?getComputedStyle(chat):null;sizes.set(img,{width:style?parseFloat(style.width):0,height:style?parseFloat(style.height):0});}
  images.forEach(img=>center(img,sizes.get(img)));
 }
 function refresh(root=document){refreshMany([root]);}
 window.NextAiIcons=Object.freeze({source,create,refresh});
 // Inspect only newly inserted subtrees, never rescan the entire platform for a chat update.
 new MutationObserver(records=>{const added=new Set();records.forEach(record=>{if(record.type==='attributes')added.add(record.target);record.addedNodes.forEach(node=>{if(node.nodeType===1)added.add(node);});});const roots=[];for(const node of added){let nested=false;for(let parent=node.parentElement;parent;parent=parent.parentElement){if(added.has(parent)){nested=true;break;}}if(node.isConnected&&!nested)roots.push(node);}if(roots.length)refreshMany(roots);}).observe(document.documentElement,{childList:true,subtree:true,attributes:true,attributeFilter:['src']});
 refresh();
})();
