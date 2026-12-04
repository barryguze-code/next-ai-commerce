(() => {
  let scheduled = false, observer, disposed = false;
  function place() {
    scheduled = false;
    if (disposed) return;
    document.querySelectorAll('[data-warehouse-filter]').forEach(control => {
      const select = control.querySelector('select');
      if (!select) return;
      const count = [...select.options].filter(option => option.value && !option.disabled && option.dataset.warehouseStatus !== 'INACTIVE').length;
      const card = control.closest('.data-card,.table-widget-surface');
      const host = [...(card?.querySelectorAll('[data-column-control]') || [])].find(node => node.dataset.columnControl === control.dataset.warehouseTable);
      if (!host) return;
      const filters = host.querySelector(':scope > .table-generic-filter-control');
      if (filters && (control.parentElement !== host || control.nextElementSibling !== filters)) host.insertBefore(control, filters);
      else if (!filters && control.parentElement !== host) host.prepend(control);
      control.hidden = count === 1;
    });
  }
  const schedule = () => { if (!scheduled) { scheduled = true; queueMicrotask(place); } };
  const start = () => { disposed = false; observer?.disconnect(); place(); observer = new MutationObserver(schedule); observer.observe(document.body,{childList:true,subtree:true,attributes:true,attributeFilter:['data-warehouse-status']}); };
  window.addEventListener('pagehide',()=>{disposed=true;observer?.disconnect();});
  window.addEventListener('pageshow',event=>{if(event.persisted)start();});
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded',start,{once:true}); else start();
})();
