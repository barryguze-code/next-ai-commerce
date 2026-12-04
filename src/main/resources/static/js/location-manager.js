async function createManagedLocation(event,form){
  event.preventDefault();
  const submit=form.querySelector('[type="submit"]');
  const feedback=form.querySelector('[data-location-feedback]');
  const originalLabel=submit.textContent,originalDisabled=submit.disabled,codeInput=form.elements.code;
  if(!feedback._locationHome){
    feedback._locationHome=document.createComment('Location form feedback');feedback.before(feedback._locationHome);
    feedback.id||='location-create-feedback-'+Array.from(document.querySelectorAll('[data-location-feedback]')).indexOf(feedback);
    codeInput.addEventListener('input',()=>{
      if(codeInput.getAttribute('aria-invalid')!=='true')return;
      codeInput.removeAttribute('aria-invalid');
      const descriptions=(codeInput.getAttribute('aria-describedby')||'').split(/\s+/).filter(id=>id&&id!==feedback.id);
      if(descriptions.length)codeInput.setAttribute('aria-describedby',descriptions.join(' '));else codeInput.removeAttribute('aria-describedby');
      feedback.hidden=true;feedback.classList.remove('error');feedback.setAttribute('role','status');feedback._locationHome.after(feedback);
    });
  }
  codeInput.removeAttribute('aria-invalid');
  const descriptions=(codeInput.getAttribute('aria-describedby')||'').split(/\s+/).filter(id=>id&&id!==feedback.id);
  if(descriptions.length)codeInput.setAttribute('aria-describedby',descriptions.join(' '));else codeInput.removeAttribute('aria-describedby');
  feedback._locationHome.after(feedback);feedback.setAttribute('role','status');feedback.tabIndex=-1;
  let duplicateCode=false;
  submit.disabled=true;submit.textContent='Adding…';feedback.hidden=true;feedback.classList.remove('error');
  try{
    const response=await fetch(form.action,{method:'POST',body:new FormData(form)});
    const result=await response.json();
    duplicateCode=!response.ok&&result.error==='That location code already exists in this account.';
    if(!response.ok)throw new Error(duplicateCode?'This location code is already used in this account. Choose another location code.':result.error||'The location could not be added.');
    const label=result.code+' · '+result.name;
    document.querySelectorAll('select[name="destinationLocationId"],select[name="locationId"]').forEach(select=>{
      if(!Array.from(select.options).some(option=>option.value===result.id)){const option=new Option(label,result.id);option.dataset.warehouse=result.warehouseId||'';select.add(option);}
    });
    const list=form.querySelector('.location-directory-list');
    list.querySelector('.location-directory-empty')?.remove();
    const article=document.createElement('article');
    const code=document.createElement('span');code.className='location-code';code.textContent=result.code;
    const details=document.createElement('div');
    const name=document.createElement('strong');name.textContent=result.name;
    const help=document.createElement('small');help.textContent=(result.warehouseName?result.warehouseName+' · ':'')+'Available for receipts, physical counts, and product defaults';
    const status=document.createElement('b');status.className='location-status';status.textContent='active';
    article.dataset.locationId=result.id;
    details.append(name,help);article.append(code,details,status);
    document.querySelectorAll('.location-directory-list').forEach(directory=>{
      directory.querySelector('.location-directory-empty')?.remove();
      const row=article.cloneNode(true);addLocationActions(row);directory.append(row);
      const count=directory.closest('.location-directory').querySelector('.location-directory-count');
      if(count)count.textContent=directory.querySelectorAll('article').length+' in this account';
    });
    const destination=document.getElementById('location-destination');
    if(destination&&form.closest('#inventory-location-dialog')){destination.value=result.id;destination.dispatchEvent(new Event('change',{bubbles:true}));const safety=document.getElementById('location-safety');if(safety)safety.textContent=label+' was added to this account and selected for this batch.'}
    form.reset();if(form.elements.warehouseId&&result.warehouseId)form.elements.warehouseId.value=result.warehouseId;feedback.textContent=label+' added. You can add another location or choose Done.';feedback.hidden=false;
    list.scrollTo({top:list.scrollHeight,behavior:'smooth'});form.elements.code.focus();
    form.dispatchEvent(new CustomEvent('location:created',{bubbles:true,detail:result}));
  }catch(problem){
    feedback.textContent=problem.message;feedback.classList.add('error');feedback.setAttribute('role','alert');feedback.hidden=false;
    if(duplicateCode){
      (codeInput.closest('label')||codeInput).after(feedback);codeInput.setAttribute('aria-invalid','true');
      codeInput.setAttribute('aria-describedby',[codeInput.getAttribute('aria-describedby'),feedback.id].filter(Boolean).join(' '));
      codeInput.scrollIntoView({block:'nearest'});feedback.scrollIntoView({block:'nearest'});codeInput.focus({preventScroll:true});
    }else{feedback.scrollIntoView({block:'nearest'});feedback.focus({preventScroll:true});}
  }
  finally{submit.disabled=originalDisabled;submit.textContent=originalLabel}
  return false;
}

