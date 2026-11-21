// Limite de quadros do jogo (porte do FrameLimitScript do deck): troca o requestAnimationFrame da página de cima
// por um que espera o próximo quadro permitido. O limite é lido a cada pedido em window.__deckFps (0 ou 60+: sem limite).
(() => {
  if (window !== window.top || window.__deckFrameLimit) return;
  window.__deckFrameLimit = true;
  const raf = window.requestAnimationFrame.bind(window), caf = window.cancelAnimationFrame.bind(window);
  const pending = new Map(); let next = 1, due = 0, last = -1;
  const limit = () => { const fps = +window.__deckFps || 0; return fps > 0 && fps < 60 ? fps : 0; };
  const frame = (id, cb) => raf(t => {
    if (!pending.delete(id)) return;
    const fps = limit(); if (fps && t !== last) { last = t; due = performance.now() + 1000 / fps - 8; }
    cb(t);
  });
  window.requestAnimationFrame = cb => {
    const id = next++, entry = {}; pending.set(id, entry);
    const wait = limit() ? due - performance.now() : 0;
    if (wait > 1) entry.timer = setTimeout(() => { if (pending.has(id)) entry.frame = frame(id, cb); }, wait);
    else entry.frame = frame(id, cb);
    return id;
  };
  window.cancelAnimationFrame = id => {
    const entry = pending.get(id); if (!entry) return;
    pending.delete(id); clearTimeout(entry.timer); if (entry.frame) caf(entry.frame);
  };
})();
