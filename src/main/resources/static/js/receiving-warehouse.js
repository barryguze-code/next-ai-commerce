(() => {
  const form = document.querySelector('[data-receiving-warehouse-form]');
  if (!form) return;
  let pending = false, requestId, fingerprint;
  form.addEventListener('submit', async event => {
    event.preventDefault(); if (pending || !form.reportValidity()) return;
    const state = window.receivingWork, error = form.querySelector('[data-warehouse-error]'), csrf = document.getElementById('receiving-csrf');
    const warehouseId = form.elements.warehouseId.value;
    const expectedBindings = Object.fromEntries((state.warehouseBindings || []).map(b => [b.documentId, b.warehouseId || null]));
    const nextFingerprint = JSON.stringify({warehouseId,expectedBindings,documents:state.documents.map(d=>d.id)}); if (fingerprint !== nextFingerprint) { requestId = crypto.randomUUID(); fingerprint = nextFingerprint; }
    const payload = {requestId, documents: state.documents.map(d => d.id), warehouseId, expectedBindings};
    pending = true; const controls = [...form.elements], disabled = controls.map(c => c.disabled); controls.forEach(c => c.disabled = true); error.hidden = true;
    try {
      const response = await fetch('/app/receiving/work/warehouse', {method:'POST', headers:{'Content-Type':'application/json',Accept:'application/json',[csrf.dataset.header]:csrf.value}, body:JSON.stringify(payload)});
      const result = await response.json(); if (!response.ok) throw new Error(result.message || 'Could not select the receiving warehouse.');
      const url = new URL(location.href); url.searchParams.set('warehouseId', warehouseId); location.assign(url.href);
    } catch (e) { error.textContent = e.message; error.hidden = false; }
    finally { pending = false; controls.forEach((c,i) => c.disabled = disabled[i]); }
  });
})();
