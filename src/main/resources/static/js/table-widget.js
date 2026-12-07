(()=>{
if(window.NextAiTableWidget)return;
// Keep order warnings in the browser top layer, outside the table's clipping region.
document.addEventListener('toggle',event=>{
  const details=event.target;if(!details.matches?.('.order-stage-actions'))return;
  const panel=details.querySelector('nav');if(!panel)return;
  if(!details.open){if(panel.matches(':popover-open'))panel.hidePopover();return;}
  document.querySelectorAll('.order-stage-actions[open]').forEach(other=>{if(other!==details)other.open=false;});
  panel.setAttribute('popover','manual');
  panel.style.setProperty('position','fixed','important');panel.style.margin='0';
  panel.style.setProperty('inset','auto','important');
  panel.style.maxHeight='calc(100dvh - 24px)';panel.style.overflowY='auto';
  if(panel.showPopover&&!panel.matches(':popover-open'))panel.showPopover();
  const anchor=details.querySelector('summary').getBoundingClientRect(),box=panel.getBoundingClientRect();
  panel.style.setProperty('left',Math.max(12,Math.min(anchor.left,innerWidth-box.width-12))+'px','important');
  panel.style.setProperty('top',Math.max(12,Math.min(anchor.bottom+8,innerHeight-box.height-12))+'px','important');
},true);
window.addEventListener('resize',()=>document.querySelectorAll('.order-stage-actions[open]').forEach(d=>d.open=false));
document.addEventListener('pointerdown',event=>document.querySelectorAll('.table-row-warning[open],.order-stage-actions[open]').forEach(details=>{if(!details.contains(event.target))details.open=false}));
document.addEventListener('keydown',event=>{if(event.key==='Escape')document.querySelectorAll('.order-stage-actions[open]').forEach(details=>{details.open=false;details.querySelector('summary')?.focus()})});
function read(key){return window.NextAiTablePreferences?.read(key)||null}
function write(key,value){window.NextAiTablePreferences?.write(key,value)}
function overviewIcon(name){if(window.NextAiIcons)return window.NextAiIcons.create(name);const img=document.createElement('img');const file={actions:'actions-ai-human',alert:'actions-ai-human-alert'}[name]||name;img.src=(name==='actions'||name==='alert')?'/images/platform/optimized32/actions-owner-20261111.png?v=1.14.4':'/images/platform/table/'+file+'.png?v=20260919-17';img.alt='';img.className='platform-icon';return img;}
function actionTrigger(element,warning){
  element.classList.add('table-action-trigger');
  element.classList.toggle('needs-attention',Boolean(warning));
  const image=overviewIcon(element.disabled?'actions-inactive':warning?'alert':'actions');element.replaceChildren(image);
}
function metadata(el,index){
  const title=el.dataset.title||el.textContent.replace(/[↑↓]/g,'').trim();
  const id=el.dataset.column||title.toLowerCase().replace(/[^a-z0-9]+/g,'-').replace(/(^-|-$)/g,'')||'column-'+index;
  el.dataset.column=id;
  return{id,title,required:el.dataset.columnRequired==='true'||index===0||['action','actions'].includes(id),defaultVisible:el.dataset.defaultHidden!=='true'};
}
function tableColumns(root){return [...root.querySelectorAll('thead th')].map((th,index)=>{const column=metadata(th,index);[...root.tBodies].forEach(body=>[...body.rows].forEach(row=>{if(row.cells[index]&&!row.cells[index].hasAttribute('colspan'))row.cells[index].dataset.column=column.id}));return column})}
function gridColumns(root){
  if(root.dataset.gridRow){const headings=[...root.querySelectorAll('.table-grid-header>*')];headings.forEach(metadata);root.querySelectorAll(root.dataset.gridRow).forEach(row=>[...row.children].forEach((cell,index)=>{if(headings[index])cell.dataset.column=headings[index].dataset.column}))}
  if(root.dataset.tableWidget==='orders')root.querySelectorAll('.order-item').forEach(row=>{
    const set=(el,id)=>{if(el){el.dataset.column=id;el.dataset.title=id}};
    set(row.querySelector('.item-product'),'product');set(row.querySelector('.item-order-reference'),'order');
    const numbers=row.querySelectorAll(':scope > .item-number');['quantity','sales','available'].forEach((id,index)=>set(numbers[index],id));
    set(row.querySelector('.item-actions'),'action');
  });
  const seen=new Map();root.querySelectorAll('.table-grid-header [data-column]').forEach((el,index)=>seen.set(el.dataset.column,metadata(el,index)));
  root.querySelectorAll('[data-column]').forEach((el,index)=>{if(!seen.has(el.dataset.column))seen.set(el.dataset.column,metadata(el,index))});
  return [...seen.values()];
}
function decorateRecordActionEntries(content,menu){
content.querySelectorAll('a,button').forEach(control=>{
          if(control.closest('.table-action-heading'))return;
          control.classList.add('table-action-entry');
          const icon=document.createElement('span');icon.className='table-action-icon';icon.setAttribute('aria-hidden','true');
          icon.textContent=(control.dataset.actionIcon?.startsWith('action:')?'':control.dataset.actionIcon)||(control.matches('[data-open-selection]')?'⇉':menu?'↗':'±');
          if(control.dataset.actionIcon?.startsWith('action:')&&window.NextAiIcons){icon.replaceChildren(window.NextAiIcons.create(control.dataset.actionIcon));icon.dataset.artReady='true';}
          else if(control.dataset.actionIcon?.startsWith('action:')&&control.dataset.actionImage?.startsWith('/images/platform/actions/')){const img=document.createElement('img');img.src=control.dataset.actionImage;img.alt='';img.dataset.platformIcon=control.dataset.actionIcon;icon.replaceChildren(img);icon.dataset.artReady='true';}
          else if(control.dataset.actionKey&&window.NextAiIcons)icon.replaceChildren(window.NextAiIcons.create('action:'+control.dataset.actionKey));
          if(control.dataset.actionImage?.startsWith('/images/platform/table/')){const img=document.createElement('img');img.src=control.dataset.actionImage;img.alt='';img.width=24;img.height=24;img.style.objectFit='contain';icon.replaceChildren(img);}
          const label=document.createElement('span');label.className='table-action-label';
          const strong=document.createElement('strong');strong.textContent=control.textContent.trim()||control.getAttribute('aria-label')||control.title||'Open';
          const small=document.createElement('small');small.textContent=control.dataset.actionDescription||(control.matches('[data-open-selection]')?'Open your checked documents in one workspace':menu?(document.body.classList.contains('platform-standard-tables')?'Open this record’s settings':'Open only this document; keep your selection'):'Update stock for the mapped products');
          label.append(strong,small);control.replaceChildren(icon,label);
        });
}
function prepareContextColumn(root,scrollHost=null){
  const isTable=root.matches('table'),header=root.querySelector(isTable?'thead tr':'.table-grid-header');
  if(!header||header.querySelector('[data-column=record-context]'))return;
  const records=isTable?[...root.querySelectorAll('tbody tr')].filter(row=>!row.querySelector('[colspan]')):[...root.querySelectorAll('.order-item')];
  const hydrate=new Map();
  records.filter(row=>row.dataset.entityType&&row.dataset.entityId&&!row.querySelector('.collaboration-row-button')).forEach(row=>{
    const button=document.createElement('button');button.type='button';button.className='collaboration-row-button';
    for(const name of ['entityType','entityId','title','canCollaborate'])button.dataset[name]=row.dataset[name]||'';
    button.dataset.canCollaborate=row.dataset.canCollaborate==='true'?'true':'false';
    button.dataset.parentUrl=row.dataset.parentUrl||location.pathname+location.search;button.dataset.totalCount='0';button.dataset.activeCount='0';
    button.title='Start collaboration';button.setAttribute('aria-label','Start collaboration for '+(row.dataset.title||'this record'));
    button.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 5.5h14v9H9l-4 4v-13Z"/></svg>';
    button.onclick=()=>window.openRecordCollaboration?.(button);
    row.lastElementChild.append(button);
    if(!hydrate.has(button.dataset.entityType))hydrate.set(button.dataset.entityType,[]);
    hydrate.get(button.dataset.entityType).push(button);
  });
  // Batched, tenant-authorized summaries: never a request per row.
  hydrate.forEach(async(buttons,type)=>{
    for(let offset=0;offset<buttons.length;offset+=250){
      const batch=buttons.slice(offset,offset+250),params=new URLSearchParams({entityType:type});
      [...new Set(batch.map(button=>button.dataset.entityId))].forEach(id=>params.append('entityId',id));
      try{
        const response=await fetch((type==='GLOBAL_PRODUCT'?'/app/platform/catalog/discussions':'/app/collaboration')+'/summaries?'+params,{headers:{Accept:'application/json'}});
        if(!response.ok)throw new Error('History unavailable');
        const summaries=await response.json();
        batch.forEach(button=>{const summary=summaries[button.dataset.entityId]||{};
          ['activeCount','totalCount','closedCount'].forEach(key=>button.dataset[key]=String(summary[key]||0));
          window.prepareRecordCollaboration?.(button);
        });
      }catch(_){batch.forEach(button=>button.title='Conversation history unavailable. Click to retry.')}
    }
  });
  // Picture-first rows own their chat and actions on the product image.  Do not
  // create the legacy leading context rail beside an image-based product cell.
  if(records.some(row=>row.querySelector('[data-picture-actions]'))){
    root.classList.add('table-picture-first');
    records.forEach(row=>{
      const action=row.querySelector('[data-context-action]');
      if(action){
        const shelf=row.querySelector('.shelf-status:not(.healthy):not(.undated)');
        action.dataset.warningText=shelf?shelf.parentElement.textContent.trim():'';
        action.title=(action.dataset.warningText? action.dataset.warningText+' · ':'')+'Inventory actions';
      }
    });
    if(!isTable)root.querySelectorAll('.order-actions').forEach(el=>el.hidden=true);
    return;
  }
  if(!records.some(row=>row.querySelector('.collaboration-row-button')||row.closest('.order-row')?.querySelector('.collaboration-row-button'))&&root.dataset.tableCollaboration!=='none')return;
  if(header.firstElementChild)header.firstElementChild.dataset.columnRequired='true';
  const heading=document.createElement(isTable?'th':'span');heading.dataset.column='record-context';heading.dataset.title='Conversation and alerts';heading.dataset.columnRequired='true';heading.dataset.noSort='true';heading.setAttribute('aria-label','Conversation and alerts');header.prepend(heading);
  if(isTable)root.querySelectorAll('tbody [colspan]').forEach(cell=>cell.colSpan++);
  records.forEach(row=>{
    const context=row.closest('.order-row')||row,source=context.querySelector('.collaboration-row-button');
    const cell=document.createElement(isTable?'td':'div');cell.dataset.column='record-context';cell.className='table-context-cell';row.prepend(cell);
    if(source){const button=isTable?source:source.cloneNode(true);cell.append(button);window.prepareRecordCollaboration?.(button)}
    {
      const shelf=row.querySelector('.shelf-status:not(.healthy):not(.undated)');
      const warning=context.querySelector('.shortage-message')||(shelf?shelf.parentElement:null)||row.querySelector('[data-row-warning]');
      const action=row.querySelector('[data-context-action]');
      if(action){
        cell.append(action);
        action.classList.add('table-context-action');
        action.classList.toggle('needs-attention',Boolean(warning));
        actionTrigger(action,warning);
        action.dataset.warningText=warning?warning.textContent.trim():'';
        action.title=action.hasAttribute('data-manage-member')?'Manage role and store access':(warning?warning.textContent.trim()+' · ':'')+'Inventory actions';
        action.setAttribute('aria-label',action.hasAttribute('data-manage-member')?'Manage access for '+action.dataset.name:(warning?'Review warning and actions for ':'Actions for ')+(row.dataset.product||'this record'));
      }else if(warning||row.querySelector('[data-context-menu]')){
        const menu=row.querySelector('[data-context-menu]');
        const details=document.createElement('details');details.className='table-row-warning';
        details.addEventListener('click',event=>{if(!menu?.hasAttribute('data-fba-parent-menu'))event.stopPropagation();});
        const summary=document.createElement('summary');summary.textContent=warning?'!':'⋯';summary.title=menu?'Document actions':'Stock needs attention';summary.setAttribute('aria-label',menu?'Actions for '+(menu.dataset.title||'this record'):'Show stock warning');
        actionTrigger(summary,warning);
        summary.title=warning?'Needs attention · Open actions':'Open actions';
        summary.setAttribute('aria-label',(warning?'Needs attention. ':'')+(menu?'Open actions for '+(menu.dataset.title||'this record'):'Open stock actions'));
        details.classList.toggle('table-row-menu',!warning);
        const panel=document.createElement('div');panel.className='table-warning-panel';
        if(warning&&menu){const alert=document.createElement('p');alert.className='platform-action-warning';alert.textContent=warning.textContent.trim();panel.append(alert);}
        if(warning&&!menu){if(warning.matches('td')){const copy=document.createElement('div');copy.textContent=warning.textContent.trim();panel.append(copy)}else panel.append(warning.cloneNode(true));}
        if(menu)panel.append(menu);
        const content=menu||panel.querySelector('.shortage-message')||panel;
        const header=document.createElement('header');header.className='table-action-heading';
        const title=document.createElement('strong');title.textContent=menu?.hasAttribute('data-fba-parent-menu')?'Actions':menu?.dataset.title||context.querySelector('.item-product-copy strong,.item-product strong')?.textContent||'Inventory readiness';
        const subtitle=document.createElement('small');subtitle.textContent=warning?(warning.querySelector('span')?.textContent||warning.textContent).trim():menu?.querySelector('p')?.textContent||'Choose an action';
        const copy=document.createElement('div');copy.append(title);if(!menu?.hasAttribute('data-fba-parent-menu'))copy.append(subtitle);
        const close=document.createElement('button');close.type='button';close.textContent='×';close.setAttribute('aria-label','Close actions');close.onclick=()=>{details.open=false;summary.focus()};
        header.append(copy,close);panel.prepend(header);
        if(menu){menu.querySelector(':scope > strong')?.remove();menu.querySelector(':scope > p')?.remove();}
        else content.querySelector(':scope > span:first-child')?.remove();
        decorateRecordActionEntries(content,menu);
        details.append(summary,panel);cell.append(details);
        details.addEventListener('toggle',()=>{if(!details.open){if(panel.matches(':popover-open'))panel.hidePopover();return;}if(document.body.classList.contains('platform-standard-tables')){panel.setAttribute('popover','manual');panel.style.margin='0';panel.style.inset='auto';if(!panel.matches(':popover-open'))panel.showPopover();}if(details.open){const box=summary.getBoundingClientRect();panel.style.top=Math.max(12,Math.min(box.bottom+6,innerHeight-panel.offsetHeight-12))+'px';panel.style.left=Math.max(12,Math.min(box.right+8,innerWidth-panel.offsetWidth-12))+'px'}});
        details.addEventListener('keydown',event=>{if(event.key==='Escape'){details.open=false;summary.focus()}});
        const scroll=scrollHost||root.closest('.table-wrap')||root;
        if(scrollHost||root.closest('main[data-purchasing-status=other]')){if(!scroll.dataset.purchasingActionScroll){scroll.dataset.purchasingActionScroll='true';scroll.addEventListener('scroll',()=>scroll.querySelectorAll('.table-row-warning[open]').forEach(menu=>{menu.open=false;}),{passive:true});}}
        else scroll.addEventListener('scroll',()=>details.open=false,{passive:true});
      }
    }
  });
  if(isTable){
    const actionHeading=header.querySelector('[data-context-actions]');
    if(actionHeading){
      const index=[...header.children].indexOf(actionHeading);
      records.forEach(row=>row.cells[index]?.remove());
      actionHeading.remove();
      root.querySelectorAll('tbody [colspan]').forEach(cell=>cell.colSpan--);
    }
  }
  if(!isTable)root.querySelectorAll('.order-actions').forEach(el=>el.hidden=true);
}
function suggestionActions(row,rail,menu=null){if(rail.querySelector('.table-row-warning,[data-context-action]'))return;
      const label=row.dataset.title||row.dataset.product||row.querySelector('strong')?.textContent||'Record';
      const details=document.createElement('details');details.className='table-row-warning';
      const trigger=document.createElement('summary');trigger.setAttribute('aria-label','Actions for '+label);trigger.title='Actions and suggestions';actionTrigger(trigger,false);
      const panel=document.createElement('div');panel.className='table-warning-panel';panel.dataset.title=label;panel.setAttribute('popover','manual');
      const header=document.createElement('header');header.className='table-action-heading';
      const copy=document.createElement('div'),title=document.createElement('strong'),hint=document.createElement('small');title.textContent=label;hint.textContent='Have an idea for this record? Share it with R&D.';copy.append(title);if(!menu)copy.append(hint);
      const close=document.createElement('button');close.type='button';close.textContent='×';close.setAttribute('aria-label','Close actions');close.onclick=()=>{details.open=false;trigger.focus()};header.append(copy,close);panel.append(header);if(menu){decorateRecordActionEntries(menu,menu);panel.append(menu);}
      details.append(trigger,panel);rail.append(details);details.addEventListener('click',event=>event.stopPropagation());
      details.addEventListener('toggle',()=>{
        if(!details.open){if(panel.matches(':popover-open'))panel.hidePopover();return;}
        panel.style.position='fixed';panel.style.inset='auto';panel.style.margin='0';panel.showPopover();
        const rect=trigger.getBoundingClientRect();panel.style.left=Math.max(12,Math.min(rect.right+8,innerWidth-panel.offsetWidth-12))+'px';panel.style.top=Math.max(12,Math.min(rect.bottom+6,innerHeight-panel.offsetHeight-12))+'px';
      });
      details.addEventListener('keydown',event=>{if(event.key==='Escape'){details.open=false;trigger.focus()}});
}
window.prepareRecordSuggestionActions=suggestionActions;
function prepareOverview(root){
  if(!root.matches('table')||!root.tHead||root.dataset.overviewReady)return;
  root.dataset.overviewReady='true';
  const header=root.tHead.rows[0];if(!header)return;
  let heading=header.querySelector('[data-column=record-context]');
  if(!heading){heading=document.createElement('th');heading.dataset.column='record-context';header.prepend(heading);root.querySelectorAll('tbody [colspan]').forEach(cell=>cell.colSpan++);}
  heading.dataset.columnRequired='true';heading.dataset.noSort='true';heading.dataset.title='Record';heading.textContent='Record';heading.setAttribute('aria-label','Record');
  [...root.tBodies].flatMap(body=>[...body.rows]).filter(row=>!row.querySelector('[colspan]')).forEach(row=>{
    let cell=row.querySelector('[data-column=record-context]');
    if(!cell){cell=document.createElement('td');cell.dataset.column='record-context';row.prepend(cell);}
    cell.classList.add('table-context-cell','table-overview-cell');
    const rail=document.createElement('div');rail.className='table-overview-rail';
    while(cell.firstChild)rail.append(cell.firstChild);
    const avatar=row.querySelector('.product-avatar,.channel-avatar'),upload=avatar?.closest('.product-image-upload');
    const picture=upload||avatar||document.createElement('span');picture.classList.add('table-overview-picture');
    if(root.matches('.fba-shipment-table')){{const pin=document.createElement('span');pin.className='fba-origin-pin';const art=overviewIcon('action:location');art.classList.add('fba-parent-origin-art');pin.append(art);const state=(row.dataset.shipFromState||'').trim();if(state&&state!=='—'){const label=document.createElement('span');label.className='fba-origin-state-overlay';label.textContent=state;pin.append(label);}picture.append(pin);}const postal=document.createElement('span');postal.className='fba-origin-postal';postal.textContent=row.dataset.shipFromPostal||'—';postal.title=row.dataset.shipFromPostal||'Ship from postal code not supplied';postal.setAttribute('aria-label','Ship from postal code: '+(row.dataset.shipFromPostal||'not supplied'));picture.classList.add('fba-origin-frame');const city=document.createElement('small');city.className='fba-origin-city';const origin=[row.dataset.shipFromCity,row.dataset.shipFromState].filter(value=>value&&value!=='—');city.textContent=row.dataset.shipFromCity||'Not supplied';picture.append(postal,city);picture.setAttribute('role','img');picture.setAttribute('aria-label','Ship from '+(origin.join(', ')||'origin not supplied')+' · '+(row.dataset.shipFromPostal||'postal code not supplied'));picture.removeAttribute('title');picture.removeAttribute('data-tooltip');picture.querySelectorAll('[title],[data-tooltip]').forEach(node=>{node.removeAttribute('title');node.removeAttribute('data-tooltip');});}
    if(avatar?.matches('.channel-avatar')&&row.dataset.countryFlag){const flag=document.createElement('span');flag.className='connection-country-flag';flag.textContent=row.dataset.countryFlag;picture.append(flag);picture.classList.add('connection-record-logo');}
    if(!avatar&&!root.matches('.fba-shipment-table')){const label=row.dataset.title||row.dataset.product||row.querySelector('strong')?.textContent||'Record';const src=row.dataset.image||row.querySelector('.collaboration-row-button')?.dataset.image;
      const initials=document.createElement('b');initials.textContent=label.trim().split(/\s+/).slice(0,2).map(word=>word[0]).join('').toUpperCase();picture.append(initials);
      if(src){const img=document.createElement('img');img.src=src;img.alt='';img.loading='lazy';img.decoding='async';initials.hidden=true;img.onerror=()=>{img.remove();initials.hidden=false};picture.append(img);}
    }
    const chat=rail.querySelector('.collaboration-row-button')||row.querySelector('.collaboration-row-button');
    if(chat)rail.prepend(chat);
    else if(root.dataset.tableCollaboration!=='none'){const button=document.createElement('button');button.type='button';button.disabled=true;button.title='Collaboration unavailable for this record';button.append(overviewIcon('collaboration-no-message-gray'));rail.prepend(button);}
    const action=row.querySelector('[data-context-action]');
    if(action&&!rail.contains(action)){actionTrigger(action,action.dataset.warningText);rail.append(action);}
    if(!rail.querySelector('.table-action-trigger')){
      // Even a read-only record can contribute an idea; never invent a write action.
      suggestionActions(row,rail);
    }
    const layout=document.createElement('div');layout.className='table-overview-layout';
    layout.append(picture,rail);cell.append(layout);
  });
}
function purchasingChart(el){return !!el.closest('main[data-purchasing-status],table[data-table-widget="replenishment-draft"],.rp-sku-details[data-details-scope]');}
function ordersWeeklyChart(el){return !!el.closest('main.orders-workspace .item-weekly-sales[data-column="four-week-sales"]');}
function weeklyScale(el){
  if(!purchasingChart(el)&&!ordersWeeklyChart(el))return;
  const product=el.closest('[data-replenishment-row]'),pack=Number(product?.dataset.pack),cases=!!(product&&el.closest('.item-weekly-sales')&&Number.isFinite(pack)&&pack>0),maximum=Number(el.dataset.weeklyMax);if(!Number.isFinite(maximum)||maximum<0)return;
  const peak=cases?maximum/pack:maximum;let upper=0;if(peak>0){const raw=peak/2,power=10**Math.floor(Math.log10(raw)),step=[1,2,2.5,5,10].map(n=>n*power).find(n=>n>=raw);upper=Math.ceil(peak/step)*step;}
  el.classList.add('rp-weekly-chart');if(ordersWeeklyChart(el))el.classList.add('orders-weekly-chart');let axis=el.querySelector('.rp-weekly-axis');if(!axis){axis=document.createElement('small');axis.className='rp-weekly-axis';axis.setAttribute('aria-hidden','true');el.append(axis);}
  const ticks=upper?[upper,upper/2,0]:[0];let labels=[];for(let digits=peak<1?2:0;digits<=8;digits++){labels=ticks.map(n=>new Intl.NumberFormat('en-US',{notation:upper>=1000?'compact':'standard',maximumFractionDigits:digits}).format(n));if(new Set(labels).size===labels.length)break;}
  axis.replaceChildren();ticks.forEach((n,index)=>{const tick=document.createElement('i');tick.textContent=labels[index];tick.style.top=(upper?index/(ticks.length-1)*100:100)+'%';axis.append(tick);});
  el.querySelectorAll(':scope>span[data-week]').forEach(bar=>{const value=Number(bar.dataset.value)/(cases?pack:1);bar.style.height=Math.max(2,upper?32*value/upper:0)+'px';});el.setAttribute('aria-label','Weekly '+(cases?'demand in cases':product?'demand in units':'sold SKU units')+'; scale 0 to '+upper+(cases?' cases; '+maximum+' units / '+pack+' units per case':' units'));
}

function prepareSalesBars(root){
  root.querySelectorAll('.weekly-sales:not([data-bars-ready])').forEach(el=>{
    const values=el.textContent.split('|').map(value=>Number(value.trim()));
    if(values.length!==4||values.some(value=>!Number.isFinite(value)||value<0))return;
    el.dataset.barsReady='true';el.parentElement.dataset.exportValue=values.join(' | ');
    el.classList.add('weekly-sales-bars');el.textContent='';
    el.dataset.weeklyMax=String(Math.max(...values));const max=Math.max(1,...values),anchor=new Date(root.dataset.salesAsOf||Date.now());
    values.forEach((value,index)=>{
      const bar=document.createElement('span');bar.textContent=String(value);bar.dataset.value=String(value);bar.style.height=Math.max(2,32*value/max)+'px';bar.dataset.week=String(index);
      const end=new Date(anchor.getTime()-(3-index)*7*86400000),start=new Date(end.getTime()-7*86400000);
      bar.title=start.toLocaleDateString('en-US',{month:'2-digit',day:'2-digit',year:'2-digit'})+' – '+end.toLocaleDateString('en-US',{month:'2-digit',day:'2-digit',year:'2-digit'})+': '+value+' units (rolling 7 days)';
      const product=el.closest('[data-replenishment-row]'),pack=Number(product?.dataset.pack);
      if(product&&el.closest('.item-weekly-sales')&&Number.isFinite(pack)&&pack>0){const quantity=value/pack>0&&value/pack<0.01?'<0.01':(Math.abs(value/pack*100-Math.round(value/pack*100))>0.000001?'≈ ':'')+new Intl.NumberFormat(undefined,{maximumFractionDigits:2}).format(value/pack),date=d=>d.toLocaleDateString('en-US',{month:'2-digit',day:'2-digit'});bar.dataset.tooltipMultiline='true';bar.title='Rolling 7 days\n'+date(start)+' - '+date(end)+'\n'+quantity+' case ('+value+' units)';}
      if(purchasingChart(el)&&el.closest('.rp-sku-details')){const date=d=>d.toLocaleDateString('en-US',{month:'2-digit',day:'2-digit'});bar.dataset.tooltipMultiline='true';bar.title=date(start)+' - '+date(end)+'\n'+value+' unit';}
      if(ordersWeeklyChart(el)){const date=d=>d.toLocaleDateString('en-US',{month:'2-digit',day:'2-digit'});bar.dataset.tooltipMultiline='true';bar.title=date(start)+' - '+date(end)+'\n'+value+' unit';}
      bar.setAttribute('aria-label',bar.title+(product&&el.closest('.item-weekly-sales')&&Number.isFinite(pack)&&pack>0?' · '+value+' units / '+pack+' units per case = '+(value/pack)+' cases':'')+' · '+start.getFullYear()+'–'+end.getFullYear());bar.tabIndex=0;el.append(bar);
    });
    el.removeAttribute('title');weeklyScale(el);
  });
}
function init(root){
  const key=root.dataset.tableWidget;if(!key)return;window.NextAiTableComposition?.prepare(root);
  if(key==='orders'){
    const header=root.querySelector('.table-grid-header');
    const fulfillment=header?.querySelector('[data-column=action]');if(fulfillment){fulfillment.dataset.title='Actions';fulfillment.textContent='Actions';}
    const available=header?.querySelector('[data-column=available]'),buyBox=header?.querySelector('[data-column=buy-box]');if(available&&buyBox)header.insertBefore(available,buyBox);
    if(header&&!header.querySelector('[data-column=picture]')){
      const cell=document.createElement('span');cell.dataset.column='picture';cell.dataset.columnRequired='true';cell.dataset.title='Record';cell.textContent='Record';header.prepend(cell);
    }
    root.querySelectorAll('.order-item').forEach(row=>{
      const stage=row.querySelector('[data-picture-actions]');if(!stage)return;
      let picture=row.querySelector(':scope > .order-picture-cell'),actions=row.querySelector(':scope > .order-engagement');
      if(!picture){picture=document.createElement('div');picture.className='order-picture-cell';picture.dataset.column='picture';row.prepend(picture);picture.append(stage);}
      if(!actions){actions=document.createElement('div');actions.className='order-engagement';picture.append(actions);}
      const image=stage.querySelector('img');
      const initials=()=>{const label=stage.dataset.productTitle||stage.dataset.sellerSku||row.querySelector('.item-product-copy')?.textContent||'Item';const fallback=document.createElement('span');fallback.className='table-record-initials';fallback.textContent=label.trim().split(/\s+/).slice(0,2).map(word=>word[0]).join('').toUpperCase();fallback.setAttribute('aria-label',label);stage.querySelector('.table-record-initials')?.remove();if(image)image.hidden=true;stage.prepend(fallback);};
      if(!image||image.complete&&!image.naturalWidth)initials();if(image)image.addEventListener('error',initials,{once:true});
      stage.querySelectorAll('.order-stage-chat,.order-picture-more').forEach(button=>actions.append(button));
    });
  }
  prepareContextColumn(root);
  if(root.dataset.overviewReady==='true')root.querySelectorAll('.table-overview-rail [data-context-action]').forEach(action=>actionTrigger(action,action.closest('tr')?.querySelector('.shelf-status:not(.healthy):not(.undated)')));
  else prepareOverview(root);
  prepareSalesBars(root);
  root.classList.add('table-widget');
  root.querySelectorAll('.order-product-stage.product-thumbnail-slot,tr[data-product-photo=true] .table-overview-picture,tr[data-replenishment-row] .table-overview-picture').forEach(picture=>picture.classList.add('product-thumbnail-slot','platform-product-photo'));

  const isTable=root.matches('table'),defaults=isTable?tableColumns(root):gridColumns(root);if(!defaults.length)return;
  const stored=read(key)||{},saved=stored.schema===2&&(!root.dataset.layoutVersion||stored.layoutVersion===root.dataset.layoutVersion)?stored:{},valid=id=>defaults.some(c=>c.id===id);
  let order=[...(saved.order||[])].filter(valid);defaults.forEach(c=>{if(!order.includes(c.id))order.push(c.id)});
  if(key==='fba-replenishment'&&stored.fbaInventoryColumnVersion!==1&&order.includes('fba-stock')&&order.includes('recommended')){order=order.filter(id=>id!=='fba-stock');order.splice(order.indexOf('recommended')+1,0,'fba-stock');}
  if(key==='orders'&&order.includes('profit')&&order.includes('sales')){order=order.filter(id=>id!=='profit');order.splice(order.indexOf('sales')+1,0,'profit');}
  if(key==='orders'&&order.includes('fees')){order=order.filter(id=>id!=='fees');order.splice(order.indexOf('profit')+1,0,'fees');}
  if(root.matches('.fba-shipment-table')&&order.includes('received')&&order.includes('shipped')){order=order.filter(id=>id!=='received');order.splice(order.indexOf('shipped')+1,0,'received');}
  const pinned=id=>id==='record-context'||(root.dataset.priorityAfterRecord==='true'&&id==='priority')||(key==='orders'&&id==='picture');
  if(key==='marketplace-skus'){const financial=['profit','est-fees','available','warehouse-available','4w-sales'];order=order.filter(id=>!financial.includes(id)).concat(financial.filter(valid));}
  order=[...order.filter(pinned),...order.filter(id=>!pinned(id))];
  if(root.dataset.priorityAfterRecord==='true'&&valid('priority')){
    order=order.filter(id=>id!=='priority');order.splice(order.indexOf('record-context')+1,0,'priority');
  }
  const visibility=Object.fromEntries(defaults.map(c=>[c.id,c.required?true:(saved.visibility?.[c.id]??c.defaultVisible)]));
  const cardScope=root.closest('.table-widget-surface,.data-card,.receive-lines,.desk-card');
  const sameKey=[...document.querySelectorAll('[data-table-widget]')].filter(n=>n.dataset.tableWidget===key);
  let host=cardScope?[...cardScope.querySelectorAll('[data-column-control]')].find(n=>n.dataset.columnControl===key&&n.closest('.table-widget-surface,.data-card,.receive-lines,.desk-card')===cardScope):null;
  if(!host&&sameKey.length===1)host=document.querySelector('[data-column-control="'+key+'"]');
  if(!host){host=document.createElement('div');host.dataset.columnControl=key;(root.closest('.table-wrap')||root).before(host)}
  const column=id=>defaults.find(c=>c.id===id);
  if(root.dataset.tableMinWidth)root.style.setProperty('--table-min-width',Number(root.dataset.tableMinWidth)+'px');
  function apply(){
    const last=root.dataset.lastColumn;if(last&&order.includes(last))order=order.filter(id=>id!==last).concat(last);
    defaults.filter(c=>c.required).forEach(c=>visibility[c.id]=true);
    if(isTable){
      [...root.rows].forEach(row=>{const cells=[...row.cells],byId=new Map(cells.map((cell,index)=>[cell.dataset.column||defaults[index]?.id,cell]));let position=0;order.forEach(id=>{const cell=byId.get(id);if(cell){const hidden=!visibility[id];if(cell.hidden!==hidden)cell.hidden=hidden;if(row.cells[position]!==cell)row.insertBefore(cell,row.cells[position]||null);position++;}})});
      // Let content and the standard compact-column styles determine widths.
      root.querySelectorAll('thead th').forEach(th=>th.style.removeProperty('width'));
    }else{
      root.querySelectorAll('[data-column]').forEach(el=>{el.hidden=!visibility[el.dataset.column];el.style.order=String(order.indexOf(el.dataset.column))});
      root.style.setProperty('--visible-columns',order.filter(id=>visibility[id]).length);
    }
    write(key,{schema:2,order,visibility,...(key==='fba-replenishment'?{fbaInventoryColumnVersion:1}:{}),...(root.dataset.layoutVersion?{layoutVersion:root.dataset.layoutVersion}:{})});
  }
  root.addEventListener('table:rows-replaced',()=>{prepareSalesBars(root);root.querySelectorAll('.table-overview-rail [data-context-action]').forEach(action=>actionTrigger(action,action.closest('tr')?.querySelector('.shelf-status:not(.healthy):not(.undated)')));apply();});
  const eye=open=>open?'<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M2.5 12s3.4-6 9.5-6 9.5 6 9.5 6-3.4 6-9.5 6-9.5-6-9.5-6Z"/><circle cx="12" cy="12" r="2.6"/></svg>':'<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m3 3 18 18M10.6 6.2A10.8 10.8 0 0 1 12 6c6.1 0 9.5 6 9.5 6a16.3 16.3 0 0 1-3 3.8M6.2 6.2C3.9 8.1 2.5 12 2.5 12s3.4 6 9.5 6c1.4 0 2.7-.3 3.8-.8"/><path d="M9.8 9.8a3.1 3.1 0 0 0 4.4 4.4"/></svg>';
  function panelOrder(){return order}
  let draggedColumn;
  function render(filter=''){
    if(!host)return;const list=host.querySelector('.table-column-list'),query=filter.toLowerCase();list.innerHTML='';
    panelOrder().map(column).filter(Boolean).filter(c=>c.title.toLowerCase().includes(query)).forEach(c=>{
      const row=document.createElement('div');row.className='table-column-option'+(c.required?' required':'');
      row.innerHTML='<button type="button" class="column-eye" aria-pressed="'+visibility[c.id]+'">'+eye(visibility[c.id])+'</button><span></span><em></em><button type="button" class="column-drag-handle">⠿</button>';
      row.querySelector('span').textContent=c.title;row.querySelector('em').textContent=c.required?'Required':'';
      const buttons=row.querySelectorAll('button');buttons[0].disabled=c.required;
      buttons[0].setAttribute('aria-label','Toggle '+c.title);buttons[1].setAttribute('aria-label','Drag to reorder '+c.title);buttons[1].title='Drag to reorder; use arrow keys when focused';
      buttons[0].onclick=()=>{if(c.required)return;visibility[c.id]=!visibility[c.id];apply();render(filter);if(visibility[c.id])reveal(c.id)};
      row.draggable=!pinned(c.id);buttons[1].disabled=!row.draggable;
      row.ondragstart=event=>{draggedColumn=c.id;event.dataTransfer.effectAllowed='move';event.dataTransfer.setData('text/plain',c.id);row.style.opacity='.5'};
      row.ondragend=()=>{draggedColumn=null;row.style.opacity='';list.querySelectorAll('.column-drop-target').forEach(el=>el.classList.remove('column-drop-target'))};
      row.ondragover=event=>{if(draggedColumn&&draggedColumn!==c.id&&!pinned(c.id)){event.preventDefault();event.dataTransfer.dropEffect='move';list.querySelectorAll('.column-drop-target').forEach(el=>el.classList.remove('column-drop-target'));row.classList.add('column-drop-target');row.dataset.dropPosition=event.clientY>row.getBoundingClientRect().top+row.getBoundingClientRect().height/2?'after':'before'}};
      row.ondragleave=()=>row.classList.remove('column-drop-target');
      row.ondrop=event=>{event.preventDefault();const id=draggedColumn;if(!id||id===c.id||pinned(c.id))return;const after=event.clientY>row.getBoundingClientRect().top+row.getBoundingClientRect().height/2;order=order.filter(value=>value!==id);order.splice(order.indexOf(c.id)+(after?1:0),0,id);draggedColumn=null;apply();render(filter)};
      buttons[1].onkeydown=event=>{if(['ArrowUp','ArrowLeft','ArrowDown','ArrowRight'].includes(event.key)){event.preventDefault();move(c.id,['ArrowUp','ArrowLeft'].includes(event.key)?-1:1,filter);[...list.querySelectorAll('.column-drag-handle')].find(b=>b.getAttribute('aria-label')==='Drag to reorder '+c.title)?.focus()}};list.appendChild(row);
    });
  }
  function move(id,amount,filter){const index=order.indexOf(id),next=index+amount;if(pinned(id)||pinned(order[next])||next<0||next>=order.length)return;[order[index],order[next]]=[order[next],order[index]];apply();render(filter)}
  function reveal(id){const target=root.querySelector('thead [data-column="'+id+'"],.table-grid-header [data-column="'+id+'"]');if(target)target.scrollIntoView({block:'nearest',inline:'nearest',behavior:'smooth'})}
  function placePanel(details){
    const panel=details.querySelector('.table-column-panel'),viewport=window.visualViewport;
    const margin=12,left=viewport?.offsetLeft||0,top=viewport?.offsetTop||0;
    const width=viewport?.width||innerWidth,height=viewport?.height||innerHeight;
    const trigger=details.querySelector('summary').getBoundingClientRect();
    const panelWidth=Math.min(330,Math.max(0,width-margin*2));
    const below=Math.max(0,top+height-trigger.bottom-margin-8),above=Math.max(0,trigger.top-top-margin-8);
    // Enlarged targets and wrapped headers need one usable row, not a clipped sliver.
    panel.style.width=panelWidth+'px';
    const list=panel.querySelector('.table-column-list'),firstRow=list?.firstElementChild;
    const minimumHeight=list?panel.scrollHeight-list.getBoundingClientRect().height+(firstRow?.getBoundingClientRect().height||44):0;
    const boundedSheet=width<=420||Math.max(above,below)<minimumHeight;
    const opensUp=!boundedSheet&&below<360&&above>below;
    const available=boundedSheet?height-margin*2:Math.min(height-margin*2,Math.max(above,below));
    panel.classList.toggle('opens-up',opensUp);
    Object.assign(panel.style,{position:'fixed',width:panelWidth+'px',right:'auto',bottom:'auto',
      left:Math.max(left+margin,Math.min(trigger.right-panelWidth,left+width-panelWidth-margin))+'px'});
    panel.style.setProperty('--panel-max-height',Math.max(0,Math.min(590,available))+'px');
    const panelHeight=panel.getBoundingClientRect().height;
    panel.style.top=Math.max(top+margin,Math.min(boundedSheet?top+height-margin-panelHeight:opensUp?trigger.top-panelHeight-8:trigger.bottom+8,top+height-panelHeight-margin))+'px';
  }
  if(host){
    host.querySelectorAll(':scope > .table-column-control').forEach(control=>control.remove());
    const template=document.createElement('template');template.innerHTML='<details class="table-column-control"><summary class="secondary-button compact-button" title="Columns" aria-label="Columns"><svg class="table-columns-art" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="4" width="18" height="16" rx="2"></rect><path d="M9 4v16M15 4v16"></path></svg></summary><div class="table-column-panel"><header><div><strong>Table columns</strong><small>Show, hide, or arrange columns.</small></div><button type="button">Reset default</button></header><label class="table-column-search"><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="10.5" cy="10.5" r="5.5"></circle><path d="m15 15 5 5"></path></svg><input type="search" placeholder="Find a column"></label><div class="table-column-list"></div><small class="table-column-footnote">Required columns always stay visible. Saved in this browser.</small></div></details>';
    const details=template.content.firstElementChild;host.append(details);
    details.addEventListener('toggle',()=>{if(details.open){document.querySelectorAll('.table-column-control[open]').forEach(other=>{if(other!==details)other.open=false});render();requestAnimationFrame(()=>placePanel(details))}});
    document.addEventListener('pointerdown',event=>{if(details.open&&!details.contains(event.target))details.open=false});
    document.addEventListener('keydown',event=>{if(event.key==='Escape'&&details.open){details.open=false;details.querySelector('summary').focus()}});
    const reposition=()=>{if(details.open)placePanel(details)};
    details.addEventListener('columnsactivitychange',reposition);
    addEventListener('resize',reposition,{passive:true});
    document.addEventListener('scroll',event=>{if(!details.contains(event.target))reposition()},{passive:true,capture:true});
    window.visualViewport?.addEventListener('resize',reposition,{passive:true});
    window.visualViewport?.addEventListener('scroll',reposition,{passive:true});
    details.querySelector('header button').onclick=()=>{order=defaults.map(c=>c.id);defaults.forEach(c=>visibility[c.id]=c.required||c.defaultVisible);apply();render();details.querySelector('input').value=''};
    details.querySelector('input').oninput=e=>render(e.target.value);render();
  }
  apply();
  requestAnimationFrame(()=>{const scroller=root.closest('.table-wrap');if(scroller)scroller.scrollLeft=0});
}
function initPageJump(form){if(form.dataset.pageJumpReady)return;form.dataset.pageJumpReady='true';const input=form.querySelector('[name="goToPage"]');if(!input)return;let starting=input.value;const clean=()=>{input.value=input.value.replace(/\D/g,'')};input.addEventListener('input',clean);form.addEventListener('submit',event=>{clean();const max=Math.max(1,Number(input.dataset.pageMax)||1),value=Number(input.value);if(!Number.isFinite(value)||value<1){event.preventDefault();input.value='1';input.focus();return}input.value=String(Math.min(max,Math.floor(value)))});input.addEventListener('blur',()=>{clean();if(input.value&&input.value!==starting)form.requestSubmit()});input.addEventListener('focus',()=>input.select())}
// Shared overflow affordance; tab links and domain handlers remain authoritative.
function prepareTabOverflow(){
 document.querySelectorAll('.sku-filter-bar,.inventory-filter-bar,.order-filters,[data-table-tabs]').forEach(tabs=>{
  if(tabs.dataset.tabOverflowReady)return;tabs.dataset.tabOverflowReady='true';
  const frame=document.createElement('div');frame.className='table-tab-overflow';tabs.before(frame);
  const previous=document.createElement('button'),next=document.createElement('button');
  for(const [button,label,glyph]of [[previous,'Show previous table tabs','‹'],[next,'Show next table tabs','›']]){
   button.type='button';button.className='table-tab-arrow';button.setAttribute('aria-label',label);button.textContent=glyph;button.hidden=true;
  }
  frame.append(previous,tabs,next);tabs.classList.add('table-tab-viewport');
  let selected,lastSelected,scheduled=false,pendingReveal=false;
  const active=()=>tabs.querySelector('[aria-current="page"]')||tabs.querySelector('.active,[aria-selected="true"]');
  function update(reveal=false){
   scheduled=false;if(!tabs.isConnected)return;
   selected=active();
   // Arrow visibility changes the inner viewport. Settle containment after each layout.
   for(let pass=0;pass<3;pass++){
    if(reveal&&selected){const a=selected.getBoundingClientRect(),b=tabs.getBoundingClientRect();if(a.width>b.width||a.left<b.left)tabs.scrollLeft+=a.left-b.left;else if(a.right>b.right)tabs.scrollLeft+=a.right-b.right;}
    const max=Math.max(0,tabs.scrollWidth-tabs.clientWidth),left=Math.max(0,tabs.scrollLeft);
    previous.hidden=left<=1;next.hidden=left>=max-1;
   }
   const focused=document.activeElement;
   if((focused===previous&&previous.hidden)||(focused===next&&next.hidden)){
    const target=!previous.hidden?previous:!next.hidden?next:selected||tabs.querySelector('a,button');target?.focus({preventScroll:true});
   }
   lastSelected=selected;
  }
  const schedule=(reveal=false)=>{pendingReveal=pendingReveal||reveal;if(scheduled)return;scheduled=true;requestAnimationFrame(()=>{const requested=pendingReveal;pendingReveal=false;update(requested);});};
  previous.onclick=()=>{tabs.scrollBy({left:-tabs.clientWidth,behavior:'auto'});update();};
  next.onclick=()=>{tabs.scrollBy({left:tabs.clientWidth,behavior:'auto'});update();};
  tabs.addEventListener('scroll',()=>schedule(),{passive:true});
  tabs.addEventListener('focusin',event=>{const a=event.target.getBoundingClientRect(),b=tabs.getBoundingClientRect();if(a.left<b.left)tabs.scrollLeft-=b.left-a.left;else if(a.right>b.right)tabs.scrollLeft+=a.right-b.right;schedule();});
  new ResizeObserver(()=>schedule(true)).observe(frame);
  new MutationObserver(()=>schedule(active()!==lastSelected)).observe(tabs,{childList:true,subtree:true,attributes:true,attributeFilter:['class','aria-current','aria-selected','hidden']});
  requestAnimationFrame(()=>update(true));
 });
}
// Keep the existing widget chrome in place while only its records scroll.
// No cloned controls, requests, or page-level scroll interception.
const recordScrollFrames=new Map();
let recordScrollScheduled=false;
function sizeRecordScrollFrames(){
 recordScrollScheduled=false;
 const viewport=window.visualViewport?.height||innerHeight;
 const measurements=[];
 recordScrollFrames.forEach((card,scroller)=>{
  if(!scroller.isConnected){recordScrollObserver?.unobserve(card);recordScrollFrames.delete(scroller);return;}
  const chrome=Math.max(0,card.getBoundingClientRect().height-scroller.getBoundingClientRect().height);
  const available=Math.floor(viewport-chrome-48);
  measurements.push([scroller,innerWidth>760&&available>=240?available:null]);
 });
 measurements.forEach(([scroller,height])=>{
  if(height===null)scroller.style.removeProperty('--table-records-height');
  else scroller.style.setProperty('--table-records-height',height+'px');
 });
}
function scheduleRecordScrollFrames(){if(!recordScrollScheduled){recordScrollScheduled=true;requestAnimationFrame(sizeRecordScrollFrames);}}
const recordScrollObserver=typeof ResizeObserver==='function'?new ResizeObserver(scheduleRecordScrollFrames):null;
addEventListener('resize',scheduleRecordScrollFrames,{passive:true});
window.visualViewport?.addEventListener('resize',scheduleRecordScrollFrames,{passive:true});
function prepareRecordScrollFrames(){
 document.querySelectorAll('[data-table-widget]').forEach(root=>{
  if(root.closest('dialog')||root.parentElement?.closest('[data-table-widget]'))return;
  const card=root.closest('.data-card');
  const scroller=root.matches('table')?root.parentElement:root.matches('.order-list')?root:null;
  if(!card||!scroller||(!scroller.classList.contains('table-wrap')&&scroller!==root))return;
  // A composite/embedded table needs its own explicit layout contract.
  if([...card.querySelectorAll('[data-table-widget]')].filter(t=>!t.closest('dialog')&&!t.parentElement?.closest('[data-table-widget]')).length!==1)return;
  if(!recordScrollFrames.has(scroller)){
   scroller.classList.add('table-data-scroll');recordScrollFrames.set(scroller,card);
   recordScrollObserver?.observe(card);
   scroller.addEventListener('scroll',()=>scroller.querySelectorAll('.order-stage-actions[open]').forEach(menu=>{menu.open=false;}),{passive:true});
  }
 });
 scheduleRecordScrollFrames();
}
function boot(){prepareTabOverflow();document.querySelectorAll('.desk-table:not([data-table-widget])').forEach(root=>{root.dataset.tableWidget='shipping-ready';root.dataset.gridRow='.candidate-row';const header=root.querySelector('.desk-table-head');header?.classList.add('table-grid-header');[...header.children].forEach((cell,index)=>{cell.dataset.column=['record-context','select','product','order','package','shipping','action'][index];cell.dataset.columnRequired=String(index===0||index===1||index===2||index===6);if(index===1)cell.dataset.title='Select'})});document.querySelectorAll('.data-card table:not([data-table-widget])').forEach((root,index)=>{if(root.tHead&&!root.closest('dialog'))root.dataset.tableWidget=location.pathname.replace(/\W+/g,'-')+'-'+index});document.querySelectorAll('[data-table-widget]:not([data-table-widget-ready])').forEach(root=>{root.dataset.tableWidgetReady='true';init(root)});document.querySelectorAll('[data-page-jump]').forEach(initPageJump);window.NextAiTableDataTools?.refresh();window.NextAiStandardTables?.enhance();prepareRecordScrollFrames()}
function prepareMetricTables(){document.querySelectorAll('[data-rp-sales]').forEach(prepareSalesBars);}
document.readyState==='loading'?document.addEventListener('DOMContentLoaded',()=>{boot();prepareMetricTables();}):(boot(),prepareMetricTables());window.NextAiTableWidget={refresh:boot,prepareMetrics:prepareSalesBars,updateWeeklyScale:root=>root.querySelectorAll('.rp-weekly-chart').forEach(weeklyScale),settleRecordViewport:sizeRecordScrollFrames,prepareIncomingRows(source,target){if(!source?.matches('table')||target?.dataset.tableWidget!=='replenishment-draft')throw Error('Unsupported page table');prepareContextColumn(source,target.closest('.table-wrap')||target);prepareOverview(source);tableColumns(source);prepareSalesBars(source);source.querySelectorAll('tr[data-replenishment-row] .table-overview-picture').forEach(picture=>picture.classList.add('product-thumbnail-slot','platform-product-photo'));},presentControlRow(toolbar){
 // Domain-owned search/filter/export retain their handlers; shared widget owns control artwork.
 for(const [selector,name,label] of [['.table-filter-control>summary','filter','Filters'],['#personal-download','download','Download CSV']]){
  const control=toolbar.querySelector(selector);if(!control||control.dataset.widgetControlArt===name)continue;
  const art=window.NextAiIcons?.create('action:'+name);if(!art)continue;
  art.setAttribute('width','20');art.setAttribute('height','20');const count=control.querySelector('.table-filter-count');control.replaceChildren(art,...(count?[count]:[]));control.dataset.widgetControlArt=name;control.classList.add('secondary-button','compact-button');control.setAttribute('aria-label',label);control.setAttribute('data-tooltip',label);
 }
 const details=toolbar.querySelector('.table-filter-control'),panel=details?.querySelector('.table-filter-panel');
 if(details&&panel&&!details.dataset.widgetControlPosition){
  details.dataset.widgetControlPosition='true';
  const position=()=>{
   if(!details.open)return;
   // Same viewport-bounded geometry as the widget's Columns panel, retaining domain filter contents.
   const viewport=window.visualViewport,margin=12,left=viewport?.offsetLeft||0,top=viewport?.offsetTop||0,width=viewport?.width||innerWidth,height=viewport?.height||innerHeight;
   const trigger=details.querySelector('summary').getBoundingClientRect();
   Object.assign(panel.style,{position:'fixed',right:'auto',bottom:'auto',margin:'0',boxSizing:'border-box',maxWidth:Math.max(0,width-margin*2)+'px',maxHeight:Math.max(0,Math.min(420,height-margin*2))+'px'});
   const box=panel.getBoundingClientRect(),below=top+height-trigger.bottom-margin,above=trigger.top-top-margin;
   panel.style.left=Math.max(left+margin,Math.min(trigger.right-box.width,left+width-box.width-margin))+'px';
   const desired=below<box.height&&above>below?trigger.top-box.height-8:trigger.bottom+8;
   panel.style.top=Math.max(top+margin,Math.min(desired,top+height-box.height-margin))+'px';
  };
  details.addEventListener('toggle',()=>requestAnimationFrame(position));window.addEventListener('resize',position);window.addEventListener('scroll',position,true);window.visualViewport?.addEventListener('resize',position);
 }
}};
})();

/* Shared decorative zebra only; domain state, selected rows and handlers stay intact. */
(()=>{
 if(window.NextAiTableStripeReady)return;window.NextAiTableStripeReady=true;
 let queued=false;
 function stripe(){queued=false;
  document.querySelectorAll('table[data-table-widget],table.table-widget,.order-list.table-widget,.desk-table.table-widget').forEach(widget=>{
   const rows=widget.matches('table')?[...widget.tBodies].flatMap(body=>[...body.rows]):[...widget.querySelectorAll(widget.matches('.order-list')?'.order-row':'.candidate-row')];
   let index=0;rows.forEach(row=>{const visible=!row.hidden&&getComputedStyle(row).display!=='none'&&!(row.matches('tr')&&row.querySelector('[colspan]'));const value=visible?(index++%2?'even':'odd'):'';if(row.dataset.tableStripe!==value)row.dataset.tableStripe=value;});
  });
 }
 function schedule(){if(!queued){queued=true;requestAnimationFrame(stripe);}}
 new MutationObserver(schedule).observe(document.documentElement,{childList:true,subtree:true,attributes:true,attributeFilter:['hidden','class','style']});
 schedule();
})();
