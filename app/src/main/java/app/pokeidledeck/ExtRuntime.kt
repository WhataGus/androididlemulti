package app.pokeidledeck

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

const val ASSET_ORIGIN = "https://appassets.androidplatform.net"

class TabInfo(val id: Int, val url: String, val last: Long)

/**
 * O "navegador" das extensões que usam chrome.*: guarda o chrome.storage, leva as mensagens entre as páginas do jogo,
 * o processo em segundo plano (background.js, num WebView escondido) e a página da extensão (o painel), que abre numa janela.
 * As 4 contas fazem o papel de 4 abas. Só uma extensão que usa chrome.* por vez.
 */
class ExtRuntime(
    private val act: Activity,
    private val store: ExtensionStore,
    private val tabsProvider: () -> List<TabInfo>
) {
    private val ui = Handler(Looper.getMainLooper())
    private val views = HashMap<String, WebView>()
    private val data = HashMap<String, JSONObject>()
    private var bg: WebView? = null
    private var page: Dialog? = null
    private var activeExt: String? = null

    private class Pending(val from: String, val id: Int, var left: Int, var done: Boolean = false)
    private val pending = HashMap<Int, Pending>()
    private var rid = 0

    private val loader = WebViewAssetLoader.Builder()
        .addPathHandler("/ext/") { path -> serve(path) }
        .build()

    // ------------------------------------------------------------------ arquivos da extensão (https://appassets…/ext/<id>/…)

    private fun serve(path: String): WebResourceResponse? {
        val id = path.substringBefore('/')
        val rel = path.substringAfter('/', "")
        if (!Regex("[a-p]{32}").matches(id)) return null
        if (rel == "__bg.html") {
            val m = store.manifest(id) ?: return null
            val sw = m.optJSONObject("background")?.optString("service_worker").orEmpty()
            val type = if (m.optJSONObject("background")?.optString("type") == "module") " type=\"module\"" else ""
            val html = "<!doctype html><meta charset=\"utf-8\"><script$type src=\"$sw\"></script>"
            return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(html.toByteArray()))
        }
        val base = File(store.dir(id)).canonicalFile
        val f = File(base, rel).canonicalFile
        if (!f.path.startsWith(base.path + File.separator) || !f.isFile) return null
        val ext = f.extension.lowercase()
        val mime = when (ext) {
            "js", "mjs" -> "text/javascript"
            "json" -> "application/json"
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "svg" -> "image/svg+xml"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
        return WebResourceResponse(mime, if (mime.startsWith("text/") || ext == "json") "utf-8" else null, f.inputStream())
    }

    private fun client() = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            loader.shouldInterceptRequest(request.url)
    }

    // ------------------------------------------------------------------ contextos

    /** Liga a ponte AndroidExt a um WebView. Chamar antes de carregar a página. */
    fun attach(wv: WebView, cid: String, origins: Set<String>) {
        views[cid] = wv
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(wv, "AndroidExt", origins) { _, message, _, _, _ ->
                val d = message.data
                if (d != null) runCatching { handle(cid, JSONObject(d)) }
            }
        }
    }

    fun detach(cid: String) {
        views.remove(cid)
    }

    /** Liga o processo em segundo plano da extensão ativa (ou desliga se não houver). */
    fun sync() {
        val want = store.chromeExtension()
        if (want == activeExt && (want == null || bg != null)) return
        stopBackground()
        activeExt = want
        if (want != null && store.manifest(want)?.has("background") == true) startBackground(want)
    }

    private fun stopBackground() {
        views.remove("bg")
        bg?.let { it.stopLoading(); it.destroy() }
        bg = null
        page?.dismiss()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newWeb(cid: String, ext: String): WebView {
        val wv = WebView(act)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.webViewClient = client()
        attach(wv, cid, setOf(ASSET_ORIGIN))
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(wv, Scripts.chromeCtx(cid, ext, store.manifest(ext)) + Scripts.chromeShim, setOf(ASSET_ORIGIN))
        }
        return wv
    }

    private fun startBackground(ext: String) {
        val wv = newWeb("bg", ext)
        bg = wv
        wv.loadUrl("$ASSET_ORIGIN/ext/$ext/__bg.html")
    }

    /** O clique no botão da extensão (o ícone na barra do Chrome). */
    fun fireAction() {
        val ext = activeExt ?: return
        js("bg", "window.__deckExt&&window.__deckExt.fire('action.onClicked',[{id:1,url:''}])")
        if (bg == null) {
            val popup = store.manifest(ext)?.optJSONObject("action")?.optString("default_popup").orEmpty()
            if (popup.isNotEmpty()) openPage(ext, "$ASSET_ORIGIN/ext/$ext/$popup")
        }
    }

    private fun openPage(ext: String, url: String): Boolean {
        if (!url.startsWith("$ASSET_ORIGIN/ext/$ext/")) return false
        if (page?.isShowing == true) return true
        val d = Dialog(act, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        val close = Button(act).apply { text = "Fechar" }
        col.addView(close, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val wv = newWeb("page", ext)
        col.addView(wv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        d.setContentView(col)
        close.setOnClickListener { d.dismiss() }
        d.setOnDismissListener {
            views.remove("page")
            wv.stopLoading()
            wv.destroy()
            page = null
            js("bg", "window.__deckExt&&window.__deckExt.fire('windows.onRemoved',[1])")
        }
        page = d
        d.show()
        wv.loadUrl(url)
        return true
    }

    // ------------------------------------------------------------------ mensagens

    private fun js(cid: String, code: String) {
        views[cid]?.evaluateJavascript(code, null)
    }

    private fun respond(cid: String, id: Int, ok: Boolean, value: Any?) {
        val r = JSONObject().put("id", id).put("ok", ok).put("value", value ?: JSONObject.NULL)
        js(cid, "window.__deckExt&&window.__deckExt.resp($r)")
    }

    private fun handle(cid: String, d: JSONObject) {
        val ext = d.optString("ext")
        val id = d.optInt("id")
        when (d.optString("op")) {
            "sget" -> respond(cid, id, true, sget(ext, d.opt("keys")))
            "sset" -> { sset(ext, d.optJSONObject("items") ?: JSONObject()); respond(cid, id, true, null) }
            "sremove" -> { sremove(ext, d.opt("keys")); respond(cid, id, true, null) }
            "sclear" -> { sremove(ext, null); respond(cid, id, true, null) }
            "send" -> {
                val targets = when {
                    cid.startsWith("acct") -> listOf("bg", "page")
                    cid == "page" -> listOf("bg")
                    else -> listOf("page")
                }
                route(cid, id, d.opt("msg"), targets, tabOf(cid))
            }
            "tabsend" -> route(cid, id, d.opt("msg"), listOf("acct${d.optInt("tab") - 1}"), null)
            "tabquery" -> {
                val arr = JSONArray()
                tabsProvider().forEach {
                    arr.put(
                        JSONObject().put("id", it.id).put("url", it.url).put("active", false)
                            .put("windowId", 1).put("lastAccessed", it.last)
                    )
                }
                respond(cid, id, true, arr)
            }
            "wincreate" -> {
                val opened = openPage(ext, d.optString("url"))
                respond(cid, id, opened, JSONObject().put("id", 1))
            }
            "reply" -> reply(d)
        }
    }

    private fun tabOf(cid: String): Int? = if (cid.startsWith("acct")) cid.removePrefix("acct").toIntOrNull()?.plus(1) else null

    private fun route(from: String, id: Int, msg: Any?, targets: List<String>, tab: Int?) {
        val ts = targets.filter { it != from && views.containsKey(it) }
        if (ts.isEmpty()) {
            respond(from, id, false, null)
            return
        }
        val r = ++rid
        pending[r] = Pending(from, id, ts.size)
        val payload = JSONObject().put("rid", r).put("msg", msg ?: JSONObject.NULL).put("tab", tab ?: JSONObject.NULL)
        ts.forEach { js(it, "window.__deckExt&&window.__deckExt.deliver($payload)") }
        // Não deixa a chamada pendurada para sempre.
        ui.postDelayed({ pending.remove(r)?.let { if (!it.done) respond(it.from, it.id, false, null) } }, 30_000)
    }

    private fun reply(d: JSONObject) {
        val r = d.optInt("rid")
        val p = pending[r] ?: return
        if (d.optBoolean("responded") && !p.done) {
            p.done = true
            pending.remove(r)
            respond(p.from, p.id, true, d.opt("value"))
        } else {
            p.left--
            if (p.left <= 0 && !p.done) {
                pending.remove(r)
                respond(p.from, p.id, false, null)
            }
        }
    }

    // ------------------------------------------------------------------ chrome.storage.local (um arquivo por extensão)

    private fun file(ext: String) = File(File(act.filesDir, "extdata").apply { mkdirs() }, "$ext.json")

    private fun kv(ext: String): JSONObject = data.getOrPut(ext) {
        runCatching { JSONObject(file(ext).readText()) }.getOrDefault(JSONObject())
    }

    private fun save(ext: String) {
        runCatching { file(ext).writeText(kv(ext).toString()) }
    }

    private fun sget(ext: String, keys: Any?): JSONObject {
        val s = kv(ext)
        val out = JSONObject()
        when (keys) {
            null, JSONObject.NULL -> s.keys().forEach { out.put(it, s.get(it)) }
            is String -> if (s.has(keys)) out.put(keys, s.get(keys))
            is JSONArray -> for (i in 0 until keys.length()) {
                val k = keys.getString(i)
                if (s.has(k)) out.put(k, s.get(k))
            }
            is JSONObject -> keys.keys().forEach { k -> out.put(k, if (s.has(k)) s.get(k) else keys.get(k)) }
        }
        return out
    }

    private fun sset(ext: String, items: JSONObject) {
        val s = kv(ext)
        val changes = JSONObject()
        items.keys().forEach { k ->
            val ch = JSONObject()
            if (s.has(k)) ch.put("oldValue", s.get(k))
            ch.put("newValue", items.get(k))
            changes.put(k, ch)
            s.put(k, items.get(k))
        }
        save(ext)
        broadcast(changes)
    }

    private fun sremove(ext: String, keys: Any?) {
        val s = kv(ext)
        val list = when (keys) {
            is String -> listOf(keys)
            is JSONArray -> (0 until keys.length()).map { keys.getString(it) }
            else -> s.keys().asSequence().toList()
        }
        val changes = JSONObject()
        list.forEach { k ->
            if (s.has(k)) {
                changes.put(k, JSONObject().put("oldValue", s.get(k)))
                s.remove(k)
            }
        }
        save(ext)
        broadcast(changes)
    }

    private fun broadcast(changes: JSONObject) {
        if (changes.length() == 0) return
        views.values.forEach {
            it.evaluateJavascript("window.__deckExt&&window.__deckExt.fire('storage.onChanged',[$changes,'local'])", null)
        }
    }
}
