(()=>{
 'use strict';
 const panel=document.getElementById('collaboration-assignment-choices');if(!panel)return;
 const form=panel.querySelector('form'),search=panel.querySelector('input[type=search]'),error=panel.querySelector('[data-assignment-error]'),list=panel.querySelector('.assignment-people');
 let trigger,busy=false,sequence=0,mode='assignment',state=null,registered=false;
 panel.setAttribute('popover','manual');
 const isOpen=()=>panel.matches(':popover-open');
 const close=()=>{if(busy)return;panel.hidePopover();trigger?.setAttribute('aria-expanded','false');};
 function register(force=false){if((registered&&!force)||!window.NextAiDialogs?.registerDismissal)return;registered=true;window.NextAiDialogs.registerDismissal(panel,{canDismiss:()=>!busy,close,isOpen,opener:()=>trigger});}
 register();window.addEventListener('nextai-dialogs-ready',register);
 const endpoint=()=>'/app/collaboration/personal/reviews/'+encodeURIComponent(trigger.dataset.reviewId)+(mode==='watchers'?'/watchers':'/assignees');
 async function read(){const response=await fetch(endpoint(),{headers:{Accept:'application/json'}});const body=await response.json().catch(()=>({}));if(!response.ok)throw Error(body.error||'Teammates could not be loaded.');if(!Array.isArray(body.choices)||!Array.isArray(body.selected))throw Error('Invalid teammate response.');return body;}
 function option(person){
  const label=document.createElement('label'),input=document.createElement('input'),avatar=document.createElement('span'),name=document.createElement('span');
  label.className='assignment-person-option';label.title=person.name;input.type='checkbox';input.name='people';input.value=person.id;input.dataset.email=person.email;input.checked=state.selected.includes(person.id);input.disabled=busy;label.dataset.selected=String(input.checked);
  avatar.className='assignment-person-avatar';avatar.setAttribute('aria-hidden','true');avatar.textContent=String(person.name||'?').split(/\s+/).map(p=>p[0]).slice(0,2).join('').toUpperCase();
  if(person.photoUrl){const image=document.createElement('img');image.src=person.photoUrl;image.alt='';image.onload=()=>avatar.replaceChildren(image);image.onerror=()=>image.remove();}
  name.className='assignment-person-name';name.textContent=person.name;label.append(input,avatar,name);input.onchange=()=>{const selected=new Set(state.selected);if(input.checked)selected.add(person.id);else selected.delete(person.id);save([...selected]);};return label;
 }
 function render(){list.replaceChildren(...state.choices.map(option));filter();panel.querySelector('[data-unassign-all]').disabled=busy;panel.querySelector('[data-close-assignment]').disabled=busy;}
 function filter(){for(const label of list.querySelectorAll('label'))label.hidden=!label.textContent.toLowerCase().includes(search.value.toLowerCase());}
 function notify(review){
  const selected=state.choices.filter(p=>state.selected.includes(p.id));
  if(mode==='watchers')window.dispatchEvent(new CustomEvent('collaboration-loop-updated',{detail:{reviewId:trigger.dataset.reviewId,people:selected.map(p=>({id:p.id,displayName:p.name,photoUrl:p.photoUrl})),revision:state.revision,managed:state.managed}}));
  else{
   trigger.dataset.assignedEmails=review.assigneeEmail||'';
   window.dispatchEvent(new CustomEvent('collaboration-assignment-updated',{detail:{reviewId:trigger.dataset.reviewId,review,selectedPeople:selected.map(p=>({id:p.id,displayName:p.name,photoUrl:p.photoUrl}))}}));
   if(!trigger.dataset.assignmentUrl){
    const row=trigger.closest('tr');trigger.querySelector('span')?.replaceChildren(document.createTextNode(review.assigneeName||'Unassigned'));
    const icon=row?.querySelector('[data-conversation-count]');if(icon){icon.dataset.conversationCount=String(review.messageCount);icon.dataset.assignedToMe=String((review.assigneeEmail||'').toLowerCase().split(',').map(x=>x.trim()).includes(panel.dataset.currentEmail.toLowerCase())&&review.status==='ACTIVE');window.prepareRecordCollaboration?.(icon);}
    row?.querySelector('[data-message-total]')?.replaceChildren(document.createTextNode(review.messageCount+' messages'));
   }
  }
 }
 async function save(selected){
  if(busy||!state)return;const focused=document.activeElement,focusId=focused?.name==='people'?focused.value:null,focusClear=focused?.hasAttribute('data-unassign-all');busy=true;error.hidden=true;render();
  const before=state,body=new FormData(form);body.delete('people');selected.forEach(id=>body.append('people',id));
  if(mode==='watchers')body.set('revision',String(state.revision));else if(state.updatedAt)body.set('expectedUpdatedAt',state.updatedAt);
  let review;
  try{
   const response=await fetch(form.action,{method:'POST',body,headers:{Accept:'application/json'}}),result=await response.json().catch(()=>({}));
   if(!response.ok)throw Error(result.error||result.message||'Selection could not be saved.');
   if(mode==='watchers'){if(!Array.isArray(result.selected)||!Array.isArray(result.choices))throw Error('Saved selection could not be confirmed.');state=result;}
   else{if(typeof result.id!=='string')throw Error('Saved assignment could not be confirmed.');review=result;state={...state,selected,updatedAt:review.updatedAt,review};}
   notify(review);
  }catch(ex){
   state=before;error.textContent=ex.message;error.hidden=false;
   // A lost response may follow a committed save. Re-read only; never repeat the POST.
   try{state=await read();if(mode==='watchers')notify();else if(state.review)notify(state.review);}
   catch{state=null;list.querySelectorAll('input').forEach(i=>i.disabled=true);const retry=document.createElement('button');retry.type='button';retry.textContent='Reload selection';retry.className='secondary-button compact-button';retry.onclick=async()=>{if(busy)return;busy=true;retry.disabled=true;try{state=await read();if(mode==='watchers')notify();else if(state.review)notify(state.review);error.hidden=true;render();}catch{retry.disabled=false;}finally{busy=false;if(state)render();}};error.append(' Current state could not be checked. ',retry);}
  }finally{busy=false;if(state){render();if(focusId)list.querySelectorAll('input').forEach(i=>{if(i.value===focusId&&!i.closest('label').hidden)i.focus({preventScroll:true});});else if(focusClear)panel.querySelector('[data-unassign-all]').focus({preventScroll:true});}else{panel.querySelector('[data-close-assignment]').disabled=false;panel.querySelector('[data-unassign-all]').disabled=true;}}
 }
 document.addEventListener('click',async event=>{
  const target=event.target.closest('[data-assign-review],[data-watch-review]');if(!target)return;event.stopPropagation();
  if(busy)return;if(trigger===target&&isOpen()){close();return;}trigger?.setAttribute('aria-expanded','false');trigger=target;target.setAttribute('aria-controls',panel.id);mode=target.hasAttribute('data-watch-review')?'watchers':'assignment';
  form.action=mode==='watchers'?endpoint():target.dataset.assignmentUrl||'/app/collaboration/reviews/'+encodeURIComponent(target.dataset.reviewId)+'/assignees';
  panel.querySelector('[data-assignment-title]').textContent=mode==='watchers'?'People in the loop':'Assigned to';panel.setAttribute('aria-label',mode==='watchers'?'People in the loop':'Assigned to');
  search.value='';search.setAttribute('aria-label',mode==='watchers'?'Find teammate to keep in the loop':'Find teammate to assign');error.hidden=true;state=null;busy=true;const ticket=++sequence;
  try{const loaded=await read();if(ticket!==sequence)return;state=loaded;busy=false;render();register(true);panel.showPopover();target.setAttribute('aria-expanded','true');const box=target.getBoundingClientRect();panel.style.left=Math.max(12,Math.min(box.left,innerWidth-panel.offsetWidth-12))+'px';panel.style.top=Math.max(12,Math.min(box.bottom+5,innerHeight-panel.offsetHeight-12))+'px';search.focus();}
  catch(ex){error.textContent=ex.message;error.hidden=false;list.replaceChildren();register(true);panel.showPopover();target.setAttribute('aria-expanded','true');}
  finally{busy=false;}
 });
 panel.addEventListener('toggle',()=>{if(!isOpen()){trigger?.setAttribute('aria-expanded','false');window.dispatchEvent(new Event('collaboration-people-closed'));}});
 panel.querySelector('[data-close-assignment]').onclick=()=>{close();trigger?.focus({preventScroll:true});};
 panel.querySelector('[data-unassign-all]').onclick=()=>save([]);search.oninput=filter;form.onsubmit=event=>event.preventDefault();
})();
