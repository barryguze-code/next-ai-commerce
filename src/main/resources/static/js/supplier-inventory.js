(() => {
  'use strict';
  const dialog = document.getElementById('supplier-inventory-dialog');
  const history = document.getElementById('supplier-history-dialog');
  if (!dialog || !history || window.NextAiSupplierInventory) return;
  const configForm = document.getElementById('supplier-config-form');
  const uploadForm = document.getElementById('supplier-upload-form');
  const field = name => configForm.elements.namedItem(name);
  const find = selector => dialog.querySelector(selector);
  let current = null, opener = null, historyOpener = null;
  let sequence = 0, historySequence = 0, busy = false, uploading = false;
  const base = '/app/supplier-inventory';
  const text = value => value == null || value === '' ? '—' : String(value);
  const label = value => value == null ? '—' : String(value).toLowerCase().replaceAll('_', ' ').replace(/^./, c => c.toUpperCase());
  const date = value => {
    const instant = new Date(value);
    return value && Number.isFinite(instant.getTime()) ? instant.toLocaleString(undefined, {month:'2-digit', day:'2-digit', year:'2-digit', hour:'numeric', minute:'2-digit'}) : '—';
  };
  const origin = () => ({originAccount:dialog.dataset.originAccount || '', originStore:dialog.dataset.originStore || ''});
  function message(value, error = false) {
    const node = find('[data-supplier-feedback]');
    if(uploading)uploadForm.append(node);else if(!current)configForm.before(node);
    node.textContent = value || ''; node.hidden = !value;
    node.classList.toggle('error', error); node.classList.toggle('notice', Boolean(value));
  }
  function checkScope(data) {
    const scope = data?.scope;
    if (scope && (String(scope.account) !== origin().originAccount || String(scope.store) !== origin().originStore))
      throw Error('The workspace changed. Close this window and reopen Virtual Inventory Config.');
  }
  async function request(path, options = {}) {
    const csrf = document.querySelector('[data-supplier-csrf]');
    const headers = {Accept:'application/json', ...(options.headers || {})};
    if (options.method && options.method !== 'GET') {
      if (!csrf?.value || !csrf.dataset.header) throw Error('Refresh this page before making changes.');
      headers[csrf.dataset.header] = csrf.value;
    }
    let response;
    try { response = await fetch(base + path, {...options, headers, credentials:'same-origin', cache:'no-store'}); }
    catch (_) { throw Error(path === '/upload' ? 'Upload could not be completed. Check its status before retrying.' : 'Could not connect. Try again when the application is available.'); }
    if (response.redirected || response.status === 401) throw Error('Your session changed. Refresh and sign in again.');
    let data;
    try { data = await response.json(); } catch (_) { throw Error('The request could not be completed. Refresh and check its status before retrying.'); }
    if (!response.ok) throw Error(data.detail || data.message || data.error || 'The request could not be completed.');
    checkScope(data); return data;
  }
  function post(path, data) {
    return request(path, {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({...origin(), ...data})});
  }
  function controls() {
    dialog.querySelectorAll('[data-supplier-close]').forEach(node => { node.disabled = busy; });
    const editable = Boolean(current && dialog.dataset.canEdit !== 'false' && current.scope?.canEdit !== false);
    field('shippingTemplate').disabled = busy || !editable;
    field('enabled').disabled = busy || !editable;
    find('[data-supplier-save]').disabled = busy || !editable || !current?.shippingTemplate || Boolean(current?.setupError);
    find('[data-supplier-fields]').disabled = busy || !editable || !current?.shippingTemplate;
    find('[data-supplier-upload]').textContent=uploading?'Uploading…':'Upload inventory';
    uploadForm.querySelectorAll('input,button').forEach(node => { node.disabled = busy || !editable || !current?.shippingTemplate || Boolean(current?.setupError) || (current?.config ? field('enabled').checked === Boolean(current.config.paused) : !field('enabled').checked); });
    find('[data-supplier-zero]').disabled = busy || !editable || !current?.config?.id;
    find('[data-supplier-resume]').disabled = busy || !editable || !current?.config?.id;
    find('[data-supplier-history]').disabled = busy || !current?.config?.id;
  }
  function row(target, values) {
    const tr = document.createElement('tr');
    for (const value of values) { const td = document.createElement('td'); td.textContent = text(value); tr.append(td); }
    target.append(tr);
  }
  function refreshTables() { window.NextAiTableWidget?.refresh(); window.NextAiPlatformControls?.enhance(dialog); }
  function render(data) {
    current = data; checkScope(data);
    find('[data-supplier-fields]').hidden = false;
    const config = data.config || {};
    field('enabled').checked = Boolean(data.config) && !config.paused;
    const template = field('shippingTemplate'); template.replaceChildren(new Option('Choose shipping template', ''));
    for (const entry of data.shippingTemplates || []) template.add(new Option(entry.name + ' · ' + entry.skuCount + ' verified FBM SKUs', entry.name));
    template.value = data.shippingTemplate || ''; 
    find('[data-supplier-identity]').textContent = [data.scope?.accountName || 'Selected account', data.scope?.storeName || 'Selected Amazon store'].join(' · ');
    const mode = data.mode === 'LIVE' ? 'Live' : data.mode === 'DRY_RUN' ? 'Simulated' : 'Publication status unavailable';
    find('[data-supplier-mode]').textContent = mode + (config.paused ? ' · Paused' : '');
    const saved = data.lastSnapshot;
    find('[data-supplier-snapshot]').hidden = !saved;
    find('[data-supplier-snapshot]').textContent = saved ? (saved.timeBasis === 'UPLOAD_RECEIPT' ? 'Uploaded ' + date(saved.uploadedAt) + ' · Supplier stock time not recorded' : 'Supplier stock as of ' + date(saved.observedAt)) : '';
    const summary=data.publicationSummary;if(saved&&summary){find('[data-supplier-snapshot]').textContent+=' · Latest requests: '+text(summary.queued)+' queued · '+text(summary.confirmed)+' confirmed · '+text(summary.review)+' need review';find('[data-supplier-snapshot]').title='Latest request per configured SKU. Confirmation applies to the last requested target; orders can reduce Amazon quantity afterward.';}
    if(saved){const node=find('[data-supplier-snapshot]');node.title=node.textContent+' · Confirmation applies to the last requested target; orders can reduce Amazon quantity afterward.';node.setAttribute('aria-label',node.title);node.textContent='Last upload '+date(saved.uploadedAt || saved.observedAt)+' · Accepted';}
    const latest = find('[data-supplier-latest-import]'), imported = data.latestImport;
    latest.hidden = !imported || imported.state === 'ACCEPTED';
    latest.textContent = imported ? 'Latest import · ' + label(imported.state) + (imported.errors?.length ? ' · ' + imported.errors.join('; ') : '') : '';
    for (const name of ['threshold','fixedQuantity']) field(name).value = config[name] == null ? '' : String(config[name]);
    find('[data-supplier-import-section]').hidden = false;
    find('[data-supplier-config-actions]').hidden = !config.id;
    find('[data-supplier-resume]').hidden = !config.paused;
    find('[data-supplier-action-scope]').textContent = [data.scope?.accountName || 'Selected account', data.scope?.storeName || 'Selected store', data.shippingTemplate || config.shippingTemplate, (data.members || []).length + ' configured SKUs'].filter(Boolean).join(' · ');

    if (data.setupError) message(data.setupError, true);
    controls(); refreshTables();
  }
  async function load(shippingTemplate, token) {
    const query = new URLSearchParams({...origin(), ...(shippingTemplate !== undefined ? {shippingTemplate} : {})});
    const result = await request('/config?' + query);
    if (sequence !== token || !dialog.open) return;
    render(result);
  }
  async function open(trigger) {
    if (busy) return;
    const token = ++sequence;
    opener = trigger; current = null; busy = false;
    configForm.reset(); uploadForm.reset();
    find('[data-supplier-fields]').hidden = false;
    find('[data-supplier-import-section]').hidden = false;
    find('[data-supplier-config-actions]').hidden = true;
    find('[data-supplier-latest-import]').hidden = true;
    find('[data-supplier-snapshot]').textContent = '';
    find('[data-supplier-mode]').textContent = '';
    find('[data-supplier-identity]').textContent = 'Selected Amazon store';
    message('Loading Virtual Inventory Config…'); controls();
    window.NextAiDialogs?.enhance(dialog);
    if (!dialog.open) dialog.showModal();
    try { await load(undefined, token); if (token === sequence) message(current?.setupError || '', Boolean(current?.setupError)); }
    catch (error) { if (token === sequence && dialog.open) message(error.message, true); }
  }
  async function action(operation, success) {
    if (busy || !current) return;
    const token = sequence; busy = true; controls(); message('Working…');
    try {
      await operation();
      if (token !== sequence || !dialog.open) return;
      const selected = current.shippingTemplate;
      await load(selected, token);
      if (token === sequence && dialog.open) message(success);
    } catch (error) { if (token === sequence && dialog.open) message(error.message, true); }
    finally { if (token === sequence) { busy = false; controls(); } }
  }
  field('enabled').addEventListener('change', controls);
  configForm.addEventListener('submit', event => {
    event.preventDefault();if(busy || !current?.shippingTemplate || find('[data-supplier-save]').disabled || !configForm.reportValidity())return;
    const data={shippingTemplate:current.shippingTemplate,threshold:field('threshold').value,maskedQuantity:field('fixedQuantity').value,expectedConfigId:current.config?.id || null,expectedRevision:current.config?.revision || 0,enabled:field('enabled').checked};
    action(()=>post('/config',data),'Configuration saved. Quantity updates follow the saved pause state; turning on does not refill quantities.');
  });
  uploadForm.addEventListener('submit', async event => {
    event.preventDefault();
    if (find('[data-supplier-upload]').disabled || busy || !current?.shippingTemplate || !configForm.reportValidity() || !uploadForm.reportValidity()) return;
    const file = uploadForm.elements.file.files[0];
    if (!file || !/\.xlsx$/i.test(file.name) || file.size > 10 * 1024 * 1024 || !file.size) { message('Choose a nonempty XLSX export up to 10 MB.', true); return; }
    const threshold=field('threshold').value, maskedQuantity=field('fixedQuantity').value;
    if (!/^\d+$/.test(threshold) || !/^\d+$/.test(maskedQuantity) || BigInt(maskedQuantity)<1n || BigInt(maskedQuantity)>2147483647n) { message('Enter a whole-number minimum stock and positive Masked qty.',true); return; }
    const body = new FormData(); body.append('shippingTemplate',current.shippingTemplate);body.append('threshold',threshold);body.append('maskedQuantity',maskedQuantity);body.append('file',file);
    for (const [name,value] of Object.entries(origin())) body.append(name,value);
    const token = sequence; uploading = true; busy = true; controls(); message('Uploading inventory…');
    try {
      const result = await request('/upload', {method:'POST', body});
      if (token !== sequence || !dialog.open) return;
      await load(current.shippingTemplate, token);
      if (token !== sequence || !dialog.open) return;
      message('Uploaded ' + text(result.rowCount) + ' vendor inventory rows · '+(result.simulated === false ? text(result.queuedSkuCount)+' updates queued.' : 'Simulated'));
    } catch (error) { if (token === sequence && dialog.open) message(error.message, true); }
    finally { if (token === sequence) { uploading = false; busy = false; controls(); } }
  });
  for (const kind of ['zero','resume']) find('[data-supplier-' + kind + ']').addEventListener('click', () => {
    if (!current?.config?.id) return;
    action(() => post('/configs/' + encodeURIComponent(current.config.id) + '/' + kind, {}), kind === 'zero' ? 'Zero targets recorded and publishing paused.' : 'Publishing resumed. No quantity refill was requested.');
  });
  function close() { if (busy) return; sequence++; current = null; busy = false; dialog.close(); if (opener?.isConnected) opener.focus(); }
  dialog.querySelectorAll('[data-supplier-close]').forEach(button => button.addEventListener('click', close));
  dialog.addEventListener('cancel', event => { event.preventDefault(); close(); });
  async function showHistory(path, trigger) {
    const token = ++historySequence; historyOpener = trigger;
    history.querySelector('[data-supplier-history-context]').textContent = '';
    history.querySelector('[data-supplier-history-summary]').textContent = '';
    const feedback = history.querySelector('[data-supplier-history-feedback]'); feedback.hidden = false; feedback.textContent = 'Loading supplier history…';
    const events = history.querySelector('[data-supplier-history-events]'); events.replaceChildren();
    window.NextAiDialogs?.enhance(history);
    if (!history.open) history.showModal();
    try {
      const data = await request(path);
      if (token !== historySequence || !history.open) return;
      history.querySelector('[data-supplier-history-context]').textContent = typeof data.context === 'string' ? data.context : (data.context?.title || data.context?.sku || 'Supplier activity');
      const summary = data.summary;
      if (summary) history.querySelector('[data-supplier-history-summary]').textContent = 'Waiting ' + text(summary.waiting) + ' · Received and held ' + text(summary.receivedAllocated) + ' · Remaining ' + text(summary.remaining) + ' ' + text(summary.unit);
      for (const item of data.events || []) row(events, [date(item.at), label(item.kind), item.order, item.quantity, item.source]);
      feedback.hidden = Boolean(data.events?.length); feedback.textContent = 'No supplier activity recorded.';
      refreshTables();
    } catch (error) { if (token === historySequence && history.open) { feedback.hidden = false; feedback.textContent = error.message; } }
  }
  function closeHistory() { historySequence++; history.close(); if (historyOpener?.isConnected) historyOpener.focus(); }
  history.querySelectorAll('[data-supplier-history-close]').forEach(button => button.addEventListener('click', closeHistory));
  history.addEventListener('cancel', event => { event.preventDefault(); closeHistory(); });
  find('[data-supplier-history]').addEventListener('click', event => { if (current?.config?.id) showHistory('/history?configId=' + encodeURIComponent(current.config.id), event.currentTarget); });
  field('shippingTemplate').addEventListener('change', async () => {
    if (busy) return;
    const selected = field('shippingTemplate').value, token = ++sequence;
    current = null;
    for (const selector of ['[data-supplier-config-actions]','[data-supplier-latest-import]']) find(selector).hidden = true;
    for (const selector of ['[data-supplier-mode]','[data-supplier-snapshot]','[data-supplier-latest-import]','[data-supplier-action-scope]']) find(selector).textContent = '';
    busy = true; controls(); message('Loading shipping template…');
    try { await load(selected, token); if (token === sequence) message(current?.setupError || '', Boolean(current?.setupError)); }
    catch (error) { if (token === sequence) message(error.message, true); }
    finally { if (token === sequence) { busy = false; controls(); } }
  });
  document.addEventListener('click', event => { const trigger = event.target.closest('[data-open-supplier-inventory]'); if (trigger) { event.preventDefault(); open(trigger); } });
  window.NextAiSupplierInventory = {open, orderHistory(trigger) {
    const id = trigger?.dataset?.itemId || trigger?.dataset?.orderItemId;
    if (id) return showHistory('/orders/' + encodeURIComponent(id) + '/history', trigger);
  }};
})();
