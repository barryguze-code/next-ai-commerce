(()=>{
 'use strict';
 if(window.NextAiPeopleChoices)return;
 const panel=document.getElementById('collaboration-assignment-choices');if(!panel)return;
 const form=panel.querySelector('form'),search=panel.querySelector('input[type=search]'),error=panel.querySelector('[data-assignment-error]'),list=panel.querySelector('.assignment-people');
 let trigger,busy=false,sequence=0,mode='assignment',state=null,registered=false,custom=null,loading=false;
 panel.setAttribute('popover','manual');
 const isOpen=()=>panel.matches(':popover-open');
 const close=()=>{if(busy)return;sequence++;loading=false;if(isOpen())panel.hidePopover();trigger?.setAttribute('aria-expanded','false');custom?.onClose?.();};
 function register(force=false){if((registered&&!force)||!window.NextAiDialogs?.registerDismissal)return;registered=true;window.NextAiDialogs.registerDismissal(panel,{canDismiss:()=>!busy,close,isOpen,opener:()=>trigger});}
 register();window.addEventListener('nextai-dialogs-ready',register);
 const endpoint=()=>'/app/collaboration/personal/reviews/'+encodeURIComponent(trigger.dataset.reviewId)+(mode==='watchers'?'/watchers':'/assignees');
 async function read(){const response=await fetch(endpoint(),{headers:{Accept:'application/json'}});const body=await response.json().catch(()=>({}));if(!response.ok)throw Error(body.error||'Teammates could not be loaded.');if(!Array.isArray(body.choices)||!Array.isArray(body.selected))throw Error('Invalid teammate response.');return body;}
 function position(){
  if(!isOpen())return;if(!trigger?.isConnected){close();return;}
  const box=trigger.getBoundingClientRect(),margin=12,width=Math.min(270,innerWidth-2*margin);
  panel.style.width=width+'px';panel.style.maxHeight=(innerHeight-2*margin)+'px';form.style.maxHeight=Math.max(0,innerHeight-2*margin-26)+'px';list.style.maxHeight=Math.max(0,innerHeight-2*margin)+'px';
  const height=panel.getBoundingClientRect().height||panel.offsetHeight,below=innerHeight-box.bottom-margin-5,above=box.top-margin-5,down=below>=height||below>=above,space=Math.max(0,down?below:above);
  const chrome=height-list.getBoundingClientRect().height;list.style.maxHeight=Math.max(0,space-chrome)+'px';panel.style.maxHeight=space+'px';form.style.maxHeight=Math.max(0,space-26)+'px';
  panel.style.left=Math.max(margin,Math.min(box.left,innerWidth-width-margin))+'px';panel.style.top=Math.max(margin,down?box.bottom+5:box.top-5-Math.min(height,space))+'px';
 }
 function showShell(target,title){
  trigger?.setAttribute('aria-expanded','false');trigger=target;target.setAttribute('aria-controls',panel.id);target.setAttribute('aria-expanded','true');
  const owner=target.closest('dialog')||document.body;if(panel.parentElement!==owner)owner.append(panel);
  panel.querySelector('[data-assignment-title]').textContent=title;panel.setAttribute('aria-label',title);
  search.value='';search.setAttribute('aria-label','Find teammate — '+title);error.hidden=true;panel.querySelector('[data-unassign-all]').textContent=custom?.clearLabel||'Clear all';
  register(true);if(!isOpen())panel.showPopover();position();
 }
 function option(person){
  const label=document.createElement('label'),input=document.createElement('input'),avatar=document.createElement('span'),name=document.createElement('span');
  label.className='assignment-person-option';label.title=person.name;input.type='checkbox';input.name='people';input.value=person.id;input.dataset.email=person.email;input.checked=state.selected.includes(person.id);input.disabled=busy;label.dataset.selected=String(input.checked);
  avatar.className='assignment-person-avatar';avatar.setAttribute('aria-hidden','true');avatar.textContent=String(person.name||'?').split(/\s+/).map(p=>p[0]).slice(0,2).join('').toUpperCase();
  if(person.photoUrl){const image=document.createElement('img');image.src=person.photoUrl;image.alt='';image.onload=()=>avatar.replaceChildren(image);image.onerror=()=>image.remove();}
  name.className='assignment-person-name';name.textContent=person.name;label.append(input,avatar,name);input.onchange=()=>{const selected=new Set(state.selected);if(input.checked)selected.add(person.id);else selected.delete(person.id);save([...selected]);};return label;
 }
 function render(){list.replaceChildren(...state.choices.map(option));filter();panel.querySelector('[data-unassign-all]').disabled=busy;panel.querySelector('[data-close-assignment]').disabled=busy;position();}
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
  const before=state;
  if(custom){try{const result=await custom.onChange([...selected],{reset:focusClear});state={...before,...result,selected:result?.selected||selected};}catch(ex){state=before;error.textContent=ex.message;error.hidden=false;}finally{busy=false;render();if(focusId)list.querySelectorAll('input').forEach(i=>{if(i.value===focusId)i.focus({preventScroll:true});});}return;}
  const body=new FormData(form);body.delete('people');selected.forEach(id=>body.append('people',id));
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
 function paintTrigger(button,people,label='Assigned to'){
  button.dataset.peopleSignature=JSON.stringify(people.map(p=>[p.id,p.name||p.displayName,p.photoUrl]));button.replaceChildren();const chips=document.createElement('span');chips.className='people-choice-chips';button.append(chips);
  for(const person of people.slice(0,3)){const name=person.name||person.displayName||'Teammate',avatar=document.createElement('span');avatar.className='assignment-person-avatar';avatar.title=name;avatar.setAttribute('role','img');avatar.setAttribute('aria-label',name);avatar.textContent=name.split(/\s+/).map(p=>p[0]).slice(0,2).join('').toUpperCase();if(person.photoUrl){const image=document.createElement('img');image.alt='';image.onload=()=>avatar.replaceChildren(image);image.src=person.photoUrl;}chips.append(avatar);}
  if(people.length>3){const more=document.createElement('span');more.textContent='+'+(people.length-3);more.title=people.slice(3).map(p=>p.name||p.displayName).join(', ');chips.append(more);}
  if(!people.length)chips.textContent='Unassigned';const arrow=document.createElement('span');arrow.textContent='⌄';arrow.setAttribute('aria-hidden','true');button.append(arrow);button.setAttribute('aria-label',label+': '+(people.map(p=>p.name||p.displayName).join(', ')||'None'));
 }
 window.NextAiPeopleChoices={paintTrigger,open(config){
  if(busy)return false;sequence++;loading=false;custom=config;mode='custom';state={choices:config.choices,selected:[...config.selected]};
  showShell(config.trigger,config.title);render();search.focus();return true;
 },close};
 document.addEventListener('click',async event=>{
  const target=event.target.closest('[data-assign-review],[data-watch-review]');if(!target)return;event.stopPropagation();
  if(busy)return;if(trigger===target&&isOpen()){close();return;}custom=null;mode=target.hasAttribute('data-watch-review')?'watchers':'assignment';
  form.action=mode==='watchers'?'/app/collaboration/personal/reviews/'+encodeURIComponent(target.dataset.reviewId)+'/watchers':target.dataset.assignmentUrl||'/app/collaboration/reviews/'+encodeURIComponent(target.dataset.reviewId)+'/assignees';
  state=null;loading=true;const ticket=++sequence;list.textContent='Loading teammates…';panel.querySelector('[data-unassign-all]').disabled=true;panel.querySelector('[data-close-assignment]').disabled=false;
  showShell(target,mode==='watchers'?'People in the loop':'Assigned to');
  try{const loaded=await read();if(ticket!==sequence||!isOpen())return;if(!target.isConnected){close();return;}state=loaded;loading=false;render();search.focus();}
  catch(ex){if(ticket!==sequence)return;error.textContent=ex.message;error.hidden=false;list.replaceChildren();position();}
  finally{if(ticket===sequence)loading=false;}
 });
 window.addEventListener('resize',position);document.addEventListener('scroll',event=>{if(!panel.contains(event.target))position();},true);
 panel.addEventListener('keydown',event=>{if(event.key==='Escape'){event.preventDefault();event.stopPropagation();if(!busy){close();trigger?.focus({preventScroll:true});}}});
 panel.addEventListener('toggle',()=>{if(!isOpen()){trigger?.setAttribute('aria-expanded','false');if(mode!=='custom')window.dispatchEvent(new Event('collaboration-people-closed'));}});
 panel.querySelector('[data-close-assignment]').onclick=async()=>{
  if(busy)return;
  if(custom?.onDone){busy=true;render();try{await custom.onDone([...state.selected]);}catch(ex){error.textContent=ex.message;error.hidden=false;busy=false;render();return;}busy=false;}
  close();trigger?.focus({preventScroll:true});
 };
 panel.querySelector('[data-unassign-all]').onclick=()=>{if(!loading)save(custom?.resetSelection||[]);};search.oninput=filter;form.onsubmit=event=>event.preventDefault();
})();
