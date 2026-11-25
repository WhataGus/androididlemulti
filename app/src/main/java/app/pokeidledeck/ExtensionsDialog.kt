package app.pokeidledeck

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** A janela das extensões: instalar pelo link ou ID da Chrome Web Store, ligar, desligar e remover. */
class ExtensionsDialog(
    private val ctx: Context,
    private val store: ExtensionStore,
    private val onPickZip: () -> Unit,
    private val onChanged: () -> Unit
) {
    private var changed = false
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var input: EditText

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private fun text(t: String, size: Float, color: Int) = TextView(ctx).apply {
        text = t
        textSize = size
        setTextColor(color)
    }

    fun show() {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        col.addView(text(
            "Extensões do Chrome que só mexem na página do jogo funcionam aqui. Elas rodam dentro de todas as suas contas, " +
                "com acesso total à página: instale só o que você confia.",
            12f, Color.parseColor("#e0b341")
        ))
        list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, dp(8)) }
        col.addView(list)

        input = EditText(ctx).apply {
            hint = "Link da Chrome Web Store ou ID"
            setSingleLine()
            setTextColor(Color.WHITE)
        }
        col.addView(input)
        col.addView(Button(ctx).apply {
            text = "Instalar"
            setOnClickListener { install() }
        })
        col.addView(Button(ctx).apply {
            text = "Instalar de um arquivo .zip"
            setOnClickListener { onPickZip() }
        })
        col.addView(Button(ctx).apply {
            text = "Preencher com o /hunt for PokeIdle"
            setOnClickListener { input.setText("mhnplloljgchpfpcpbhmcokmnefodjnh") }
        })
        status = text("", 12f, Color.LTGRAY)
        col.addView(status)

        refresh()
        AlertDialog.Builder(ctx)
            .setTitle("Extensões")
            .setView(ScrollView(ctx).apply { addView(col) })
            .setPositiveButton("Fechar", null)
            .create()
            .also { d -> d.setOnDismissListener { if (changed) onChanged() } }
            .show()
    }

    private fun refresh() {
        list.removeAllViews()
        val items = store.list()
        if (items.isEmpty()) list.addView(text("Nenhuma extensão instalada.", 13f, Color.LTGRAY))
        for (info in items) {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
            row.addView(CheckBox(ctx).apply {
                text = info.name + if (info.version.isNotEmpty()) "  v${info.version}" else ""
                isChecked = info.enabled
                setTextColor(Color.WHITE)
                setOnCheckedChangeListener { _, on -> store.setEnabled(info.id, on); changed = true }
            })
            if (info.notes.isNotEmpty()) row.addView(text("Aviso: ${info.notes}", 11f, Color.parseColor("#e0b341")))
            row.addView(Button(ctx).apply {
                text = "Remover"
                setOnClickListener {
                    AlertDialog.Builder(ctx).setTitle("Remover ${info.name}?")
                        .setPositiveButton("Remover") { _, _ -> store.remove(info.id); changed = true; refresh() }
                        .setNegativeButton("Cancelar", null).show()
                }
            })
            list.addView(row)
        }
    }

    private fun install() {
        status.text = "Baixando…"
        store.install(input.text.toString()) { handle(it) }
    }

    /** Chamado pela tela principal com o conteúdo do .zip escolhido. */
    fun installBytes(bytes: ByteArray) {
        status.text = "Instalando…"
        store.installBytes(bytes) { handle(it) }
    }

    private fun handle(r: Result<ExtInfo>) {
        run {
            r.onSuccess { info ->
                status.text = ""
                input.setText("")
                refresh()
                AlertDialog.Builder(ctx)
                    .setTitle("Ativar ${info.name}?")
                    .setMessage(
                        "Vai rodar dentro de todas as suas contas, com acesso total à página do jogo. " +
                            "Ative só se confiar em quem fez." +
                            if (info.notes.isNotEmpty()) "\n\nAviso: ${info.notes}." else ""
                    )
                    .setPositiveButton("Ativar") { _, _ -> store.setEnabled(info.id, true); changed = true; refresh() }
                    .setNegativeButton("Não ativar", null)
                    .show()
            }
            r.onFailure { status.text = "Erro: ${it.message}" }
        }
    }
}
