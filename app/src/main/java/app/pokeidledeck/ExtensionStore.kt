package app.pokeidledeck

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

class ExtScript(val js: String, val atStart: Boolean)
class ExtBundle(
    val id: String,
    val css: List<String>,
    val scripts: List<ExtScript>,
    val needsChrome: Boolean,
    val manifest: JSONObject
)
class ExtInfo(val id: String, val name: String, val version: String, val enabled: Boolean, val notes: String)

/**
 * Extensões do Chrome que só têm "content scripts" (scripts que rodam dentro da página do jogo).
 * O app baixa a extensão da loja do Google no seu celular, guarda no armazenamento do app e injeta os
 * scripts em cada conta. Nada da extensão fica neste repositório.
 *
 * Não funcionam aqui: extensões que dependem de processo em segundo plano, popup ou das APIs chrome.*.
 */
class ExtensionStore(ctx: Context) {
    private val root = File(ctx.filesDir, "ext")
    private val sp = ctx.getSharedPreferences("deck-ext", Context.MODE_PRIVATE)
    private val ui = Handler(Looper.getMainLooper())
    private var cache: List<ExtBundle>? = null

    private fun ids(): Set<String> = HashSet(sp.getStringSet("ids", emptySet()) ?: emptySet())

    fun parseId(text: String): String? =
        Regex("[a-p]{32}").findAll(text.trim().lowercase()).lastOrNull()?.value

    fun list(): List<ExtInfo> = ids().sorted().map {
        ExtInfo(
            it,
            sp.getString("name_$it", it) ?: it,
            sp.getString("ver_$it", "") ?: "",
            sp.getBoolean("on_$it", false),
            sp.getString("notes_$it", "") ?: ""
        )
    }

    fun setEnabled(id: String, on: Boolean) {
        sp.edit().putBoolean("on_$id", on).apply()
        cache = null
    }

    fun remove(id: String) {
        File(root, id).deleteRecursively()
        val e = sp.edit()
        e.putStringSet("ids", ids() - id)
        listOf("name_", "ver_", "notes_", "on_").forEach { e.remove(it + id) }
        e.apply()
        cache = null
    }

    /** Baixa e guarda (desligada); o resultado volta na thread principal. */
    fun install(text: String, done: (Result<ExtInfo>) -> Unit) {
        val id = parseId(text)
        if (id == null) {
            done(Result.failure(IllegalArgumentException("Não achei o ID (32 letras) nesse texto.")))
            return
        }
        Thread {
            val r = runCatching { installBlocking(id) }
            ui.post { done(r) }
        }.start()
    }

