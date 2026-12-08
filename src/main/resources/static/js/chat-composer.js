(()=>{
  const highlights=new WeakMap();
  window.NextAiComposerMentions={mark(field,handle){const entry=highlights.get(field);if(!entry)return;entry.handles.add(String(handle).toLowerCase());entry.paint();},clear(field){const entry=highlights.get(field);if(!entry)return;entry.handles.clear();entry.paint();}};
  function highlight(field){
    const wrapper=document.createElement('div'),mirror=document.createElement('div'),content=document.createElement('div');
    wrapper.className='chat-compose-editor';mirror.className='chat-mention-mirror';mirror.setAttribute('aria-hidden','true');mirror.inert=true;content.className='chat-mention-content';mirror.append(content);field.before(wrapper);wrapper.append(mirror,field);
    const handles=new Set();let composing=false;
    function paint(){
      try{
        const plain=field.value,forced=window.matchMedia?.('(forced-colors: active)').matches;
        if(composing||forced||!handles.size||!plain){wrapper.classList.remove('has-assigned-mentions');mirror.hidden=true;return;}
        const css=getComputedStyle(field);for(const name of ['font','lineHeight','letterSpacing','wordSpacing','textIndent','textAlign','tabSize','direction','padding','boxSizing'])content.style[name]=css[name];
        content.style.width=field.clientWidth+'px';content.style.transform='translate('+(-field.scrollLeft)+'px,'+(-field.scrollTop)+'px)';
        content.replaceChildren();let at=0,marked=false;
        for(const match of plain.matchAll(/(^|\s)(@[A-Za-z0-9._-]+)/g)){
          content.append(document.createTextNode(plain.slice(at,match.index)+match[1]));
          if(handles.has(match[2].slice(1).toLowerCase())){const token=document.createElement('span');token.className='chat-assigned-mention';token.textContent=match[2];content.append(token);marked=true;}else content.append(document.createTextNode(match[2]));at=match.index+match[0].length;
        }
        content.append(document.createTextNode(plain.slice(at)+'\u200b'));mirror.hidden=!marked;wrapper.classList.toggle('has-assigned-mentions',marked);
      }catch{wrapper.classList.remove('has-assigned-mentions');mirror.hidden=true;}
    }
    highlights.set(field,{handles,paint});field.addEventListener('input',paint);field.addEventListener('scroll',paint);
    field.addEventListener('compositionstart',()=>{composing=true;paint();});field.addEventListener('compositionend',()=>{composing=false;paint();});
    field.form?.addEventListener('reset',()=>{handles.clear();queueMicrotask(paint);});
    if(window.ResizeObserver)new ResizeObserver(paint).observe(field);window.matchMedia?.('(forced-colors: active)').addEventListener?.('change',paint);mirror.hidden=true;
  }
  function boot(){
    document.querySelectorAll('#contextual-thread-dialog .collaboration-composer').forEach(form=>{
      if(form.dataset.compactReady)return;form.dataset.compactReady='true';
      const field=form.querySelector('textarea'),tools=form.querySelector('.thread-compose-tools'),submit=form.querySelector('button[type=submit]'),footer=form.querySelector('footer');
      if(!field||!tools||!submit)return;
      field.rows=1;field.setAttribute('aria-label','Message');
      const resize=()=>{field.style.height='auto';field.style.height=Math.min(160,field.scrollHeight)+'px';};field.addEventListener('input',resize);field.addEventListener('focus',resize);
      submit.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m3 3 18 9-18 9 4-9-4-9ZM7 12h14"/></svg>';submit.setAttribute('aria-label','Send message');submit.title='Enter to send · Shift+Enter for a new line';submit.setAttribute('aria-description','Enter to send. Shift+Enter for a new line.');
      const attachment=tools.querySelector('label');attachment.title='Attach files';attachment.setAttribute('aria-label','Attach files');
      const add=document.createElement('button');add.type='button';add.className='chat-add-person';add.title='Mention a teammate';add.setAttribute('aria-label','Mention a teammate');add.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 20v-2a4 4 0 0 0-4-4H7a4 4 0 0 0-4 4v2M9 10a4 4 0 1 0 0-8 4 4 0 0 0 0 8M19 8v6M16 11h6"/></svg>';
      add.textContent='@';add.onclick=()=>{field.focus();field.setRangeText((field.value&&!/\s$/.test(field.value)?' ':'')+'@',field.selectionStart,field.selectionEnd,'end');field.dispatchEvent(new Event('input',{bubbles:true}));};
      const shell=document.createElement('div');shell.className='chat-compose-shell';field.before(shell);shell.append(field,tools);highlight(field);tools.append(add,submit);
      const filename=tools.querySelector('[data-attachment-name]');if(filename){filename.setAttribute('aria-live','polite');filename.classList.add('chat-file-status');filename.hidden=true;tools.querySelector('input[type=file]')?.addEventListener('change',event=>filename.hidden=!event.target.files.length);}
      if(footer){footer.className='chat-compose-hint';footer.replaceChildren();footer.hidden=true;}
    });

  }
  document.readyState==='loading'?document.addEventListener('DOMContentLoaded',boot):boot();
})();