function addLocationActions(article){
  const actions=document.createElement('div');actions.className='location-actions';
  for(const [label,remove] of [['Edit',false],['Delete',true]]){
    const button=document.createElement('button');button.type='button';button.textContent=label;
    button.addEventListener('click',()=>editManagedLocation(button,remove));actions.append(button);
  }
  article.append(actions);
}

function editManagedLocation(button,remove){
  const article=button.closest('article'),form=article.closest('form');
  article.querySelector('.location-edit-panel')?.remove();
  const panel=document.createElement('div');panel.className='location-edit-panel';
  const explanation=document.createElement('p');
  explanation.textContent=remove?'Delete this unused location? Locations linked to stock, catalogue assignments or historical records cannot be deleted.':'Edit an unused location. Locations with stock or historical records are protected; any restrictions will be explained when you save.';
  panel.append(explanation);
  const code=document.createElement('input'),name=document.createElement('input');
  code.value=article.querySelector('.location-code').textContent;name.value=article.querySelector('strong').textContent;
  code.maxLength=80;name.maxLength=160;
  if(!remove){for(const [title,input] of [['Location code',code],['Location name',name]]){const label=document.createElement('label');label.textContent=title;label.append(input);panel.append(label);}}
  const feedback=document.createElement('p');feedback.setAttribute('role','status');feedback.hidden=true;
  const save=document.createElement('button');save.type='button';save.textContent=remove?'Delete location':'Save changes';
  const cancel=document.createElement('button');cancel.type='button';cancel.textContent='Cancel';cancel.onclick=()=>panel.remove();
  panel.addEventListener('keydown',event=>{if(event.key==='Enter'&&event.target.tagName==='INPUT'){event.preventDefault();if(!save.disabled)save.click();}});
  save.onclick=async()=>{
    save.disabled=true;cancel.disabled=true;feedback.hidden=true;
    try{
      const data=new FormData(form);data.set('code',code.value);data.set('name',name.value);data.set('delete',String(remove));
      const response=await fetch('/app/catalog/location-options/'+encodeURIComponent(article.dataset.locationId)+'/change',{method:'POST',body:data});
      const result=await response.json();if(!response.ok)throw new Error(result.error||'The location could not be changed.');
      document.querySelectorAll('[data-location-id]').forEach(row=>{
        if(row.dataset.locationId!==result.id)return;
        if(remove)row.remove();else{row.querySelector('.location-code').textContent=result.code;row.querySelector('strong').textContent=result.name;row.querySelector('.location-edit-panel')?.remove();}
      });
      document.querySelectorAll('select[name="destinationLocationId"],select[name="locationId"]').forEach(select=>{
        Array.from(select.options).filter(option=>option.value===result.id).forEach(option=>{if(remove)option.remove();else option.textContent=result.code+' · '+result.name;});
      });
      document.querySelectorAll('.location-directory').forEach(directory=>{directory.querySelector('.location-directory-count').textContent=directory.querySelectorAll('article').length+' in this account';});
      const message=form.querySelector('[data-location-feedback]');if(message){message.textContent=remove?'Location deleted.':'Location updated.';message.hidden=false;message.classList.remove('error');}form.dispatchEvent(new CustomEvent('location:updated',{bubbles:true,detail:result}));
    }catch(error){feedback.textContent=error.message;feedback.hidden=false;}
    finally{save.disabled=false;cancel.disabled=false;}
  };
  panel.append(feedback,save,cancel);article.append(panel);panel.scrollIntoView({block:'nearest'});(remove?cancel:code).focus();
}

