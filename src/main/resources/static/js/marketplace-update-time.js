/* Presentation only: never requests marketplace data or changes an update instant. */
(()=>{'use strict';
 const zone='America/Los_Angeles',day=new Intl.DateTimeFormat('en-CA',{timeZone:zone,year:'numeric',month:'2-digit',day:'2-digit'}),clock=new Intl.DateTimeFormat('en-US',{timeZone:zone,hour:'numeric',minute:'2-digit',hour12:true}),date=new Intl.DateTimeFormat('en-US',{timeZone:zone,month:'numeric',day:'numeric',year:'2-digit'});
 function format(value,now=new Date()) {const instant=new Date(value);if(!value||!Number.isFinite(instant.getTime()))return null;return (day.format(instant)===day.format(now)?'':date.format(instant)+' · ')+clock.format(instant);}
 window.NextAiMarketplaceUpdateTime={format,zone};
 for(const node of document.querySelectorAll('[data-sku-last-check][data-updated-at]')){if(node.dataset.marketplace!=='ATVPDKIKX0DER'){node.textContent=node.dataset.originalCheck||'Not yet updated';node.removeAttribute('title');continue;}const value=format(node.dataset.updatedAt);node.textContent=value?'Updated at '+value:'Not yet updated';node.title='SKU update time · America/Los_Angeles (Pacific time)';}
})();
