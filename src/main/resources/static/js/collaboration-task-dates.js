(()=>{
  const zone=()=>Intl.DateTimeFormat().resolvedOptions().timeZone||'America/Los_Angeles';
  const label=value=>value?value.slice(5,7)+'/'+value.slice(8,10)+'/'+value.slice(2,4):'No due date';
  let openDraft=()=>false;
  function prepare(review){
    const button=document.querySelector('[data-thread-due]');if(!button)return;
    Object.assign(button.dataset,{reviewId:String(review.id),dueDate:review.dueDate||'',timeZone:review.dueTimeZone||zone(),reviewTitle:review.subjectLabel||review.title});
    button.querySelector('span').textContent=review.dueDate?'Due '+label(review.dueDate):'Due date';
    button.classList.toggle('is-overdue',review.status==='ACTIVE'&&!!review.dueAt&&Date.parse(review.dueAt)<=Date.now());
  }
  window.CollaborationTaskDates={prepare,openDraft:(trigger,options)=>openDraft(trigger,options)};
  function overdueRows(){
    document.querySelectorAll('tr[data-review-id][data-due-at]').forEach(row=>{
      const overdue=row.dataset.status==='ACTIVE'&&!!row.dataset.dueAt&&Date.parse(row.dataset.dueAt)<=Date.now();
      row.classList.toggle('task-overdue',overdue);const badge=row.querySelector('[data-overdue-label]');if(badge)badge.hidden=!overdue;
    });
  }
  function boot(){
    const editor=document.getElementById('collaboration-due-editor');if(!editor)return;
    const home=editor.parentElement,form=editor.querySelector('form'),error=editor.querySelector('[data-date-error]'),submit=form.querySelector('[type=submit]'),input=form.elements.dueDate;
    let busy=false,active=null,draft=null,baseline='',uncertain=false;
    editor.classList.remove('task-date-inline');editor.classList.add('task-date-popup');editor.setAttribute('popover','manual');editor.setAttribute('role','dialog');editor.setAttribute('aria-label','Due date');
    const isOpen=()=>editor.matches(':popover-open');
    function close(restore=true){
      if(busy)return;const previous=active;active=null;draft=null;
      if(isOpen())editor.hidePopover();editor.hidden=true;editor.classList.remove('is-native-draft');home.append(editor);
      if(previous){previous.setAttribute('aria-expanded','false');if(restore&&previous.isConnected)previous.focus({preventScroll:true});}
    }
    function position(){
      if(!active)return;if(!active.isConnected){close(false);return;}
      const box=active.getBoundingClientRect(),margin=12,width=Math.min(250,innerWidth-2*margin);
      editor.style.left=Math.max(margin,Math.min(box.left,innerWidth-width-margin))+'px';
      const height=editor.getBoundingClientRect().height||editor.offsetHeight;
      editor.style.top=Math.max(margin,Math.min(box.bottom+5,innerHeight-height-margin))+'px';
      editor.style.maxWidth=Math.max(0,innerWidth-2*margin)+'px';
    }
    // Browser calendar clicks are retargeted beyond the tiny anchor's rectangle.
    // Its invisible draft anchor must not consume the native selection as an outside click.
    const register=()=>window.NextAiDialogs?.registerDismissal(editor,{isOpen:()=>isOpen()&&!editor.classList.contains('is-native-draft'),containsTarget:target=>target===editor,canDismiss:()=>!busy&&input.value===baseline,close,opener:()=>active});
    register();window.addEventListener('nextai-dialogs-ready',register);
    function expose(){editor.removeAttribute('aria-hidden');editor.classList.remove('is-native-draft');if(!isOpen())editor.showPopover();position();}
    function show(trigger,value,callback){
      if(busy||!trigger?.isConnected||trigger.disabled)return false;
      if(active)close(false);active=trigger;draft=callback||null;baseline=value||'';uncertain=false;
      const owner=trigger.closest('dialog')||document.body;if(editor.parentElement!==owner)owner.append(editor);
      input.value=baseline;form.elements.timeZone.value=trigger.dataset.timeZone||zone();error.hidden=true;submit.disabled=false;
      submit.setAttribute('aria-label',draft?'Use due date':'Save due date');submit.title=draft?'Use date':'Save date';
      trigger.setAttribute('aria-controls',editor.id);trigger.setAttribute('aria-expanded','true');editor.hidden=false;
      if(draft){editor.setAttribute('aria-hidden','true');editor.classList.add('is-native-draft');if(!isOpen())editor.showPopover();position();}else expose();
      register();
      // Keep the existing native picker and its browser calendar; no custom calendar engine.
      try{if(typeof input.showPicker!=='function')throw Error('Native calendar unavailable');input.showPicker();}
      catch{expose();(input.closest('.short-date-control')?.querySelector('.short-date-text')||input).focus();}
      return true;
    }
    async function selectDraft(){
      if(!draft||busy)return;busy=true;submit.disabled=true;error.hidden=true;
      try{await draft(input.value);busy=false;close();}
      catch(ex){expose();error.textContent=ex.message||'The date could not be selected.';error.hidden=false;}
      finally{busy=false;submit.disabled=false;}
    }
    openDraft=(trigger,{value='',onSelect}={})=>typeof onSelect==='function'&&show(trigger,value,onSelect);
    const start=document.querySelector('#thread-conversation-start [name=timeZone]');if(start)start.value=zone();
    document.addEventListener('click',event=>{
      const trigger=event.target.closest('[data-edit-due]');if(!trigger||trigger.disabled||!trigger.dataset.reviewId)return;
      event.preventDefault();event.stopPropagation();if(busy)return;if(active===trigger){close();return;}
      form.action=trigger.dataset.dueUrl||'/app/collaboration/reviews/'+encodeURIComponent(trigger.dataset.reviewId)+'/due-date';show(trigger,trigger.dataset.dueDate||'',null);
    });
    input.addEventListener('change',()=>{if(draft)selectDraft();});
    editor.querySelector('[data-date-cancel]').onclick=()=>close();
    editor.addEventListener('keydown',event=>{if(event.key==='Escape'){event.preventDefault();event.stopPropagation();close();}});
    editor.addEventListener('click',event=>event.stopPropagation());
    document.getElementById('contextual-thread-dialog')?.addEventListener('close',()=>close(false));
    window.addEventListener('resize',position);document.addEventListener('scroll',event=>{if(!editor.contains(event.target))position();},true);
    form.addEventListener('submit',async event=>{
      event.preventDefault();if(busy||uncertain||!active||!form.reportValidity())return;if(draft){await selectDraft();return;}
      const trigger=active,reviewId=trigger.dataset.reviewId;busy=true;submit.disabled=true;error.hidden=true;let definiteFailure=false;
      try{
        const response=await fetch(form.action,{method:'POST',body:new FormData(form),headers:{Accept:'application/json'}}),result=await response.json().catch(()=>({}));
        definiteFailure=!response.ok&&response.status>=400&&response.status<500;
        if(!response.ok||response.redirected||String(result.id)!==reviewId)throw new Error(response.status<500&&result.error?result.error:'The date could not be confirmed. Reopen the task before trying again.');
        document.querySelectorAll('tr[data-review-id]').forEach(row=>{if(row.dataset.reviewId!==String(result.id))return;row.dataset.dueAt=result.dueAt||'';const button=row.querySelector('[data-edit-due]');if(button){button.dataset.dueDate=result.dueDate||'';button.dataset.timeZone=result.dueTimeZone||zone();button.querySelector('span').textContent=label(result.dueDate);}});
        if(document.querySelector('[data-thread-due]')?.dataset.reviewId===String(result.id))prepare(result);overdueRows();busy=false;close();
      }catch(ex){uncertain=!definiteFailure;error.textContent=uncertain?'The save could not be confirmed. Refresh the task before saving again.':ex.message||'The date could not be saved.';error.hidden=false;}
      finally{busy=false;submit.disabled=uncertain;}
    });
    overdueRows();setInterval(overdueRows,60000);
  }
  document.readyState==='loading'?document.addEventListener('DOMContentLoaded',boot):boot();
})();
