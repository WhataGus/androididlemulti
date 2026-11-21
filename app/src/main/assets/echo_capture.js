// Eco (porte do Echo.cs): cada clique de verdade vira uma mensagem para o app. Os cliques que o próprio app
// repete não são "de verdade" (isTrusted falso), então não voltam em eco.
(() => {
  if (window.top !== window || window.__deckEcho || !window.AndroidDeck) return;
  window.__deckEcho = true;
  const textOf = el => String(el.getAttribute('aria-label') || el.getAttribute('title') || el.innerText || el.value || '')
    .trim().replace(/\s+/g, ' ').slice(0, 80);
  const clickable = 'button, a, input, select, textarea, label, summary, [role=button], [role=tab], [role=menuitem], [role=option], [onclick], [tabindex]';
  const pathOf = el => {
    const parts = [];
    for (; el && el !== document.body && el.parentElement; el = el.parentElement) {
      const same = [...el.parentElement.children].filter(c => c.tagName === el.tagName);
      parts.unshift(el.tagName.toLowerCase() + (same.length > 1 ? ':nth-of-type(' + (same.indexOf(el) + 1) + ')' : ''));
    }
    return parts.length ? 'body > ' + parts.join(' > ') : 'body';
  };
  addEventListener('click', e => {
    if (!e.isTrusted || !(e.target instanceof Element)) return;
    const el = e.target.closest(clickable) || e.target;
    const r = el.getBoundingClientRect();
    window.AndroidDeck.postMessage(JSON.stringify({
      eco: 'clique', path: pathOf(el), tag: el.tagName.toLowerCase(), text: textOf(el),
      fx: r.width ? (e.clientX - r.left) / r.width : 0.5, fy: r.height ? (e.clientY - r.top) / r.height : 0.5,
    }));
  }, true);
})();
