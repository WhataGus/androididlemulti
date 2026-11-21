package app.pokeidledeck

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import org.json.JSONObject

/** A janela da recompra de uma conta (porte do RestockWindow.cs): pokebola, revives, poções, ouro mínimo e o registro. */
class RestockDialog(private val ctx: Context, private val prefs: DeckPrefs, private val account: AccountView) {
    private val index = account.index
    private val ui = Handler(Looper.getMainLooper())
    private val cfg = prefs.restock(index)

    // Ids do catálogo do jogo (iguais ao Restock.cs do deck do Windows).
    private val balls = listOf(1 to "Poke Ball", 2 to "Great Ball", 3 to "Super Ball", 4 to "Ultra Ball")
    private val potions = listOf(
        0 to "Melhor custo-benefício", 200 to "Small Potion", 201 to "Great Potion", 202 to "Ultra Potion",
        203 to "Hyper Potion", 204 to "Ultimate Potion", 70070 to "Golden Potion"
    )

    private class RuleRow(val on: CheckBox, val choice: Spinner?, val buy: EditText, val below: EditText)

    private lateinit var status: TextView
    private val poll = object : Runnable {
        override fun run() {
            account.readRestock { o -> status.text = describe(o) }
            ui.postDelayed(this, 2000)
        }
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun number(value: Long): EditText = EditText(ctx).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(value.toString())
        setTextColor(Color.WHITE)
        minEms = 5
    }

    private fun label(text: String) = TextView(ctx).apply {
        this.text = text
        setTextColor(Color.LTGRAY)
        textSize = 12f
        setPadding(0, dp(8), 0, 0)
    }

    private fun section(parent: LinearLayout, title: String, key: String, options: List<Pair<Int, String>>?): RuleRow {
        val rule = cfg.optJSONObject(key) ?: JSONObject()
        parent.addView(TextView(ctx).apply {
            text = title
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(0, dp(16), 0, 0)
        })
        val on = CheckBox(ctx).apply { text = "Ligada"; isChecked = rule.optBoolean("on", true); setTextColor(Color.WHITE) }
        parent.addView(on)
        var spinner: Spinner? = null
        if (options != null) {
            spinner = Spinner(ctx)
            spinner.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, options.map { it.second })
            val id = rule.optInt("id", options[0].first)
            spinner.setSelection(options.indexOfFirst { it.first == id }.coerceAtLeast(0))
            parent.addView(spinner)
        }
        val buy = number(rule.optLong("buy", 0))
        val below = number(rule.optLong("below", 0))
        parent.addView(label("Comprar (o lote)")); parent.addView(buy)
        parent.addView(label("Quando tiver menos de")); parent.addView(below)
        return RuleRow(on, spinner, buy, below)
    }

    fun show() {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }

        val master = CheckBox(ctx).apply {
            text = "Recompra ligada"
            isChecked = cfg.optBoolean("on")
            setTextColor(Color.WHITE)
            textSize = 16f
        }
        col.addView(master)
        col.addView(TextView(ctx).apply {
            text = "Gasta ouro de verdade. Confira os valores e comece por uma conta só."
            setTextColor(Color.parseColor("#e0b341"))
            textSize = 12f
        })

        val ballRow = section(col, "Pokebola", "balls", balls)
        val reviveRow = section(col, "Revives (compra sempre o mais barato)", "revives", null)
        val potionRow = section(col, "Poções", "potions", potions)

        col.addView(label("Ouro mínimo (nunca compra a ponto de ficar abaixo disto)"))
        val floor = number(cfg.optLong("goldFloor", 10000)); col.addView(floor)
        val first = CheckBox(ctx).apply {
            text = "Pôr a poção escolhida em 1º na fila do \"Usar Poções\""
            isChecked = cfg.optBoolean("potionFirst", true)
            setTextColor(Color.WHITE)
        }
        col.addView(first)

        status = TextView(ctx).apply {
            setTextColor(Color.LTGRAY)
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(0, dp(16), 0, 0)
        }
        col.addView(status)

        fun read(row: RuleRow, options: List<Pair<Int, String>>?): JSONObject = JSONObject()
            .put("on", row.on.isChecked)
            .put("id", if (options != null && row.choice != null) options[row.choice.selectedItemPosition].first else 0)
            .put("buy", row.buy.text.toString().toLongOrNull()?.coerceIn(0, 10_000_000) ?: 0)
            .put("below", row.below.text.toString().toLongOrNull()?.coerceIn(0, 10_000_000) ?: 0)

        val dialog = AlertDialog.Builder(ctx)
            .setTitle("Recompra · ${prefs.name(index)}")
            .setView(ScrollView(ctx).apply { addView(col) })
            .setPositiveButton("Salvar") { _, _ ->
                val out = JSONObject()
                    .put("on", master.isChecked)
                    .put("balls", read(ballRow, balls))
                    .put("revives", read(reviveRow, null))
                    .put("potions", read(potionRow, potions))
                    .put("potionFirst", first.isChecked)
                    .put("goldFloor", floor.text.toString().toLongOrNull()?.coerceAtLeast(0) ?: 0)
                prefs.setRestock(index, out)
                account.pushRestock()
            }
            .setNegativeButton("Fechar", null)
            .create()
        dialog.setOnDismissListener { ui.removeCallbacks(poll) }
        dialog.show()
        ui.post(poll)
    }

    /** O estoque, o ouro e as últimas linhas do registro, do jeito que a página conta. */
    private fun describe(o: JSONObject?): String {
        if (o == null) return "Sem conexão com o jogo nesta conta (entre na conta e espere carregar)."
        val sb = StringBuilder()
        sb.append(if (o.optBoolean("connected")) "Jogo conectado" else "Esperando o jogo conectar")
        if (o.optBoolean("paused")) sb.append(" · em pausa")
        if (!o.isNull("nick")) sb.append(" · ").append(o.optString("nick"))
        sb.append('\n')
        if (o.has("gold")) sb.append("Ouro: ").append(Math.round(o.optDouble("gold"))).append('\n')
        listOf("balls" to "Bolas", "revives" to "Revives", "potions" to "Poções").forEach { (k, name) ->
            val arr = o.optJSONArray(k) ?: return@forEach
            val parts = (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { it.optDouble("have") > 0 }
                .joinToString(", ") { "${it.optString("name")} ${Math.round(it.optDouble("have"))}" }
            sb.append(name).append(": ").append(parts.ifEmpty { "nenhum" }).append('\n')
        }
        val log = o.optJSONArray("log")
        if (log != null && log.length() > 0) {
            sb.append("\nRegistro:\n")
            for (i in maxOf(0, log.length() - 8) until log.length()) sb.append(log.getString(i)).append('\n')
        }
        return sb.toString().trimEnd()
    }
}
