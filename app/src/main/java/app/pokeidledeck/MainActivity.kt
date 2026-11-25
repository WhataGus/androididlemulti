package app.pokeidledeck

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.Spinner
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import org.json.JSONObject

class MainActivity : Activity(), DeckHost {
    override lateinit var prefs: DeckPrefs
    override lateinit var extensions: ExtensionStore
    override lateinit var runtime: ExtRuntime
    private val touched = LongArray(ACCOUNTS) { it.toLong() }
    private lateinit var panelBtn: Button
    private var extDialog: ExtensionsDialog? = null
    private val PICK_ZIP = 77
    private lateinit var grid: DeckGrid
    private val accounts = mutableListOf<AccountView>()
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var ultraBtn: Button
    private lateinit var echoBtn: Button
    private lateinit var widthBtn: Button
    private lateinit var fpsBtn: Button
    private lateinit var screenBtn: Button
    private lateinit var bgBtn: Button
    private lateinit var picker: Spinner
    private var pickerBusy = false

    // De 20 em 20 s: o ULTRA volta sozinho (o jogo só aceita depois de entrar na conta) e o carrinho acompanha a recompra.
    private val tick = object : Runnable {
        override fun run() {
            if (prefs.ultra) accounts.forEach { if (prefs.enabled(it.index)) it.setUltra(true) }
            accounts.forEach { if (prefs.enabled(it.index)) it.readRestock { } }
            ui.postDelayed(this, 20_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = DeckPrefs(this)
        extensions = ExtensionStore(this)
        runtime = ExtRuntime(this, extensions) {
            accounts.map {
                TabInfo(it.index + 1, it.currentUrl(), if (grid.expanded == it.index) System.currentTimeMillis() else touched[it.index])
            }
        }
        Scripts.init(this)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#14161c"))
        }
        // No modo 1x1: troca a conta em foco sem voltar para a grade.
        picker = Spinner(this).apply {
            visibility = View.GONE
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    if (!pickerBusy && grid.expanded >= 0 && pos != grid.expanded) {
                        grid.expanded = pos
                        accounts.forEach { it.applyViewport() }
                        refreshBar()
                    }
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        bar.addView(picker)
        ultraBtn = barButton("⚡ ULTRA") { setUltra(!prefs.ultra) }
        echoBtn = barButton("⇄ Eco") { prefs.echo = !prefs.echo; refreshBar() }
        widthBtn = barButton("") { }
        fpsBtn = barButton("") { cycleFps() }
        screenBtn = barButton("☀ Tela") { prefs.keepScreen = !prefs.keepScreen; applyScreen(); refreshBar() }
        bar.addView(ultraBtn)
        bar.addView(echoBtn)
        bar.addView(barButton("−") { changeWidth(-100) })
        bar.addView(widthBtn)
        bar.addView(barButton("+") { changeWidth(100) })
        bar.addView(fpsBtn)
        bar.addView(screenBtn)
        bgBtn = barButton("♪ Fundo") { prefs.background = !prefs.background; accounts.forEach { it.applyFps() }; refreshBar() }
        bar.addView(bgBtn)
        bar.addView(barButton("Atualizar") { Updater(this).check() })
        panelBtn = barButton("Painel") { runtime.fireAction() }
        bar.addView(panelBtn)
        bar.addView(barButton("Extensões") {
            ExtensionsDialog(this, extensions, onPickZip = {
                startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_ZIP
                )
            }) {
                runtime.sync()
                accounts.forEach { it.start() }
                refreshBar()
            }.also { extDialog = it }.show()
        })
        root.addView(
            HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(bar) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
        )

        grid = DeckGrid(this)
        for (i in 0 until ACCOUNTS) {
            val v = AccountView(this, i, this)
            accounts += v
            grid.addView(v)
        }
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        refreshBar()
        applyScreen()
        askNotificationPermission()
        askBatteryExemption()
        startService(Intent(this, KeepAliveService::class.java))
        runtime.sync()
        accounts.forEach { it.start() }
        ui.postDelayed(tick, 20_000)
    }

    override fun onDestroy() {
        ui.removeCallbacks(tick)
        accounts.forEach { it.destroyWeb() }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != PICK_ZIP || resultCode != RESULT_OK) return
        Thread {
            val b = runCatching { contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
            ui.post {
                b.onSuccess { extDialog?.installBytes(it) }
                    .onFailure { android.widget.Toast.makeText(this, "Não consegui ler o arquivo.", android.widget.Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (grid.expanded >= 0) toggleExpand(grid.expanded) else moveTaskToBack(true)
    }

    // ---------------------------------------------------------------- DeckHost

    override fun viewportWidth(): Int = if (grid.expanded >= 0) 0 else prefs.gridWidth

    override fun toggleExpand(i: Int) {
        if (grid.expanded >= 0) touched[grid.expanded] = System.currentTimeMillis()
        grid.expanded = if (grid.expanded == i) -1 else i
        accounts.forEach { it.applyViewport() }
        refreshBar()
    }

    override fun openRestock(i: Int) {
        RestockDialog(this, prefs, accounts[i]).show()
    }

    /** Um clique numa conta se repete nas outras. Os campos são relidos um a um: a página não escolhe o script. */
    override fun onEcho(from: Int, json: String) {
        if (!prefs.echo) return
        val clean = try {
            val o = JSONObject(json)
            if (o.optString("eco") != "clique") return
            JSONObject()
                .put("path", o.getString("path").take(2000))
                .put("tag", o.getString("tag").take(40))
                .put("text", o.getString("text").take(80))
                .put("fx", o.getDouble("fx").coerceIn(0.0, 1.0))
                .put("fy", o.getDouble("fy").coerceIn(0.0, 1.0))
                .toString()
        } catch (e: Exception) {
            return
        }
        accounts.forEach { if (it.index != from && prefs.enabled(it.index)) it.replay(clean) }
    }

    // ---------------------------------------------------------------- barra de cima

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun barButton(text: String, onClick: () -> Unit) =
        Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            this.text = text
            textSize = 13f
            minWidth = 0
            minimumWidth = 0
            setTextColor(Color.WHITE)
            setOnClickListener { onClick() }
        }

    private fun refreshBar() {
        val on = Color.parseColor("#ff9f1c")
        ultraBtn.setTextColor(if (prefs.ultra) on else Color.WHITE)
        ultraBtn.text = if (prefs.ultra) "⚡ ULTRA ligado" else "⚡ ULTRA"
        echoBtn.setTextColor(if (prefs.echo) on else Color.WHITE)
        echoBtn.text = if (prefs.echo) "⇄ Eco ligado" else "⇄ Eco"
        panelBtn.visibility = if (extensions.chromeExtension()
                ?.let { extensions.manifest(it)?.has("action") } == true
        ) View.VISIBLE else View.GONE
        pickerBusy = true
        picker.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, (0 until ACCOUNTS).map { prefs.name(it) }
        )
        if (grid.expanded >= 0) picker.setSelection(grid.expanded, false)
        picker.visibility = if (grid.expanded >= 0) View.VISIBLE else View.GONE
        picker.post { pickerBusy = false }
        widthBtn.text = "Largura ${prefs.gridWidth}"
        widthBtn.alpha = if (grid.expanded >= 0) 0.4f else 1f
        fpsBtn.text = if (prefs.gameFps >= 60) "FPS livre" else "FPS ${prefs.gameFps}"
        screenBtn.setTextColor(if (prefs.keepScreen) on else Color.WHITE)
        bgBtn.setTextColor(if (prefs.background) on else Color.WHITE)
    }

    private fun setUltra(on: Boolean) {
        prefs.ultra = on
        accounts.forEach { if (prefs.enabled(it.index)) it.setUltra(on) }
        refreshBar()
    }

    private fun changeWidth(delta: Int) {
        prefs.gridWidth = (prefs.gridWidth + delta).coerceIn(500, 1600)
        accounts.forEach { it.applyViewport() }
        refreshBar()
    }

    private fun cycleFps() {
        prefs.gameFps = when (prefs.gameFps) {
            60 -> 30
            30 -> 15
            15 -> 10
            else -> 60
        }
        accounts.forEach { it.applyFps() }
        refreshBar()
    }

    private fun applyScreen() {
        if (prefs.keepScreen) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Pede, uma vez, para o Android não restringir o app em segundo plano. */
    private fun askBatteryExemption() {
        val pm = getSystemService(PowerManager::class.java)
        if (prefs.askedBattery || pm.isIgnoringBatteryOptimizations(packageName)) return
        prefs.askedBattery = true
        AlertDialog.Builder(this)
            .setTitle("Rodar em segundo plano")
            .setMessage("Para o app continuar com a tela bloqueada, permita que ele fique sem restrição de bateria. Na próxima tela, toque em Permitir.")
            .setPositiveButton("Continuar") { _, _ ->
                runCatching {
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                    )
                }
            }
            .setNegativeButton("Agora não", null)
            .show()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }
}
