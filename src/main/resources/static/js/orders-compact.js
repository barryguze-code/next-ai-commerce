(()=>{'use strict';
 const url=new URL(location.href),cookie='orders_fulfillment',amazon=document.querySelector('[data-order-summary]')?.dataset.summaryProvider==='AMAZON';
 const selected=url.searchParams.get('f_channel')||'';
 if(amazon&&url.searchParams.has('f_channel')&&['','FBM','FBA'].includes(selected))document.cookie=cookie+'='+selected+'; Max-Age=31536000; Path=/; SameSite=Lax'+(location.protocol==='https:'?'; Secure':'');
 function enhance(){
  const heading=document.querySelector('.stream-heading'),note=document.querySelector('.order-toolbar>div>p');
  if(heading&&note){note.classList.add('order-heading-note');heading.append(note);}
  const plus=document.querySelector('.smart-tag-add');
  if(amazon&&plus&&!plus.parentElement.querySelector('.order-fulfillment-tabs')){
   const nav=document.createElement('nav');nav.className='order-fulfillment-tabs';nav.setAttribute('aria-label','Fulfillment channel');
   for(const [value,label] of [['','All'],['FBA','FBA'],['FBM','FBM']]){const link=document.createElement('a'),next=new URL(location.href);next.searchParams.set('f_channel',value);next.searchParams.delete('page');next.searchParams.delete('goToPage');link.href=next;link.textContent=label;if(value===selected)link.setAttribute('aria-current','page');link.onclick=()=>{document.cookie=cookie+'='+value+'; Max-Age=31536000; Path=/; SameSite=Lax'+(location.protocol==='https:'?'; Secure':'');};nav.append(link);}plus.after(nav);
  }

 }
 let pending=false;new MutationObserver(()=>{if(pending)return;pending=true;queueMicrotask(()=>{pending=false;enhance()})}).observe(document.querySelector('.orders-workspace'),{childList:true,subtree:true});enhance();
})();
