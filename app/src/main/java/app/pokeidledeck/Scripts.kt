package app.pokeidledeck

import android.content.Context

/** Os scripts que rodam dentro da página do jogo (a maioria vem do deck do Windows, sem mudança). */
object Scripts {
    lateinit var recompra: String
    lateinit var echoCapture: String
    lateinit var echoReplay: String
    lateinit var frameLimit: String
    lateinit var keepAlive: String
    lateinit var chromeShim: String

    fun init(ctx: Context) {
        fun asset(name: String) = ctx.assets.open(name).bufferedReader().use { it.readText() }
        recompra = asset("recompra.js")
        echoCapture = asset("echo_capture.js")
        echoReplay = asset("echo_replay.js")
        frameLimit = asset("frame_limit.js")
        keepAlive = asset("keep_alive.js")
        chromeShim = asset("chrome_shim.js")
    }

    // Modo ULTRA Economia do próprio jogo (igual ao AccountPane.cs do deck do Windows).
    const val ULTRA_SET =
        "(on => { const ultra = () => document.documentElement.classList.contains('modo-ultra');" +
            " if (!on) { document.querySelector('#ultra-sair')?.click(); localStorage.setItem('cfg-ultra', '0'); return !ultra(); }" +
            " if (ultra()) return true;" +
            " const app = document.querySelector('#app');" +
            " if (!app || app.classList.contains('hidden') || localStorage.getItem('cfg-ultra') === '1') { localStorage.setItem('cfg-ultra', '1'); return true; }" +
            " document.querySelector('#btn-config')?.click(); document.querySelector('#cfg-ultra')?.click(); return ultra(); })"

    const val RESTOCK_SUMMARY = "window.__deckRecompra ? window.__deckRecompra.summary() : null"

    fun restockConfigure(json: String) =
        "window.__deckRecompra ? window.__deckRecompra.configure($json) : false"

    /** Antes do chrome_shim.js: diz ao shim quem é a extensão e onde estão os arquivos dela. */
    fun chromeCtx(cid: String, ext: String, manifest: org.json.JSONObject?): String =
        "window.__deckCtx = " + org.json.JSONObject().put("cid", cid).put("ext", ext)
            .put("base", "$ASSET_ORIGIN/ext/$ext/").put("manifest", manifest ?: org.json.JSONObject()).toString() + ";\n"

    /** Estilo de uma extensão. A folha construída por script não é barrada pela CSP da página. */
    fun css(text: String): String {
        val q = org.json.JSONObject.quote(text)
        return "(() => { try { const css = $q;" +
            " if (typeof CSSStyleSheet === 'function' && document.adoptedStyleSheets !== undefined) {" +
            " const s = new CSSStyleSheet(); s.replaceSync(css); document.adoptedStyleSheets = [...document.adoptedStyleSheets, s]; }" +
            " else { const st = document.createElement('style'); st.textContent = css; (document.head || document.documentElement).appendChild(st); }" +
            " } catch (e) { } })();"
    }

    /** Muda a largura com que o jogo se desenha (0 = a largura do aparelho). */
    fun viewport(width: Int): String {
        val content = if (width > 0) "width=$width" else "width=device-width, initial-scale=1"
        return "(() => { let m = document.querySelector('meta[name=viewport]');" +
            " if (!m) { m = document.createElement('meta'); m.name = 'viewport'; document.head.appendChild(m); }" +
            " m.content = '$content'; })()"
    }
}
