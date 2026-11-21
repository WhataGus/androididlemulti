((m) => {
  const textOf = el => String(el.getAttribute('aria-label') || el.getAttribute('title') || el.innerText || el.value || '')
    .trim().replace(/\s+/g, ' ').slice(0, 80);
  let el = null;
  try { el = document.querySelector(m.path); } catch (e) { }
  if (el && textOf(el) !== m.text) el = null;
  if (!el && m.text) {
    let same = [];
    try { same = [...document.querySelectorAll(m.tag)].filter(c => textOf(c) === m.text); } catch (e) { }
    if (same.length === 1) el = same[0];
  }
  if (!el) return false;
  const r = el.getBoundingClientRect();
  const base = { bubbles: true, cancelable: true, composed: true, view: window, button: 0,
                 clientX: r.left + r.width * m.fx, clientY: r.top + r.height * m.fy };
  const pointer = { ...base, pointerId: 1, pointerType: 'mouse', isPrimary: true };
  el.dispatchEvent(new PointerEvent('pointerdown', { ...pointer, buttons: 1 }));
  el.dispatchEvent(new MouseEvent('mousedown', { ...base, buttons: 1 }));
  el.dispatchEvent(new PointerEvent('pointerup', pointer));
  el.dispatchEvent(new MouseEvent('mouseup', base));
  el.click();
  return true;
})
