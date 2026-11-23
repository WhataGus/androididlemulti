// Segundo plano: um tom grave quase inaudível (30 Hz, volume baixíssimo) mantém a página "tocando áudio".
// O Chromium não pausa nem reduz os temporizadores de uma página que está tocando som, mesmo com a tela bloqueada.
// Não pede foco de áudio: a música ou o vídeo de outro app continuam tocando normalmente.
(() => {
  if (window.top !== window || window.__deckKeepSet) return;
  let ctx = null;
  const start = () => {
    try {
      const C = window.AudioContext || window.webkitAudioContext;
      ctx = new C();
      const osc = ctx.createOscillator(), gain = ctx.createGain();
      osc.frequency.value = 30; gain.gain.value = 0.004;
      osc.connect(gain); gain.connect(ctx.destination); osc.start();
    } catch (e) { ctx = null; }
  };
  window.__deckKeepSet = on => {
    window.__deckKeepOn = on;
    if (on) { if (!ctx) start(); else ctx.resume().catch(() => { }); }
    else if (ctx) ctx.suspend().catch(() => { });
  };
  window.__deckKeepSet(window.__deckKeepOn !== false);
  setInterval(() => { if (window.__deckKeepOn !== false && ctx && ctx.state !== 'running') ctx.resume().catch(() => { }); }, 5000);
})();