    private fun installBlocking(id: String): ExtInfo {
        val bytes = download(id)
        val tmp = File(root, "$id.tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        try {
            unzip(bytes, zipStart(bytes), tmp)
            val m = JSONObject(File(tmp, "manifest.json").readText())
            val scripts = m.optJSONArray("content_scripts")
            val targets = (0 until (scripts?.length() ?: 0)).count { matchesGame(scripts!!.getJSONObject(it)) }
            require(targets > 0) { "Essa extensão não é para o pokeidle.io." }
            val notes = mutableListOf<String>()
            if (m.has("background")) notes += "usa processo em segundo plano e APIs do Chrome (suporte experimental; só uma extensão assim por vez)"
            if (m.has("action") || m.has("browser_action")) notes += "tem um botão na barra do Chrome (aparece como botão Painel)"
            val perms = m.optJSONArray("permissions")?.toString() ?: ""
            if (perms.contains("storage")) notes += "usa chrome.storage (suporte experimental)"
            val rawName = m.optString("name", id)
            val name = if (rawName.startsWith("__MSG_")) id else rawName
            val dest = File(root, id)
            dest.deleteRecursively()
            require(tmp.renameTo(dest)) { "Não consegui guardar a extensão." }
            val version = m.optString("version", "")
            sp.edit()
                .putStringSet("ids", ids() + id)
                .putString("name_$id", name)
                .putString("ver_$id", version)
                .putString("notes_$id", notes.joinToString("; "))
                .putBoolean("on_$id", false)
                .apply()
            cache = null
            return ExtInfo(id, name, version, false, notes.joinToString("; "))
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun download(id: String): ByteArray {
        val url = URL(
            "https://clients2.google.com/service/update2/crx?response=redirect&prodversion=131.0.0.0" +
                "&acceptformat=crx2,crx3&x=id%3D$id%26installsource%3Dondemand%26uc"
        )
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.instanceFollowRedirects = true
        check(c.responseCode == 200) { "A loja respondeu ${c.responseCode}. Confira o ID." }
        val out = c.inputStream.use { it.readBytes() }
        require(out.size < 40_000_000) { "Arquivo grande demais." }
        return out
    }

    /** Onde o zip começa dentro do .crx. */
    private fun zipStart(b: ByteArray): Int {
        require(b.size > 16 && String(b, 0, 4, Charsets.US_ASCII) == "Cr24") {
            "A loja não devolveu uma extensão. Confira o ID."
        }
        fun le(o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or
            ((b[o + 2].toInt() and 255) shl 16) or ((b[o + 3].toInt() and 255) shl 24)
        return when (le(4)) {
            3 -> 12 + le(8)
            2 -> 16 + le(8) + le(12)
            else -> error("Formato de .crx desconhecido.")
        }
    }

    private fun unzip(b: ByteArray, from: Int, dest: File) {
        val base = dest.canonicalFile
        var total = 0L
        ZipInputStream(ByteArrayInputStream(b, from, b.size - from)).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (!e.isDirectory && !e.name.startsWith("_metadata/")) {
                    val f = File(base, e.name).canonicalFile
                    require(f.path.startsWith(base.path + File.separator)) { "Arquivo inválido na extensão." }
                    f.parentFile?.mkdirs()
                    f.outputStream().use { out -> total += z.copyTo(out) }
                    require(total < 60_000_000) { "Extensão grande demais." }
                }
                z.closeEntry()
                e = z.nextEntry
            }
        }
    }

    private fun matchesGame(cs: JSONObject): Boolean {
        val m = cs.optJSONArray("matches") ?: return false
        return (0 until m.length()).any { m.getString(it).contains("pokeidle.io") }
    }

    private fun read(dir: File, rel: String): String? {
        val base = dir.canonicalFile
        val f = File(base, rel).canonicalFile
        if (!f.path.startsWith(base.path + File.separator) || !f.isFile) return null
        return f.readText()
    }

    fun dir(id: String): String = File(root, id).path

    fun manifest(id: String): JSONObject? =
        runCatching { JSONObject(File(File(root, id), "manifest.json").readText()) }.getOrNull()

    /** A extensão ligada que usa chrome.* (só uma por vez). */
    fun chromeExtension(): String? = bundles().firstOrNull { it.needsChrome }?.id

    /** Os scripts e estilos das extensões ligadas, na ordem do manifest (só os que miram o pokeidle.io). */
    fun bundles(): List<ExtBundle> {
        cache?.let { return it }
        val out = mutableListOf<ExtBundle>()
        for (info in list()) {
            if (!info.enabled) continue
            val dir = File(root, info.id)
            val m = runCatching { JSONObject(File(dir, "manifest.json").readText()) }.getOrNull() ?: continue
            val arr = m.optJSONArray("content_scripts") ?: continue
            val css = mutableListOf<String>()
            val js = mutableListOf<ExtScript>()
            for (i in 0 until arr.length()) {
                val cs = arr.getJSONObject(i)
                if (!matchesGame(cs)) continue
                val atStart = cs.optString("run_at", "document_idle") == "document_start"
                val cssFiles = cs.optJSONArray("css")
                for (k in 0 until (cssFiles?.length() ?: 0)) read(dir, cssFiles!!.getString(k))?.let { css += it }
                val jsFiles = cs.optJSONArray("js")
                for (k in 0 until (jsFiles?.length() ?: 0)) read(dir, jsFiles!!.getString(k))?.let { js += ExtScript(it, atStart) }
            }
            val usesChrome = m.has("background") ||
                js.any { Regex("\\bchrome\\.(storage|runtime|tabs|windows|action)").containsMatchIn(it.js) }
            out += ExtBundle(info.id, css, js, usesChrome, m)
        }
        cache = out
        return out
    }
}
