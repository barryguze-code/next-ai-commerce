(() => {
  const dialog = document.getElementById('inventory-case-dialog');
  if (!dialog) return;
  const form = dialog.querySelector('form'), input = form.elements.units, error = form.querySelector('[data-inventory-case-error]');
  const account = () => document.querySelector('#general-task-context')?.dataset.account || '';
  let opener, itemId, originAccount, pending = false;
  document.addEventListener('click', event => {
    const button = event.target.closest('[data-inventory-case-edit]');
    if (!button) return;
    event.preventDefault(); event.stopPropagation();
    if (pending) return;
    opener = button; itemId = button.dataset.item; originAccount = account();
    const value = Number(button.dataset.caseSize);
    input.value = Number.isInteger(value) && value > 0 && value <= 100000 ? String(value) : '';
    form.querySelector('[data-inventory-case-product]').textContent = [button.dataset.product,button.dataset.sku].filter(Boolean).join(' · ');
    error.hidden = true;
    window.NextAiDialogs?.enhance(dialog); window.NextAiPlatformControls?.enhance(dialog);
    dialog.showModal(); input.focus(); input.select();
  }, true);
  dialog.querySelectorAll('[data-inventory-case-close]').forEach(button => button.addEventListener('click', () => { if (!pending) dialog.close(); }));
  dialog.addEventListener('cancel', event => { if (pending) event.preventDefault(); });
  dialog.addEventListener('close', () => opener?.focus({preventScroll:true}));
  form.addEventListener('submit', async event => {
    event.preventDefault(); if (pending || !form.reportValidity()) return;
    if (originAccount !== account()) { error.textContent = 'The selected account changed. Reload before editing this product.'; error.hidden = false; return; }
    const csrf = document.getElementById('buy-shipping-csrf'), data = new URLSearchParams({itemId,units:input.value});
    const headers = {'Content-Type':'application/x-www-form-urlencoded',Accept:'application/json'};
    if (csrf) headers[csrf.dataset.header] = csrf.value;
    const controls = [...form.elements], disabled = controls.map(c => c.disabled);
    pending = true; error.hidden = true; controls.forEach(c => c.disabled = true); form.setAttribute('aria-busy','true');
    try {
      const response = await fetch('/app/inventory/replenishment/case-size?inline=true', {method:'POST',headers,body:data});
      let result; try { result = await response.json(); } catch { throw new Error('The case size could not be confirmed. Refresh before retrying.'); }
      if (!response.ok || response.redirected || !Number.isInteger(Number(result.pack)) || Number(result.pack) !== Number(input.value)) throw new Error(result.message || 'The case size could not be saved. Please review and try again.');
      if (originAccount !== account()) throw new Error('Saved. The selected account changed; reload to see current product details.');
      dialog.close();
      if (window.NextAiInventoryTable?.afterSave) await window.NextAiInventoryTable.afterSave('Account case size saved.');
      else location.reload();
    } catch (failure) { error.textContent = failure.message; error.hidden = false; }
    finally { pending = false; controls.forEach((c,i) => c.disabled = disabled[i]); form.removeAttribute('aria-busy'); }
  });
})();