// The history context and these directories share the selected account's location list.
function setManagedLocationLoadState(state,retry){
 document.querySelectorAll('.location-directory').forEach(directory=>{
  directory.dataset.locationState=state;
  const count=directory.querySelector('.location-directory-count');
  if(count)count.textContent=state==='loading'?'Loading locations…':state==='error'?'Locations unavailable':count.textContent;
  directory.querySelector('[data-location-load-feedback]')?.remove();
  if(state==='error'){
   const feedback=document.createElement('p');feedback.dataset.locationLoadFeedback='';feedback.className='notice error';feedback.setAttribute('role','status');feedback.append('Locations could not be loaded. ');
   if(retry){const button=document.createElement('button');button.type='button';button.className='secondary-button compact-button';button.textContent='Try again';button.onclick=retry;feedback.append(button);}directory.append(feedback);
  }
 });
}
function hydrateManagedLocations(locations){
 if(!Array.isArray(locations))throw Error('Account locations are unavailable.');
 document.querySelectorAll('.location-directory').forEach(directory=>{
  const list=directory.querySelector('.location-directory-list');if(!list)return;
  const fragment=document.createDocumentFragment();
  for(const location of locations){
   const article=document.createElement('article');article.dataset.locationId=location.id;article.classList.toggle('inactive',location.status!=='ACTIVE');
   const code=document.createElement('span');code.className='location-code';code.textContent=location.code;
   const details=document.createElement('div'),name=document.createElement('strong'),help=document.createElement('small'),status=document.createElement('b');name.textContent=location.name;help.textContent=(location.warehouseName?location.warehouseName+' · ':'')+(location.status==='ACTIVE'?'Available for receipts, physical counts, and product defaults':'Inactive · Existing inventory and history retained');status.className='location-status';status.textContent=String(location.status||'').toLowerCase();details.append(name,help);article.append(code,details,status);addLocationActions(article);fragment.append(article);
  }
  if(!locations.length){const empty=document.createElement('p');empty.className='location-directory-empty';empty.textContent='No storage locations have been created for this account.';fragment.append(empty);}
  list.replaceChildren(fragment);directory.querySelector('.location-directory-count').textContent=locations.length+' in this account';directory.dataset.locationState='ready';directory.querySelector('[data-location-load-feedback]')?.remove();
 });
}

// Offer management only on pages that already provide the authorized account editor.
(()=>{let origin;const manager=()=>document.getElementById('location-dialog');
 function enroll(){if(!manager())return;document.querySelectorAll('select[name="locationId"],select[name="destinationLocationId"],.receipt-location-select').forEach(select=>select.dataset.choiceManager='location');}
 if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',enroll);else enroll();
 document.addEventListener('platform-choice-manage',event=>{if(event.detail.kind!=='location'||!manager())return;origin=event.detail.trigger;const dialog=manager();dialog.showModal();if(event.detail.action==='edit'){const row=[...dialog.querySelectorAll('[data-location-id]')].find(n=>n.dataset.locationId===event.detail.id);const edit=row?.querySelector('.location-actions button');if(edit)edit.click();else{const feedback=dialog.querySelector('[data-location-feedback]');feedback.textContent='Location unavailable. Reopen the choice to refresh.';feedback.hidden=false;}}else dialog.querySelector('[name="code"]')?.focus({preventScroll:true});});
 for(const name of ['location:created','location:updated'])document.addEventListener(name,event=>{if(origin&&manager()?.contains(event.target))manager().close();});
 document.addEventListener('close',event=>{if(event.target===manager()){origin?.focus({preventScroll:true});origin=null;}},true);
})();
