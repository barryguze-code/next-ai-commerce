/* Recorded research stays distinct from approval and operational catalogue values. */
(() => {
 'use strict';
 const label=value=>String(value||'Not recorded').toLowerCase().replaceAll('_',' ').replace(/^./,c=>c.toUpperCase()).replace(/^Vitamin d\b/,'Vitamin D');
 function metric(fact){
  if(fact.field_key!=='NUTRITION')return fact.field_key;
  const named=String(fact.value).match(/^(Serving size|Calories per serving|Protein per serving|Sodium per serving):/);if(named)return named[1];
  const stored={servingSize:'Serving size',caloriesPerServing:'Calories per serving',totalFat:'Total fat per serving',saturatedFat:'Saturated fat per serving',transFat:'Trans fat per serving',cholesterol:'Cholesterol per serving',sodium:'Sodium per serving',totalCarbohydrate:'Carbohydrate per serving',dietaryFiber:'Fiber per serving',totalSugars:'Total sugars per serving',addedSugars:'Added sugars per serving',protein:'Protein per serving',vitaminD:'Vitamin D per serving',calcium:'Calcium per serving',iron:'Iron per serving',potassium:'Potassium per serving'};
  return stored[String(fact.basis||'').split(' · ').pop()]||fact.field_key;
 }
 function formatted(fact,field=metric(fact)){
  let text=String(fact.value||'');
  try{const value=JSON.parse(text);if(Array.isArray(value)&&value.every(item=>['string','number'].includes(typeof item)))return value.join(', ');if(value&&typeof value==='object'&&!Array.isArray(value)&&value.value!=null){const prefix=value.qualifier==='less_than'?'<':value.qualifier==='greater_than'?'>':value.qualifier?'': '';if(value.qualifier&&!['less_than','greater_than'].includes(value.qualifier))return 'Not recorded';return prefix+String(value.value)+(value.unit?' '+value.unit:'')+(value.count?' · '+value.count+' '+(value.countUnit||'units'):'');}if(fact.field_key==='NUTRITION'&&field!=='NUTRITION'&&text.trim().startsWith('{'))return 'Not recorded';}catch{if(fact.field_key==='NUTRITION'&&field!=='NUTRITION'&&text.trim().startsWith('{'))return 'Not recorded';}
  return (field==='STORAGE'?label(text):text.replace(field+': ',''))+(fact.unit?' '+fact.unit:'');
 }
 function groups(facts){
  const fields=new Map();for(const fact of facts){const key=metric(fact);if(!fields.has(key))fields.set(key,[]);fields.get(key).push(fact);}
  return [...fields].map(([field,all])=>{
   const replaced=new Set(all.map(f=>f.supersedes_id).filter(Boolean));
   const current=all.filter(f=>!replaced.has(f.id));
   const unique=new Map(current.map(f=>[JSON.stringify([formatted(f,field),f.basis||'',f.pack||'']),f]));
   return {field,all,current:[...unique.values()],conflict:unique.size!==1};
  });
 }

 let details,opener;
 function sourceDetails(group,button){
  if(!details){details=document.createElement('dialog');details.className='invite-dialog';details.dataset.dialogDrag='off';details.setAttribute('aria-labelledby','recorded-source-title');details.innerHTML='<div class="dialog-shell"><header class="dialog-header"><h2 id="recorded-source-title">Source details</h2></header><div class="dialog-body" data-source-body></div><footer class="dialog-actions"><button type="button" class="secondary-button" data-source-close>Close</button></footer></div>';document.body.append(details);window.NextAiDialogs?.enhance(details);const close=()=>{details.close();opener?.focus();};details.querySelector('[data-source-close]').addEventListener('click',close);details.addEventListener('close',()=>opener?.focus());details.addEventListener('cancel',e=>{e.preventDefault();close();});}
  opener=button;const body=details.querySelector('[data-source-body]');body.replaceChildren();
  for(const f of group.all){const row=document.createElement('p');row.style.overflowWrap='anywhere';row.textContent=[label(f.field_key)+': '+f.value+(f.unit?' '+f.unit:''),f.basis,f.pack,label(f.source_kind),f.source_reference,String(f.checked_date||'').slice(0,10),f.claim_status==='CORRECTION'?'Proposed correction · Draft':'Recorded research · Draft'].filter(Boolean).join(' · ');body.append(row);}details.showModal();
 }
 function render(container,facts){container.replaceChildren();for(const group of groups(facts)){
  const row=document.createElement('div'),title=document.createElement('strong'),value=document.createElement('span');row.className='recorded-attribute';title.textContent=label(group.field)+': ';
  if(group.conflict)value.textContent='Conflicting values';else{const f=group.current[0];if(['BRAND_WEBSITE','BRAND_LOGO'].includes(group.field)){try{const url=new URL(f.value);if(url.protocol!=='https:'||url.username||url.password)throw new Error();const a=document.createElement('a');a.href=url.href;a.target='_blank';a.rel='noopener noreferrer';a.textContent=group.field==='BRAND_LOGO'?'Official logo':url.hostname.replace(/^www\./,'');value.append(a);}catch{value.textContent='Not recorded';}}else value.textContent=f.value==='UNKNOWN'?'Not recorded':formatted(f,group.field);}
  const info=document.createElement('button');info.type='button';info.className='secondary-button compact-button';info.textContent='Source details';info.setAttribute('aria-label','Source details for '+label(group.field));info.addEventListener('click',()=>sourceDetails(group,info));row.append(title,value,document.createTextNode(' '),info);container.append(row);
 }}
 window.RecordedProductFacts={groups,render,label,formatted};
})();
