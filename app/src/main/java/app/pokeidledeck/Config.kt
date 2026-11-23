package app.pokeidledeck

import android.content.Context
import org.json.JSONObject

const val ACCOUNTS = 4
const val GAME_URL = "https://pokeidle.io/app"
val GAME_ORIGINS = setOf("https://pokeidle.io", "https://www.pokeidle.io")

fun defaultRestock(): JSONObject = JSONObject(
    """{"on":false,
        "balls":{"on":true,"id":1,"buy":500,"below":100},
        "revives":{"on":true,"id":0,"buy":10,"below":3},
        "potions":{"on":true,"id":0,"buy":100,"below":30},
        "potionFirst":true,"goldFloor":10000}"""
)

/** Tudo o que o deck guarda: fica no armazenamento do app (o equivalente do deck.json). */
class DeckPrefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("deck", Context.MODE_PRIVATE)

    var ultra: Boolean
        get() = sp.getBoolean("ultra", false)
        set(v) = sp.edit().putBoolean("ultra", v).apply()

    var echo: Boolean
        get() = sp.getBoolean("echo", false)
        set(v) = sp.edit().putBoolean("echo", v).apply()

    var keepScreen: Boolean
        get() = sp.getBoolean("keepScreen", true)
        set(v) = sp.edit().putBoolean("keepScreen", v).apply()

    /** Tom inaudível que impede o Chromium de pausar a página com a tela bloqueada. */
    var background: Boolean
        get() = sp.getBoolean("background", true)
        set(v) = sp.edit().putBoolean("background", v).apply()

    var askedBattery: Boolean
        get() = sp.getBoolean("askedBattery", false)
        set(v) = sp.edit().putBoolean("askedBattery", v).apply()

    /** Quadros por segundo do jogo (60 = sem limite). */
    var gameFps: Int
        get() = sp.getInt("gameFps", 60)
        set(v) = sp.edit().putInt("gameFps", v).apply()

    /** Largura "virtual" (em px) com que o jogo é desenhado quando as 4 contas estão na grade. */
    var gridWidth: Int
        get() = sp.getInt("gridWidth", 1000)
        set(v) = sp.edit().putInt("gridWidth", v).apply()

    fun name(i: Int): String = sp.getString("name$i", null) ?: "Conta ${i + 1}"
    fun setName(i: Int, v: String) = sp.edit().putString("name$i", v.trim().ifEmpty { "Conta ${i + 1}" }).apply()

    fun enabled(i: Int): Boolean = sp.getBoolean("on$i", true)
    fun setEnabled(i: Int, v: Boolean) = sp.edit().putBoolean("on$i", v).apply()

    fun restock(i: Int): JSONObject = try {
        JSONObject(sp.getString("restock$i", null) ?: "")
    } catch (e: Exception) {
        defaultRestock()
    }

    fun setRestock(i: Int, o: JSONObject) = sp.edit().putString("restock$i", o.toString()).apply()
}
