package app.pokeidledeck

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.Menu
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

interface DeckHost {
    val prefs: DeckPrefs
    val extensions: ExtensionStore
    val runtime: ExtRuntime

    /** Largura de desenho do jogo agora (0 = a do aparelho). */
    fun viewportWidth(): Int
    fun onEcho(from: Int, json: String)
    fun toggleExpand(i: Int)
    fun openRestock(i: Int)
}

/**
 * Uma conta: um cabeçalho fino e a página do jogo. Cada conta tem um perfil próprio do WebView
 * (cookies, login e armazenamento separados), como as 4 janelas do deck do Windows.
 */
class AccountView(ctx: Context, val index: Int, private val host: DeckHost) : LinearLayout(ctx) {
    private val prefs get() = host.prefs
    private val ui = Handler(Looper.getMainLooper())
    private val profileName = "conta${index + 1}"

    private var web: WebView? = null
    private var profile: Profile? = null
    private val handlers = mutableListOf<ScriptHandler>()
    private var fpsHandler: ScriptHandler? = null
    private val fallbackScripts = mutableListOf<String>()
    private val idleScripts = mutableListOf<String>()

    private val holder = FrameLayout(ctx)
    private val note = TextView(ctx)
    private val title = TextView(ctx)
    private val state = TextView(ctx)
    private val cart: Button

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun headerButton(text: String, onClick: () -> Unit) =
        Button(ctx(), null, android.R.attr.borderlessButtonStyle).apply {
            this.text = text
            textSize = 15f
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(8), 0, dp(8), 0)
            setTextColor(Color.WHITE)
            setOnClickListener { onClick() }
        }

    private fun ctx(): Context = context

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.BLACK)

        val header = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#1b1e26"))
        }
        title.apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            setSingleLine()
            setPadding(dp(8), 0, dp(4), 0)
            setOnClickListener { showMenu() }
        }
        state.apply {
            textSize = 11f
            setTextColor(Color.parseColor("#e0b341"))
            setSingleLine()
        }
        cart = headerButton("🛒") { host.openRestock(index) }
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(state, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        header.addView(cart, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)))
        header.addView(headerButton("⟳") { reload(clean = false) }, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)))
        header.addView(headerButton("⛶") { host.toggleExpand(index) }, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)))
        header.addView(headerButton("OFF") { setPower(!prefs.enabled(index)) }, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)))

        note.apply {
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            textSize = 13f
            setPadding(dp(16), dp(16), dp(16), dp(16))
            visibility = GONE
        }
        holder.addView(note, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))
        addView(holder, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        refreshTitle()
    }

    private fun refreshTitle() {
        title.text = prefs.name(index)
        title.alpha = if (prefs.enabled(index)) 1f else 0.5f
    }

    // ---------------------------------------------------------------- ciclo de vida

    fun currentUrl(): String = web?.url ?: ""

    fun start() {
        refreshTitle()
        if (!prefs.enabled(index)) {
            destroyWeb()
            showNote("Conta desligada. Toque em OFF para ligar.")
            return
        }
        buildWeb()?.loadUrl(GAME_URL)
    }

    fun setPower(on: Boolean) {
        prefs.setEnabled(index, on)
        start()
    }

    private fun showNote(text: String?) {
        note.text = text ?: ""
        note.visibility = if (text == null) GONE else VISIBLE
    }

    fun destroyWeb() {
        handlers.forEach { runCatching { it.remove() } }
        handlers.clear()
        runCatching { fpsHandler?.remove() }
        fpsHandler = null
        fallbackScripts.clear()
        idleScripts.clear()
        host.runtime.detach("acct$index")
        web?.let {
            holder.removeView(it)
            it.stopLoading()
            it.destroy()
        }
        web = null
    }

    private fun addStartScript(wv: WebView, js: String) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            handlers += WebViewCompat.addDocumentStartJavaScript(wv, js, GAME_ORIGINS)
        } else {
            fallbackScripts += js // plano B: injeta quando a página começa (menos confiável)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWeb(): WebView? {
        destroyWeb()
        val isolated = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        if (!isolated && index > 0) {
            showNote(
                "O WebView deste aparelho não separa os logins das contas (precisa do Android System WebView 110 ou mais novo). " +
                    "Atualize o \"Android System WebView\" e o Chrome na Play Store. Só a conta 1 funciona por enquanto."
            )
            return null
        }

        val wv = WebView(context)
        if (isolated) {
            // Precisa vir antes de qualquer carregamento: cada conta vira um navegador à parte.
            profile = ProfileStore.getInstance().getOrCreateProfile(profileName)
            WebViewCompat.setProfile(wv, profileName)
        }

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        runCatching { profile?.cookieManager?.setAcceptThirdPartyCookies(wv, true) }
        wv.setBackgroundColor(Color.BLACK)
        // Mantém a página com prioridade mesmo quando o app não está na frente.
        wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)

        // Scripts do deck: o eco, a recompra e o limite de quadros rodam antes do jogo nascer.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(wv, "AndroidDeck", GAME_ORIGINS) { _, message, _, isMainFrame, _ ->
                val data = message.data
                if (isMainFrame && data != null) host.onEcho(index, data)
            }
            addStartScript(wv, Scripts.echoCapture)
        }
        addStartScript(wv, Scripts.recompra)
        addStartScript(wv, Scripts.frameLimit)
        addStartScript(wv, Scripts.keepAlive)

        // Extensões instaladas: estilos e scripts de página, na ordem do manifest de cada uma.
        var shimmed = false
        for (b in host.extensions.bundles()) {
            if (b.needsChrome) {
                if (shimmed) continue // só uma extensão com chrome.* por vez
                shimmed = true
                host.runtime.attach(wv, "acct$index", GAME_ORIGINS)
                addStartScript(wv, Scripts.chromeCtx("acct$index", b.id, b.manifest) + Scripts.chromeShim)
            }
            b.css.forEach { addStartScript(wv, Scripts.css(it)) }
            b.scripts.forEach { if (it.atStart) addStartScript(wv, it.js) else idleScripts += it.js }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                state.text = "carregando…"
                fallbackScripts.forEach { view.evaluateJavascript(it, null) }
                view.evaluateJavascript(settingsJs(), null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                state.text = ""
                idleScripts.forEach { view.evaluateJavascript(it, null) }
                applyViewport()
                pushRestock()
                if (prefs.ultra) setUltra(true)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                state.text = "sem conexão"
                ui.postDelayed({ if (web === view && prefs.enabled(index)) view.reload() }, 30_000)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                // O processo da página caiu (pouca memória, por exemplo): recria a conta.
                ui.post { if (prefs.enabled(index)) start() }
                return true
            }
        }

        holder.addView(wv, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        web = wv
        showNote(null)
        applyFps()
        return wv
    }

    // ---------------------------------------------------------------- ações

    fun reload(clean: Boolean) {
        val w = web ?: return
        if (clean) w.clearCache(true)
        w.reload()
    }

    /** Apaga o login e tudo o que o jogo guardou nesta conta; abre na tela de entrada. */
    private fun wipe() {
        val w = web ?: return
        runCatching {
            profile?.cookieManager?.removeAllCookies(null)
            profile?.cookieManager?.flush()
            profile?.webStorage?.deleteAllData()
        }
        w.clearCache(true)
        w.loadUrl(GAME_URL)
    }

    fun applyViewport() {
        web?.evaluateJavascript(Scripts.viewport(host.viewportWidth()), null)
    }

    private fun settingsJs() = "window.__deckFps = ${prefs.gameFps}; window.__deckKeepOn = ${prefs.background};"

    fun applyFps() {
        val w = web ?: return
        val js = settingsJs()
        w.evaluateJavascript(js + "; window.__deckKeepSet && window.__deckKeepSet(" + prefs.background + ");", null)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching { fpsHandler?.remove() }
            fpsHandler = WebViewCompat.addDocumentStartJavaScript(w, js, GAME_ORIGINS)
        }
    }

    fun setUltra(on: Boolean) {
        web?.evaluateJavascript(Scripts.ULTRA_SET + "(" + on + ")", null)
    }

    /** Repete um clique de outra conta (já conferido pelo MainActivity). */
    fun replay(sanitizedJson: String) {
        web?.evaluateJavascript(Scripts.echoReplay + "(" + sanitizedJson + ")", null)
    }

    // ---------------------------------------------------------------- recompra

    fun pushRestock() {
        web?.evaluateJavascript(Scripts.restockConfigure(prefs.restock(index).toString()), null)
    }

    /** O estoque, o ouro e o registro da recompra; null se a página ainda não é o jogo. */
    fun readRestock(cb: (JSONObject?) -> Unit) {
        val w = web ?: return cb(null)
        w.evaluateJavascript(Scripts.RESTOCK_SUMMARY) { r ->
            val o = try {
                if (r != null && r.startsWith("{")) JSONObject(r) else null
            } catch (e: Exception) {
                null
            }
            if (o != null && !o.optBoolean("configured")) pushRestock()
            updateCart(o)
            cb(o)
        }
    }

    private fun updateCart(o: JSONObject?) {
        val on = prefs.restock(index).optBoolean("on")
        cart.setTextColor(
            when {
                !on -> Color.GRAY
                o?.optBoolean("connected") == true && !o.optBoolean("paused") -> Color.parseColor("#4cc26a")
                else -> Color.parseColor("#e0b341")
            }
        )
    }

    // ---------------------------------------------------------------- menu da conta

    private fun showMenu() {
        val m = PopupMenu(context, title)
        m.menu.add(Menu.NONE, 1, 1, "Renomear…")
        m.menu.add(Menu.NONE, 2, 2, "Recarregar limpo (apaga o cache)")
        m.menu.add(Menu.NONE, 3, 3, "Apagar os dados da conta (entrar de novo)…")
        m.menu.add(Menu.NONE, 4, 4, if (prefs.enabled(index)) "Desligar a conta" else "Ligar a conta")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> rename()
                2 -> reload(clean = true)
                3 -> confirmWipe()
                4 -> setPower(!prefs.enabled(index))
            }
            true
        }
        m.show()
    }

    private fun rename() {
        val input = EditText(context).apply { setText(prefs.name(index)); setSelectAllOnFocus(true) }
        AlertDialog.Builder(context)
            .setTitle("Nome da conta")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                prefs.setName(index, input.text.toString())
                refreshTitle()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmWipe() {
        AlertDialog.Builder(context)
            .setTitle("Apagar os dados de ${prefs.name(index)}?")
            .setMessage("Sai do jogo e apaga o login, o cache e tudo o que o site guardou nesta conta. A recompra e o nome ficam.")
            .setPositiveButton("Apagar") { _, _ -> wipe() }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
