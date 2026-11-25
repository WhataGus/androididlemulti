// Mini "chrome.*" para extensões do Chrome rodarem no app: storage.local, runtime (mensagens, getURL, getManifest),
// tabs (as 4 contas viram 4 abas), windows e action. Tudo conversa com o app pela ponte AndroidExt.
// Antes deste arquivo, o app define window.__deckCtx = { cid, ext, base, manifest }.
(() => {
  const D = window.__deckCtx;
  if (!D || (window.chrome && window.chrome.__deck)) return;

  const send = (o) => {
    try { window.AndroidExt.postMessage(JSON.stringify(Object.assign({ ext: D.ext }, o))); }
    catch (e) { console.error('[deck-ext] sem ponte com o app', e); }
  };
  let seq = 0;
  const waits = new Map();
  const call = (op, o) => new Promise((res) => { const id = ++seq; waits.set(id, res); send(Object.assign({ op, id }, o)); });
  const event = () => {
    const ls = new Set();
    return {
      addListener: (f) => ls.add(f), removeListener: (f) => ls.delete(f), hasListener: (f) => ls.has(f),
      _ls: ls, _fire: (a) => ls.forEach((f) => { try { f(...a); } catch (e) { console.error(e); } }),
    };
  };
  // Funciona com callback (chrome.x.y(a, cb)) e com promessa (await chrome.x.y(a)).
  const dual = (fn) => (...args) => {
    const cb = typeof args[args.length - 1] === 'function' ? args.pop() : null;
    const p = fn(...args);
    if (cb) { p.then((v) => { try { cb(v); } catch (e) { console.error(e); } }); return undefined; }
    return p;
  };
  const NO_END = 'Could not establish connection. Receiving end does not exist.';
  const withError = (p, cb) => {
    const q = p.then((r) => { if (!r.ok) runtime.lastError = { message: NO_END }; return r.ok ? r.value : undefined; });
    if (cb) { q.then((v) => { try { cb(v); } catch (e) { console.error(e); } runtime.lastError = undefined; }); return undefined; }
    return q.then((v) => { runtime.lastError = undefined; return v; });
  };

  const runtime = {
    id: D.ext, lastError: undefined,
    onMessage: event(), onInstalled: event(), onStartup: event(),
    getURL: (p) => D.base + String(p).replace(/^\/+/, ''),
    getManifest: () => D.manifest,
    sendMessage: (...a) => {
      const cb = typeof a[a.length - 1] === 'function' ? a.pop() : null;
      const msg = a.length > 1 ? a[1] : a[0];
      return withError(call('send', { msg }), cb);
    },
  };

  const area = {
    get: dual((k) => call('sget', { keys: k === undefined ? null : k }).then((r) => r.value)),
    set: dual((o) => call('sset', { items: o }).then(() => undefined)),
    remove: dual((k) => call('sremove', { keys: k }).then(() => undefined)),
    clear: dual(() => call('sclear', {}).then(() => undefined)),
  };
  const storage = { local: area, sync: area, session: area, managed: area, onChanged: event() };

  const glob = (p) => new RegExp('^' + String(p).replace(/[.+?^${}()|[\]\\]/g, '\\$&').replace(/\*/g, '.*') + '$');
  const tabs = {
    query: dual((q) => call('tabquery', {}).then((r) => {
      const pats = q && q.url ? [].concat(q.url).map(glob) : null;
      return (r.value || []).filter((t) => !pats || pats.some((x) => x.test(t.url)));
    })),
    sendMessage: (tabId, msg, ...rest) => {
      const cb = typeof rest[rest.length - 1] === 'function' ? rest.pop() : null;
      return withError(call('tabsend', { tab: tabId, msg }), cb);
    },
    create: dual(() => Promise.resolve({ id: 1 })),
    update: dual(() => Promise.resolve({})),
    get: dual((id) => Promise.resolve({ id })),
    onUpdated: event(), onRemoved: event(),
  };
  const windows = {
    create: dual((o) => call('wincreate', { url: o && o.url }).then((r) => r.value)),
    get: dual((id) => Promise.resolve({ id })),
    getAll: dual(() => Promise.resolve([])),
    update: dual((id) => Promise.resolve({ id })),
    onRemoved: event(),
  };
  const noop = dual(() => Promise.resolve());
  const action = { onClicked: event(), setBadgeText: noop, setBadgeBackgroundColor: noop, setTitle: noop, setIcon: noop };

  const deliver = (m) => {
    let responded = false, isAsync = false;
    const sender = { id: D.ext, url: location.href, tab: m.tab ? { id: m.tab, url: location.href } : undefined };
    const sendResponse = (v) => { if (responded) return; responded = true; send({ op: 'reply', rid: m.rid, responded: true, value: v }); };
    for (const f of [...runtime.onMessage._ls]) {
      try {
        const r = f(m.msg, sender, sendResponse);
        if (r === true) isAsync = true;
        else if (r && typeof r.then === 'function') { isAsync = true; r.then(sendResponse, () => { }); }
      } catch (e) { console.error(e); }
    }
    if (!isAsync && !responded) send({ op: 'reply', rid: m.rid, responded: false });
  };

  const events = { storage, windows, action, tabs };
  window.__deckExt = {
    resp: (r) => { const f = waits.get(r.id); if (f) { waits.delete(r.id); f(r); } },
    deliver,
    fire: (name, args) => { const [a, b] = name.split('.'); const t = events[a]; if (t && t[b]) t[b]._fire(args); },
  };
  window.chrome = Object.assign(window.chrome || {}, { __deck: true, runtime, storage, tabs, windows, action });
})();
