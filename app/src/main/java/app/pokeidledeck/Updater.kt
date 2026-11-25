package app.pokeidledeck

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização pelo próprio app: olha a última versão publicada no GitHub (Releases), baixa o APK e abre o instalador.
 * Precisa que o repositório seja público. Como a assinatura é sempre a mesma, instala por cima sem apagar os logins.
 */
class Updater(private val act: Activity) {
    private val ui = Handler(Looper.getMainLooper())
    private val api = "https://api.github.com/repos/WhataGus/androididlemulti/releases/latest"

    private class Release(val build: Long, val url: String)

    private fun currentBuild(): Long =
        act.packageManager.getPackageInfo(act.packageName, 0).longVersionCode

    fun check() {
        toast("Procurando atualização…")
        Thread {
            val r = runCatching { latest() }
            ui.post {
                r.onSuccess { rel ->
                    when {
                        rel == null -> toast("Ainda não há versão publicada.")
                        rel.build <= currentBuild() -> toast("Você já está na versão mais nova (build ${currentBuild()}).")
                        else -> confirm(rel)
                    }
                }.onFailure {
                    toast("Não consegui checar: ${it.message}. O repositório precisa ser público para o botão funcionar.")
                }
            }
        }.start()
    }

    private fun latest(): Release? {
        val c = URL(api).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        check(c.responseCode == 200) { "GitHub respondeu ${c.responseCode}" }
        val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        val tag = j.optString("tag_name")
        val build = Regex("\\d+").find(tag)?.value?.toLongOrNull() ?: return null
        val assets = j.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name").endsWith(".apk")) return Release(build, a.getString("browser_download_url"))
        }
        return null
    }

    private fun confirm(rel: Release) {
        AlertDialog.Builder(act)
            .setTitle("Atualização disponível")
            .setMessage("Build ${rel.build} (a sua é a ${currentBuild()}). Baixar e instalar? Os logins ficam.")
            .setPositiveButton("Baixar") { _, _ -> download(rel) }
            .setNegativeButton("Depois", null)
            .show()
    }

    private fun download(rel: Release) {
        toast("Baixando…")
        Thread {
            val r = runCatching {
                val dir = File(act.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                val f = File(dir, "PokeIdleDeck.apk")
                val c = URL(rel.url).openConnection() as HttpURLConnection
                c.connectTimeout = 20_000
                c.readTimeout = 60_000
                c.instanceFollowRedirects = true
                check(c.responseCode == 200) { "download respondeu ${c.responseCode}" }
                c.inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                f
            }
            ui.post { r.onSuccess { install(it) }.onFailure { toast("Falhou: ${it.message}") } }
        }.start()
    }

    private fun install(f: File) {
        if (!act.packageManager.canRequestPackageInstalls()) {
            toast("Permita instalar apps deste app e toque em Atualizar de novo.")
            act.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${act.packageName}"))
            )
            return
        }
        val uri = FileProvider.getUriForFile(act, "${act.packageName}.fileprovider", f)
        act.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun toast(t: String) = android.widget.Toast.makeText(act, t, android.widget.Toast.LENGTH_LONG).show()
}
