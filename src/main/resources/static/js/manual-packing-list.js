(() => {
  const dialog = document.getElementById('manual-packing-list-dialog');
  if (!dialog) return;
  const form = dialog.querySelector('form'), search = form.querySelector('[data-manual-search]'), results = form.querySelector('[data-manual-results]');
  const vendor = form.querySelector('[data-manual-vendor]'), warehouse = form.querySelector('[data-manual-warehouse]'), lines = form.querySelector('[data-manual-lines]'), error = form.querySelector('[data-manual-error]');
  const selected = new Map(); let epoch = 0, optionsEpoch = 0, optionsLoading = false, optionsValid = false, timer, pending = false, requestId, opener, fingerprint, previewToken = null, fileBusy = false, fileProblem = false;
  const fail = message => { error.textContent = message; error.hidden = false; };
  const option = (value, text) => { const o = document.createElement('option'); o.value = value; o.textContent = text; return o; };
  async function json(url, init) { const r = await fetch(url, init); const data = await r.json(); if (!r.ok) { const failure=new Error(data.message || 'Could not load packing-list details. Please try again.'); failure.current=data.current; throw failure; } return data; }
  const fileInput = form.querySelector('[data-manual-file]'), fileStatus = form.querySelector('[data-manual-file-status]'), fileIssues = form.querySelector('[data-manual-file-issues]');
  const totalLimit = 100000000;
  function packOf(item) { return item.caseConfirmed ? Number(item.unitsPerCase) : Number(item.ownerCaseSize || item.accountCaseSize); }
  function compactNumber(value) { return Number.isInteger(value) ? String(value) : Number(value.toFixed(8)).toString(); }
  function exactEachTotal(value, pack = 1) {
    if(!Number.isInteger(pack)||pack<1||pack>100000)return null;
    const number=Number(value),match=String(value).trim().match(/^(\d+)(?:\.(\d*))?(?:e([+-]?\d+))?$/i);
    if(!match||!Number.isFinite(number)||number<=0||number>totalLimit)return null;
    const scale=(match[2]||'').length-Number(match[3]||0);if(Math.abs(scale)>20)return null;
    let numerator=BigInt(match[1]+(match[2]||''))*BigInt(pack),denominator=1n;
    if(scale>=0)denominator=10n**BigInt(scale);else numerator*=10n**BigInt(-scale);
    if(numerator%denominator!==0n)return null;const total=Number(numerator/denominator);
    return Number.isSafeInteger(total)&&total>0&&total<=totalLimit?total:null;
  }

  function productIdentity(item) {
    const picture=document.createElement('span');picture.className='catalogue-choice-picture';const fallback=document.createElement('span');fallback.className='catalogue-choice-initial';fallback.setAttribute('aria-hidden','true');fallback.textContent=String(item.name||'?').trim().charAt(0).toUpperCase()||'?';picture.append(fallback);
    if(item.imageUrl){const image=document.createElement('img');image.src=item.imageUrl;image.alt='';image.width=image.height=52;fallback.hidden=true;image.onerror=()=>{image.hidden=true;fallback.hidden=false;};picture.append(image);}
    const copy=document.createElement('span');copy.className='catalogue-choice-copy';const name=document.createElement('strong');name.textContent=item.name;const code=document.createElement('small');code.textContent=[item.sku||item.accountSku,item.vendorItemCode,item.identifier].filter((value,i,all)=>value&&all.indexOf(value)===i).join(' · ');copy.append(name,code);return[picture,copy];
  }
  function draw() {
    lines.replaceChildren(); form.querySelector('[data-manual-products-count]').textContent = 'Products (' + selected.size + ')';
    for (const item of selected.values()) {
      const row = document.createElement('fieldset'); row.className = 'credential-fields manual-product-line'; row.dataset.itemId = item.id;
      const legend=document.createElement('legend');legend.className='sr-only';legend.textContent=item.name;row.append(legend);const main=document.createElement('div');main.className='manual-product-main';row.append(main);const title=document.createElement('div');title.className='manual-product-identity';title.append(...productIdentity(item));main.append(title);
      if (item.importedQuantity != null) { const note = document.createElement('small'); note.className = 'cell-note'; note.textContent = 'File quantity: ' + item.importedQuantity; row.append(note); }
      const pair = document.createElement('div'); pair.className = 'case-unit-pair';
      const cases = window.NextAiCaseUnitFields.field(pair,item.name,'Cases',{min:0,step:'any'}), each = window.NextAiCaseUnitFields.field(pair,item.name,'Each',{min:1,step:'1',required:true,max:totalLimit}); main.append(pair);
      const editor=document.createElement('div');editor.className='manual-case-editor';editor.hidden=true;
      const label=document.createElement('label');label.className='case-unit-label';label.textContent='Units per case';
      const packInput=document.createElement('input');packInput.className='case-unit-input';packInput.type='number';packInput.min='1';packInput.max='100000';packInput.step='1';packInput.dataset.manualCaseSize='';packInput.setAttribute('aria-label','Units per case for '+item.name+' from '+(vendor.selectedOptions[0]?.textContent||'the selected vendor'));label.append(packInput);
      const helper=document.createElement('small');helper.className='cell-note';helper.textContent='Updates this vendor’s case size for future use.';
      const saveCase=document.createElement('button');saveCase.type='button';saveCase.className='secondary-button compact-button';saveCase.textContent='Save';saveCase.dataset.manualCaseSave='';
      const cancelCase=document.createElement('button');cancelCase.type='button';cancelCase.className='secondary-button compact-button';cancelCase.textContent='Cancel';cancelCase.dataset.manualCaseCancel='';
      const caseError=document.createElement('small');caseError.className='cell-note';caseError.setAttribute('role','status');caseError.hidden=true;
      const editorActions=document.createElement('div');editorActions.className='manual-case-actions';editorActions.append(saveCase,cancelCase);editor.append(label,helper,editorActions,caseError);
      if(item.caseConfirmed&&item.ownerCaseSize!=null&&Number(item.ownerCaseSize)!==Number(item.unitsPerCase)){
        item.caseFactConflict=true;const warning=document.createElement('small');warning.className='cell-note';warning.dataset.manualCaseConflict='';warning.textContent='The vendor case size differs from the value entered for this packing list. Review before creating.';row.append(warning);const use=document.createElement('button');use.type='button';use.className='secondary-button compact-button';use.textContent='Use vendor case size';use.dataset.manualCaseConflict='';use.onclick=()=>{item.ownerCaseSize=null;item.caseFactConflict=false;item.unit='';item.quantity='';item.unitNeedsReview=true;requestId=null;draw();eligibility();};row.append(use);
      }else item.caseFactConflict=false;
      const basis=document.createElement('button');basis.type='button';basis.className='cell-note manual-case-basis';basis.dataset.manualCaseEdit='';basis.setAttribute('aria-label','Edit units per case for '+item.name);basis.title='Saved case size for '+(vendor.selectedOptions[0]?.textContent||'the selected vendor');title.querySelector('.catalogue-choice-copy').append(basis,editor);item.caseEditing=false;
      const feedback = document.createElement('small'); feedback.className = 'cell-note'; feedback.setAttribute('role','status'); row.append(feedback);
      const packValue = () => packOf(item);
      const sync = () => {
        const pack = packValue(), known = Number.isInteger(pack) && pack > 0 && pack <= 100000;
        cases.disabled = !known; basis.textContent = (known ? compactNumber(pack) + ' / case' : 'Set case size')+' ✎';basis.disabled=pending||!vendor.value||item.vendorCompatible===false;basis.title=(item.caseConfirmed?'Saved vendor case size':item.ownerCaseSize?'Case size for this packing list':'Current account case basis')+' · '+(vendor.selectedOptions[0]?.textContent||'Choose vendor'); if(item.unit==='CASE'&&!known){feedback.textContent='Units per case is required for Cases.';}
        if (item.quantity == null || item.quantity === '' || !item.unit) { cases.value = ''; each.value = ''; return; }
        const total = exactEachTotal(item.quantity,item.unit==='CASE'?pack:1);
        each.value = total != null ? String(total) : '';
        cases.value = item.unit==='CASE' ? String(item.quantity) : known && total != null ? compactNumber(total / pack) : '';
      };
      const update = isCases => {
        const value = isCases ? cases.value : each.value, pack = packValue();
        cases.setCustomValidity(''); each.setCustomValidity(''); feedback.textContent = '';
        if (isCases && !item.caseConfirmed) { item.ownerCaseSize = pack; item.expectedAccountCaseSize = item.accountCaseSize ?? null; }
        item.unit = isCases ? 'CASE' : 'EA'; item.quantity = value; if(item.previewRowNumber!=null)item.fileEdited=true; item.unitNeedsReview = false; requestId = null;
        const total = exactEachTotal(value,isCases?pack:1), valid = total != null;
        if (!valid) { feedback.textContent = 'Enter a positive whole Each quantity, or Cases that convert to whole Each.'; each.setCustomValidity(feedback.textContent); if(isCases)each.value = ''; }
        else { if(isCases)each.value = String(total); else cases.value = cases.disabled ? '' : compactNumber(total / pack); }
        eligibility();
      };
      cases.oninput = () => update(true); each.oninput = () => update(false);
      const closeCase=()=>{if(pending)return;editor.hidden=true;basis.hidden=false;item.caseEditing=false;caseError.hidden=true;packInput.value=Number.isInteger(packValue())&&packValue()>0?String(packValue()):'';eligibility();basis.focus({preventScroll:true});};
      basis.onclick=()=>{if(pending||optionsLoading||!optionsValid)return;packInput.value=Number.isInteger(packValue())&&packValue()>0?String(packValue()):'';packInput.setCustomValidity('');editor.hidden=false;basis.hidden=true;item.caseEditing=true;caseError.hidden=true;eligibility();packInput.focus();};
      cancelCase.onclick=closeCase;
      packInput.oninput=()=>{packInput.setCustomValidity('');caseError.hidden=true;};
      const acceptCase=current=>{
        if(current.itemId!==item.id||current.vendorId!==vendor.value||!current.offerId||!current.caseSourcePackagingVersionId||!Number.isInteger(Number(current.unitsPerCase))||Number(current.unitsPerCase)<1||Number(current.unitsPerCase)>100000)throw Error('The saved vendor case size could not be verified. Refresh product details.');
        item.offerId=current.offerId;item.caseSourcePackagingVersionId=current.caseSourcePackagingVersionId;item.unitsPerCase=Number(current.unitsPerCase);item.caseConfirmed=true;item.ownerCaseSize=null;item.caseFactConflict=false;row.querySelectorAll('[data-manual-case-conflict]').forEach(node=>node.remove());
        item.unitNeedsReview=!!item.unit&&exactEachTotal(item.quantity,item.unit==='CASE'?packValue():1)==null;sync();
      };
      saveCase.onclick=async()=>{
        if(pending||optionsLoading||!optionsValid)return;
        if(!packInput.checkValidity()||!Number.isInteger(Number(packInput.value))||Number(packInput.value)<1){packInput.setCustomValidity('Enter a whole case size from 1 to 100000.');packInput.reportValidity();return;}
        if(!item.offerId||!vendor.value){caseError.textContent='Refresh product details for the selected vendor before saving.';caseError.hidden=false;return;}
        const command={itemId:item.id,vendorId:vendor.value,unitsPerCase:Number(packInput.value),expectedOfferId:item.offerId,expectedPackagingVersionId:item.caseSourcePackagingVersionId||null,expectedCaseSize:item.caseConfirmed?item.unitsPerCase:null};
        const key=JSON.stringify(command);if(item.caseSaveFingerprint!==key){item.caseSaveFingerprint=key;item.caseSaveRequestId=crypto.randomUUID();}
        command.requestId=item.caseSaveRequestId;
        const csrf=document.getElementById('buy-shipping-csrf')||document.getElementById('receiving-csrf'),headers={'Content-Type':'application/json',Accept:'application/json'};if(csrf)headers[csrf.dataset.header]=csrf.value;
        pending=true;editor.setAttribute('aria-busy','true');const controls=[...form.elements],disabled=controls.map(c=>c.disabled);controls.forEach(c=>c.disabled=true);let saved=false;
        try{const current=await json('/app/receiving/manual-case-size',{method:'POST',headers,body:JSON.stringify(command)});acceptCase(current);if(Number(current.unitsPerCase)!==command.unitsPerCase)throw Error('The current vendor case size is '+current.unitsPerCase+'. Review before saving again.');requestId=null;if(item.previewRowNumber!=null)item.fileEdited=true;saved=true;}
        catch(failure){if(failure.current){try{acceptCase(failure.current);item.unitNeedsReview=!!item.unit;}catch(invalid){failure=invalid;}}caseError.textContent=failure.message;caseError.hidden=false;}
        finally{pending=false;controls.forEach((c,i)=>c.disabled=disabled[i]);sync();editor.removeAttribute('aria-busy');if(saved)closeCase();else eligibility();}
      };
      packInput.onkeydown=event=>{if(event.key==='Enter'){event.preventDefault();event.stopPropagation();saveCase.click();}};
      editor.addEventListener('keydown',event=>{if(event.key==='Escape'){event.preventDefault();event.stopPropagation();closeCase();}});
      const remove = document.createElement('button'); remove.type = 'button'; remove.className = 'list-remove-action';remove.title='Remove '+item.name+' from packing list';if(window.NextAiIcons?.create)remove.append(window.NextAiIcons.create('action:listRemove'));else{const image=document.createElement('img');image.src='/images/platform/actions/listRemove.svg';image.dataset.platformIcon='action:listRemove';image.alt='';remove.append(image);} remove.setAttribute('aria-label','Remove '+item.name+' from packing list'); remove.disabled = item.previewRowNumber != null;
      if (remove.disabled) remove.title = 'Remove the file to change its imported product rows.';
      remove.onclick = () => { selected.delete(item.id); optionsEpoch++; optionsLoading = false; requestId = null; draw(); refresh(); }; main.append(remove);
      if(item.vendorCompatible===false||item.buyingCostKnown===false){const issue=document.createElement('small');issue.className='cell-note';issue.textContent=item.vendorCompatible===false?'Choose a vendor with buying terms for this product.':'Add the missing vendor cost in the catalogue, then refresh product details.';row.append(issue);}
      lines.append(row); sync();
    }
  }
  function eligibility() { lines.querySelectorAll('[data-manual-case-edit]').forEach(button=>{const item=selected.get(button.closest('[data-item-id]').dataset.itemId);button.disabled=pending||optionsLoading||!optionsValid||!vendor.value||item?.vendorCompatible===false;}); form.querySelectorAll('[data-manual-file-cases],[data-manual-file-each]').forEach(button=>button.disabled=pending||fileBusy||fileProblem||!previewToken); form.querySelector('[data-manual-submit]').disabled = pending || optionsLoading || !optionsValid || !selected.size || fileBusy || fileProblem || [...selected.values()].some(i => !i.unit || i.quantity === "" || i.unitNeedsReview || i.caseEditing || i.caseFactConflict || i.vendorCompatible===false || i.buyingCostKnown===false); }
  function clearOptions() { vendor.replaceChildren(option('', 'Choose vendor')); vendor.disabled=false; vendor.closest('label').hidden=false; form.querySelector('[data-manual-vendor-info]').hidden=true; warehouse.replaceChildren(option('', 'Choose warehouse')); form.querySelector('[data-manual-location-note]').textContent = ''; warehouse.closest('label').hidden = true; }
  async function refresh() {

    const requestedVendor=vendor.value;vendor.value='';vendor.disabled=true;vendor.closest('label').hidden=false;form.querySelector('[data-manual-vendor-info]').hidden=true;const version = ++optionsEpoch; optionsValid = false; optionsLoading = true; eligibility(); form.setAttribute('aria-busy', 'true');
    try {
      const params = new URLSearchParams(); selected.forEach(i => params.append('itemIds', i.id)); if (requestedVendor) params.set('vendorId', requestedVendor);
      const data = await json('/app/receiving/manual-options?' + params);
      if (version !== optionsEpoch || !dialog.open) return;
      const oldVendor = requestedVendor, oldWarehouse = warehouse.value;
      vendor.replaceChildren(option('', 'Choose vendor'), ...data.vendors.map(v => option(v.id, v.name))); vendor.value = data.vendors.length===1?data.vendors[0].id:data.vendors.some(v=>v.id===oldVendor)?oldVendor:'';vendor.disabled=false;const info=form.querySelector('[data-manual-vendor-info]');info.textContent=data.vendors.length===1?'Vendor · '+data.vendors[0].name:'';info.hidden=data.vendors.length!==1;vendor.closest('label').hidden=data.vendors.length===1;if(data.vendors.length===1&&selected.size&&oldVendor!==vendor.value){await refresh();return;}
      warehouse.replaceChildren(option('', 'Choose warehouse'), ...data.warehouses.map(w => option(w.id, w.name))); warehouse.value = oldWarehouse || data.singleWarehouseId || ''; warehouse.closest('label').hidden = data.warehouses.length === 1;
      warehouse.onchange = () => { const w = data.warehouses.find(w => w.id === warehouse.value); form.querySelector('[data-manual-location-note]').textContent = w && !w.activeLocationCount ? 'Add a storage location before saving a receipt in this warehouse.' : ''; requestId = null; }; warehouse.onchange();
      data.items.forEach(i => { const old = selected.get(i.id); const changedCase = old?.unit === 'CASE' && (old.caseConfirmed !== i.caseConfirmed || (old.caseConfirmed && (old.caseSourcePackagingVersionId !== i.caseSourcePackagingVersionId || Number(old.unitsPerCase) !== Number(i.unitsPerCase))) || (!old.caseConfirmed && (old.accountCaseSize==null?null:Number(old.accountCaseSize)) !== (i.accountCaseSize==null?null:Number(i.accountCaseSize)))); selected.set(i.id, {...old, ...i, ...(changedCase ? {unit:'',unitNeedsReview:true} : {})}); }); draw(); optionsValid = true; window.NextAiPlatformControls?.enhance(dialog); error.hidden = true;
    } catch (e) { if (version === optionsEpoch) { clearOptions();fail(e.message); } } finally { if (version === optionsEpoch) { optionsLoading = false; eligibility(); form.removeAttribute('aria-busy'); } }
  }
  form.querySelector('[data-manual-retry]').onclick = () => refresh();
  vendor.onchange = () => { if(previewToken||fileBusy){fileEpoch++;fileBusy=false;fileProblem=true;fileStatus.textContent='Vendor changed. Load the file again before creating the packing list.';fileStatus.hidden=false;} requestId = null; selected.forEach(i => { i.caseConfirmed = false; if (i.unit === 'CASE') {i.unit = '';i.unitNeedsReview = true;} }); draw(); refresh(); };
  const searchStatus = form.querySelector('[data-manual-search-status]'), searchRetry = form.querySelector('[data-manual-search-retry]');
  let choices = [], activeChoice = -1, composing = false;
  const currentScope = () => document.querySelector('main[data-basket-scope]')?.dataset.basketScope || document.querySelector('#general-task-context')?.dataset.account || '';
  let fileEpoch = 0;
  function resetFile() {
    fileEpoch++; previewToken = null; fileBusy = false; fileProblem = false; fileInput.value = ''; fileIssues.replaceChildren(); fileStatus.hidden = true;
    form.querySelector('[data-manual-clear-file]').hidden = true; form.querySelector('[data-manual-file-quantities]').hidden = true;
    selected.forEach((item,key) => { if(item.previewRowNumber != null)selected.delete(key); });
    form.querySelectorAll('[data-manual-file-cases],[data-manual-file-each]').forEach(button=>button.setAttribute('aria-pressed','false'));
  }
  form.querySelector('[data-manual-clear-file]').onclick = () => { resetFile(); requestId = null; draw(); refresh(); };
  fileInput.onchange = () => { fileEpoch++; fileBusy=false; fileProblem = true; fileStatus.textContent = 'Choose the vendor, then load the file to review its products.'; fileStatus.hidden = false; form.querySelector('[data-manual-clear-file]').hidden = false; eligibility(); };
  form.querySelector('[data-manual-load-file]').onclick = async () => {
    if(pending || fileBusy)return;
    const file = fileInput.files?.[0];
    if(!file || !vendor.value){fileStatus.textContent = !file ? 'Choose a product file first.' : 'Choose a vendor before loading the file.';fileStatus.hidden=false;return;}
    const version=++fileEpoch, scope=currentScope(), chosenVendor=vendor.value, data=new FormData(); data.append('file',file);data.append('vendorId',chosenVendor);
    const csrf=document.getElementById('buy-shipping-csrf')||document.getElementById('receiving-csrf'),headers={Accept:'application/json'};if(csrf)headers[csrf.dataset.header]=csrf.value;
    fileBusy=true;fileProblem=true;eligibility();fileStatus.textContent='Loading products…';fileStatus.hidden=false;
    try {
      const preview=await json('/app/receiving/manual-preview',{method:'POST',headers,body:data});
      if(version!==fileEpoch||!dialog.open||scope!==currentScope()||chosenVendor!==vendor.value)return;
      if(!preview.previewToken||!Array.isArray(preview.rows))throw new Error('The file preview could not be confirmed. Load the file again.');
      selected.forEach((item,key)=>{if(item.previewRowNumber!=null)selected.delete(key);});fileIssues.replaceChildren();previewToken=preview.previewToken;fileProblem=false;
      const seen=new Set(selected.keys());
      for(const entry of preview.rows){
        const duplicate=entry.itemId&&seen.has(entry.itemId), unresolved=!entry.itemId||entry.matches?.length!==1||duplicate;
        if(unresolved){fileProblem=true;const note=document.createElement('p');note.className='notice error';note.textContent='Row '+entry.rowNumber+' · '+entry.identifier+': '+(duplicate?'This product is already included. Correct the file before loading again.':(entry.issues||[]).filter(message=>!message.startsWith('Choose whether')).join(' ')||'Use a unique catalogue identifier and load the file again.');fileIssues.append(note);continue;}
        seen.add(entry.itemId);selected.set(entry.itemId,{id:entry.itemId,name:entry.name,sku:entry.sku,imageUrl:entry.imageUrl,importedQuantity:entry.importedQuantity,previewRowNumber:entry.rowNumber,quantity:'',unit:'',fileEdited:false});
      }
      fileStatus.textContent=preview.rows.length+' file rows loaded'+(fileProblem?' · Correct the listed identifiers and load again.':' · Choose whether file quantities mean Cases or Each.');
      form.querySelector('[data-manual-clear-file]').hidden=false;form.querySelector('[data-manual-file-quantities]').hidden=false;requestId=null;draw();await refresh();
    } catch(failure){if(version===fileEpoch){fileProblem=true;fileStatus.textContent=failure.message||'Products could not be loaded. Please retry.';}}
    finally{if(version===fileEpoch){fileBusy=false;eligibility();}}
  };
  function applyImported(asCases) {
    if(pending||fileBusy||!previewToken)return;
    let count=0;
    selected.forEach(item=>{
      if(item.previewRowNumber==null||item.fileEdited)return;
      item.quantity=item.importedQuantity==null?'':String(item.importedQuantity);item.unit=asCases?'CASE':'EA';item.unitNeedsReview=false;
      if(asCases&&!item.caseConfirmed){const pack=Number(item.ownerCaseSize||item.accountCaseSize);if(Number.isInteger(pack)&&pack>0){item.ownerCaseSize=pack;item.expectedAccountCaseSize=item.accountCaseSize??null;}}
      count++;
    });
    form.querySelector('[data-manual-file-cases]').setAttribute('aria-pressed',String(asCases));form.querySelector('[data-manual-file-each]').setAttribute('aria-pressed',String(!asCases));
    fileStatus.textContent='Applied as '+(asCases?'Cases':'Each')+' to '+count+' untouched file rows. Review quantities before creating.';requestId=null;draw();eligibility();
  }
  form.querySelector('[data-manual-file-cases]').onclick=()=>applyImported(true);form.querySelector('[data-manual-file-each]').onclick=()=>applyImported(false);
  function closeChoices(clear = false) {
    results.hidden = true; search.setAttribute('aria-expanded','false'); search.removeAttribute('aria-activedescendant'); activeChoice = -1;
    results.querySelectorAll('[role=option]').forEach(row => row.setAttribute('aria-selected','false'));
    if (clear) { choices = []; results.replaceChildren(); }
  }
  function searchMessage(message = '') { searchStatus.textContent = message; searchStatus.hidden = !message; }
  function choose(item) {
    if (pending) return;
    if (!selected.has(item.id)) selected.set(item.id,item);
    epoch++; search.value = ''; closeChoices(true); searchMessage(); searchRetry.hidden = true;
    requestId = null; draw(); refresh(); search.focus();
  }
  function activate(index) {
    if (!choices.length) return;
    activeChoice = (index + choices.length) % choices.length;
    results.hidden = false; search.setAttribute('aria-expanded','true');
    const rows = [...results.querySelectorAll('[role=option]')];
    rows.forEach((row,i) => row.setAttribute('aria-selected',String(i === activeChoice)));
    search.setAttribute('aria-activedescendant',rows[activeChoice].id); rows[activeChoice].scrollIntoView?.({block:'nearest'});
  }
  async function lookup(q, version, scope) {
    searchMessage('Searching…'); searchRetry.hidden = true; search.setAttribute('aria-busy','true');
    try {
      const data = await json('/app/catalog/product-search?q=' + encodeURIComponent(q));
      if (version !== epoch || !dialog.open || currentScope() !== scope || search.value.trim() !== q) return;
      choices = data; activeChoice = -1;
      results.replaceChildren(...data.map((item,index) => {
        const row = document.createElement('button'); row.type = 'button'; row.className = 'catalogue-choice-option'; row.tabIndex = -1;
        row.id = 'manual-product-option-' + version + '-' + index; row.setAttribute('role','option'); row.setAttribute('aria-selected','false');
        row.append(...productIdentity(item)); row.addEventListener('pointerdown',event => event.preventDefault()); row.onclick = () => choose(item); return row;
      }));
      results.hidden = !data.length; search.setAttribute('aria-expanded',String(data.length > 0)); searchMessage(data.length ? '' : 'No matching products.');
    } catch (_) { if (version === epoch && dialog.open && currentScope() === scope) { closeChoices(true); searchMessage('Products could not be loaded. Please try again.'); searchRetry.hidden = false; } }
    finally { if (version === epoch) search.removeAttribute('aria-busy'); }
  }
  search.oninput = () => {
    clearTimeout(timer); const q = search.value.trim(), version = ++epoch; closeChoices(true); searchMessage(); searchRetry.hidden = true; search.removeAttribute('aria-busy');
    if (composing || q.length < 2) return;
    const scope = currentScope(); timer = setTimeout(() => lookup(q,version,scope),500);
  };
  search.addEventListener('compositionstart',()=>{composing=true;clearTimeout(timer);epoch++;closeChoices(true);searchMessage();search.removeAttribute('aria-busy');});
  search.addEventListener('compositionend',()=>{composing=false;search.oninput();});
  search.addEventListener('keydown',event => {
    if (composing || event.isComposing) return;
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') { if (choices.length) { event.preventDefault(); activate(activeChoice < 0 ? event.key === 'ArrowDown' ? 0 : choices.length - 1 : activeChoice + (event.key === 'ArrowDown' ? 1 : -1)); } }
    else if (event.key === 'Enter') { event.preventDefault(); event.stopPropagation(); if (!results.hidden && activeChoice >= 0) choose(choices[activeChoice]); }
    else if (event.key === 'Escape' && !results.hidden) { event.preventDefault(); event.stopPropagation(); closeChoices(); }
    else if (event.key === 'Tab') closeChoices();
  });
  searchRetry.onclick = () => { const q = search.value.trim(); if (q.length >= 2) lookup(q,++epoch,currentScope()); };
  document.addEventListener('pointerdown',event => { if (dialog.open && !event.target.closest('.catalogue-choice-field')) closeChoices(); });
  dialog.querySelectorAll('[data-manual-close]').forEach(b => b.onclick = () => { if (!pending) dialog.close(); });
  dialog.addEventListener('cancel', e => { if (!results.hidden) { e.preventDefault(); closeChoices(); } else if (pending) e.preventDefault(); }); dialog.addEventListener('close', () => { fileEpoch++; fileBusy=false; epoch++; optionsEpoch++; optionsLoading = false; clearTimeout(timer); closeChoices(true); searchMessage(); searchRetry.hidden = true; search.removeAttribute('aria-busy'); opener?.focus({preventScroll:true}); });
  window.NextAiManualPackingList = {open(items = [], context = {}) { if (pending) return; opener = context.opener || document.activeElement; epoch++; optionsEpoch++; optionsLoading = false; optionsValid = false; clearOptions(); search.value = ''; selected.clear(); items.forEach(i => selected.set(i.id, i)); requestId = null; error.hidden = true; vendor.value = ''; warehouse.value = ''; resetFile(); closeChoices(true); searchMessage(); searchRetry.hidden = true; search.removeAttribute('aria-busy'); draw(); window.NextAiDialogs?.enhance(dialog); window.NextAiPlatformControls?.enhance(dialog); dialog.showModal(); eligibility(); search.focus(); refresh(); }};
  form.onsubmit = async e => {
    e.preventDefault(); if (pending || optionsLoading || !optionsValid || fileBusy || fileProblem) return; const missingCase=[...form.querySelectorAll('[data-manual-case-size]')].find(input=>input.required&&!input.checkValidity());if(missingCase){missingCase.reportValidity();missingCase.focus();return;}if(!form.reportValidity())return; if (!selected.size) { fail('Choose at least one catalogue product.'); search.focus(); return; }
    requestId ||= crypto.randomUUID(); const csrf = document.getElementById('buy-shipping-csrf') || document.getElementById('receiving-csrf'); const headers = {'Content-Type':'application/json','Accept':'application/json'}; if (csrf) headers[csrf.dataset.header] = csrf.value;
    if([...selected.values()].some(i=>!i.unit||i.quantity==null||i.quantity===''||i.unitNeedsReview||i.caseFactConflict||i.vendorCompatible===false||i.buyingCostKnown===false)){fail('Review the quantities and missing catalogue details before creating.');return;}
    const payload = {requestId, vendorId: vendor.value, warehouseId: warehouse.value, previewToken, lines: [...selected.values()].map(i => ({itemId:i.id, quantity:Number(i.quantity), unit:i.unit, expectedCaseSize:i.unitsPerCase, caseSourcePackagingVersionId:i.caseSourcePackagingVersionId,ownerCaseSize:i.ownerCaseSize ?? null,expectedAccountCaseSize:i.expectedAccountCaseSize ?? i.accountCaseSize ?? null,previewRowNumber:i.previewRowNumber ?? null}))};
    const nextFingerprint = JSON.stringify({...payload,requestId:null}); if (fingerprint !== nextFingerprint) { requestId = crypto.randomUUID(); fingerprint = nextFingerprint; payload.requestId = requestId; }
    pending = true; form.setAttribute('aria-busy','true'); const controls = [...form.elements], disabled = controls.map(c => c.disabled); controls.forEach(c => c.disabled = true);
    try { const data = await json('/app/receiving/manual-packing-list', {method:'POST', headers, body:JSON.stringify(payload)}); const url = new URL(data.redirectUrl, location.origin); if (url.origin !== location.origin || url.pathname !== '/app/receiving/work') throw new Error('Packing list saved. Open Receiving to continue.'); location.assign(url.href); }
    catch (e) { fail(e.message); } finally { pending = false; controls.forEach((c,i) => c.disabled = disabled[i]); eligibility(); form.removeAttribute('aria-busy'); }
  };
})();
