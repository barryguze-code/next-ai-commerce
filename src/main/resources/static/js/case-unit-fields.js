(() => {
  if (window.NextAiCaseUnitFields) return;
  function field(parent, product, label, rules = {}) {
    const wrap = document.createElement('label'); wrap.className = 'case-unit-label'; wrap.textContent = label;
    const input = document.createElement('input'); input.className = 'case-unit-input'; input.dataset.caseUnit = label.toLowerCase(); input.type = 'number'; input.inputMode = label === 'Cases' ? 'decimal' : 'numeric';
    input.min = String(rules.min ?? 0); input.step = rules.step || (label === 'Cases' ? 'any' : '1');
    if (rules.max != null) input.max = String(rules.max); else if (label === 'Each') input.max = '100000000';
    if (rules.required) input.required = true;
    if (rules.name) input.name = rules.name;
    input.setAttribute('aria-label',label + ' for ' + product); wrap.append(input); parent.append(wrap); return input;
  }
  window.NextAiCaseUnitFields = {field};
})();
