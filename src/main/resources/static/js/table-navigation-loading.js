/* Feedback for read-only Marketplace navigation. Never starts a request or collector. */
(()=>{'use strict';
 if(window.NextAiTableNavigationLoading)return;
 const target='/app/marketplace-skus';let active=null;
 const eligible=url=>{try{const u=new URL(url,location.href);return u.origin===location.origin&&u.pathname===target&&!(u.pathname===location.pathname&&u.search===location.search&&u.href.includes('#'));}catch{return false;}};
 const slot=host=>{let spinner=host.querySelector('.table-navigation-loading-slot');if(!spinner){spinner=host.querySelector('.table-search-spinner')||document.createElement('span');spinner.classList.add('table-search-spinner','table-navigation-loading-slot');spinner.setAttribute('aria-hidden','true');spinner.removeAttribute('role');spinner.removeAttribute('aria-label');if(!spinner.parentElement)host.append(spinner);}return spinner;};
 function reset(){if(!active)return;const {spinner,region,toolbar,input,live}=active;spinner.classList.remove('table-navigation-loading-pending','table-navigation-loading-visible');region?.removeAttribute('aria-busy');toolbar?.removeAttribute('aria-busy');input?.removeAttribute('aria-busy');live.textContent='';active=null;}
 function begin(control){
  reset();if(!control?.isConnected)return;
  const card=control.closest('[data-table-composition],.data-card'),toolbar=card?.querySelector('.table-standard-toolbar'),host=toolbar||control;
  const spinner=slot(host),region=card?.querySelector('[data-table-widget]')||host;
  let live=host.querySelector('[data-table-navigation-status]');if(!live){live=document.createElement('span');live.className='sr-only';live.dataset.tableNavigationStatus='true';live.setAttribute('role','status');live.setAttribute('aria-live','polite');host.append(live);}
  spinner.classList.add('table-navigation-loading-pending');region.setAttribute('aria-busy','true');toolbar?.setAttribute('aria-busy','true');const input=control.matches('input')?control:null;input?.setAttribute('aria-busy','true');
  active={spinner,region,toolbar,input,live};
  spinner.classList.add('table-navigation-loading-visible');live.textContent='Loading results';
 }
 function prepare(){
  for(const link of document.querySelectorAll('a[href]'))if(eligible(link.href)&&!link.closest('[data-table-composition],.data-card'))slot(link);
  if(location.pathname===target)for(const toolbar of document.querySelectorAll('[data-table-composition] .table-standard-toolbar'))slot(toolbar);
 }
 document.addEventListener('click',event=>{
  if(event.button!==0||event.ctrlKey||event.metaKey||event.shiftKey||event.altKey)return;
  const link=event.target.closest('a[href]');
  if(link&&eligible(link.href)&&(!link.target||link.target==='_self')&&!link.hasAttribute('download'))queueMicrotask(()=>{if(!event.defaultPrevented)begin(link);});
  else if(location.pathname===target){if(link)reset();const control=event.target.closest('[data-sku-channel],[data-sku-clear-condition]');if(control)begin(control);}
 });
 document.addEventListener('change',event=>{if(location.pathname===target&&event.target.matches('[data-sku-view-filter]'))begin(event.target);});
 document.addEventListener('table:search-navigation',()=>{if(location.pathname===target)begin(document.activeElement);});
 document.addEventListener('submit',event=>{const form=event.target;if(form.method?.toLowerCase()!=='get')reset();if(form.method?.toLowerCase()==='get'&&eligible(form.action))queueMicrotask(()=>{if(!event.defaultPrevented)begin(form.querySelector('input,button')||form);});});
 function searchInput(input){return location.pathname===target&&input?.matches('input[type=search][name=q]')&&input.closest('[data-table-composition],.data-card')?.querySelector('[data-table-widget=marketplace-skus],[data-table-widget=shopify-marketplace-skus]');}
 function cancelRead(input){window.stop();reset();document.dispatchEvent(new CustomEvent('table:read-navigation-cancelled',{detail:{path:target,input}}));}
 document.addEventListener('input',event=>{if(active&&searchInput(event.target))cancelRead(event.target);},true);
 document.addEventListener('keydown',event=>{if(event.key==='Escape'&&active&&!event.target.closest?.('dialog,[role=dialog],form[method=post]'))cancelRead(searchInput(event.target)?event.target:null);});
 window.addEventListener('pageshow',reset);window.addEventListener('pagehide',reset);
 window.NextAiTableNavigationLoading={begin,reset};
 if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',prepare);else prepare();
})();
