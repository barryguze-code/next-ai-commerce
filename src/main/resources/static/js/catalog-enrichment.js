(() => {
 'use strict';
 const human=value=>String(value||'').toLowerCase().replaceAll('_',' ').replace(/^./,c=>c.toUpperCase());
 const marketLabel=value=>value==='ATVPDKIKX0DER'?'Amazon US':String(value||'Unknown');
 const checkedLabel=value=>{const text=String(value||'');if(!/^\d{4}-\d{2}-\d{2}$/.test(text))return text||'Unknown';const date=new Date(text+'T00:00:00Z');return Number.isNaN(date.getTime())?text:date.toLocaleDateString('en-US',{month:'short',day:'numeric',year:'numeric',timeZone:'UTC'});};
 const sourceLabel=value=>String(value||'Unknown').replace(/https?:\/\/[^\s;|]+/g,text=>{try{const url=new URL(text),part=url.pathname.split('/').filter(Boolean).pop();return url.hostname.replace(/^www\./,'')+(part?' · '+decodeURIComponent(part).replaceAll('-',' '):'');}catch{return text;}}).replace(/\/(?:Users|home|tmp)\/[^;|\n]+/g,text=>text.slice(text.lastIndexOf('/')+1));
 document.querySelectorAll('[data-global-recorded-facts]').forEach(container=>{
  const facts=[...container.querySelectorAll('[data-global-recorded-fact]')].map(node=>({id:node.dataset.id,field_key:node.dataset.field,value:node.dataset.value,unit:node.dataset.unit,basis:node.dataset.basis,pack:node.dataset.pack,source_reference:node.dataset.source,source_kind:node.dataset.sourceKind,checked_date:node.dataset.checked,claim_status:node.dataset.status,supersedes_id:node.dataset.supersedes}));
  window.RecordedProductFacts.render(container,facts);
 });
 document.querySelectorAll('[data-enrichment-source]').forEach(line=>{const ref=line.dataset.enrichmentSource;line.title=ref;line.textContent='Source: '+human(line.dataset.sourceKind)+' · '+sourceLabel(ref)+' · Checked: '+checkedLabel(line.dataset.checked);});
 document.querySelectorAll('[data-enrichment-context]').forEach(line=>{line.textContent='Basis: '+line.dataset.basis+' · Market: '+marketLabel(line.dataset.market)+' · Pack: '+line.dataset.pack;});
 document.querySelectorAll('[data-account-product-facts]').forEach(section=>{
  const dialog=section.closest('dialog'),output=section.querySelector('[data-account-facts-output]');
  let loaded=false,generation=0,saving=false;
  const closeButtons=[...dialog.querySelectorAll('.dialog-close,[onclick*="close()"]')];
  const reset=()=>{++generation;loaded=false;output.textContent='Open this dialog to load mapped account facts.';};
  dialog.addEventListener('close',reset);
  dialog.addEventListener('cancel',event=>{if(saving)event.preventDefault();});
  const load=async()=>{
   if(!dialog.open||loaded)return;loaded=true;const revision=++generation;output.textContent='Loading account facts…';
   try{
    const response=await fetch(section.dataset.url,{credentials:'same-origin',headers:{Accept:'application/json'}});
    if(!response.ok)throw new Error('unavailable');const facts=await response.json();if(revision!==generation||!dialog.open)return;output.replaceChildren();
    if(!facts.length){output.textContent='No account facts have an existing account catalogue mapping to this product.';return;}
    window.RecordedProductFacts.render(output,facts);
    const correction=document.createElement('fieldset'),legend=document.createElement('legend');legend.textContent='Proposed account correction · Draft';correction.append(legend);
    const fields={},select=document.createElement('select'),previousLabel=document.createElement('label');previousLabel.textContent='Previous account fact to correct';
    for(const fact of facts){const option=document.createElement('option');option.value=fact.id;option.textContent=human(fact.field_key)+' · '+fact.value;select.append(option);}previousLabel.append(select);correction.append(previousLabel);
    for(const [name,label,type] of [['value','Proposed account value','textarea'],['source','Source reference','input'],['checked','Checked date','date']]){const wrapper=document.createElement('label'),input=document.createElement(type==='textarea'?'textarea':'input');wrapper.textContent=label;if(type==='date')input.type='date';input.setAttribute('form','account-fact-corrections');input.required=true;fields[name]=input;wrapper.append(input);correction.append(wrapper);}
    const save=document.createElement('button');save.type='button';save.className='secondary-button compact-button';save.textContent='Save account correction';const status=document.createElement('p');status.setAttribute('role','status');
    save.addEventListener('click',async()=>{
     if(saving||revision!==generation||!Object.values(fields).every(input=>input.reportValidity()))return;const fact=facts.find(item=>item.id===select.value);if(!fact)return;
     saving=true;save.disabled=true;select.disabled=true;closeButtons.forEach(button=>button.disabled=true);save.textContent='Saving…';
     try{const headers={'Content-Type':'application/json'};headers[section.dataset.csrfHeader]=section.dataset.csrfToken;const response=await fetch('/app/catalog/enrichment/'+encodeURIComponent(section.dataset.store)+'/'+encodeURIComponent(fact.candidate_id),{method:'POST',credentials:'same-origin',headers,body:JSON.stringify({field:fact.field_key,value:fields.value.value,unit:fact.unit,basis:fact.basis,market:fact.market,pack:fact.pack,sourceKind:'USER_INPUT',sourceReference:fields.source.value,checkedDate:fields.checked.value,identityVerified:false,status:'CORRECTION',supersedes:fact.id})});if(!response.ok){const error=await response.json().catch(()=>({}));throw new Error(error.error||'The account correction could not be saved.');}if(revision===generation&&dialog.open)status.textContent='Account-only draft correction saved. Global and operational values are unchanged.';
     }catch(error){if(revision===generation&&dialog.open){status.textContent=error.message;fields.value.focus();}}
     finally{saving=false;save.disabled=false;select.disabled=false;closeButtons.forEach(button=>button.disabled=false);save.textContent='Save account correction';}
    });correction.append(save,status);output.append(correction);
   }catch{if(revision===generation&&dialog.open){loaded=false;output.textContent='Account facts could not be loaded. Close and reopen to retry.';}}
  };
  new MutationObserver(()=>{if(dialog.open)load();else if(!saving)reset();}).observe(dialog,{attributes:true,attributeFilter:['open']});
 });
})();
