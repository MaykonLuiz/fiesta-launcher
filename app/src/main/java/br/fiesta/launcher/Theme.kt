package br.fiesta.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import java.util.Calendar

/** Preferências do launcher. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("fiesta", Context.MODE_PRIVATE)
    var theme: String get() = sp.getString("theme", "auto")!!; set(v) = sp.edit().putString("theme", v).apply()
    var accent: String get() = sp.getString("accent", "cruzeiro")!!; set(v) = sp.edit().putString("accent", v).apply()
    var bootAnim: Boolean get() = sp.getBoolean("boot", true); set(v) = sp.edit().putBoolean("boot", v).apply()
    var bootSound: Boolean get() = sp.getBoolean("bootSound", true); set(v) = sp.edit().putBoolean("bootSound", v).apply()
    /** true = botão Home leva para o layout de fábrica (o Fiesta só repassa). */
    /** Enquadramento da foto: zoom (1 a 3) e centro (0 a 1). */
    var photoZoom: Float get() = sp.getFloat("pz", 1f); set(v) = sp.edit().putFloat("pz", v).apply()
    var photoX: Float get() = sp.getFloat("px", .5f); set(v) = sp.edit().putFloat("px", v).apply()
    var photoY: Float get() = sp.getFloat("py", .5f); set(v) = sp.edit().putFloat("py", v).apply()
    var buttonLight: Int get() = sp.getInt("btnLight", -1); set(v) = sp.edit().putInt("btnLight", v).apply()
    var buttonLightFixed: Boolean get() = sp.getBoolean("btnLightFix", false); set(v) = sp.edit().putBoolean("btnLightFix", v).apply()
    /** Relógio: último horário visto (para perceber quando a central volta no tempo depois de perder a energia). */
    var lastWall: Long get() = sp.getLong("lastWall", 0L); set(v) = sp.edit().putLong("lastWall", v).apply()
    var factoryHome: Boolean get() = sp.getBoolean("factoryHome", false); set(v) = sp.edit().putBoolean("factoryHome", v).apply()
    var nav: String get() = sp.getString("nav", "maps")!!; set(v) = sp.edit().putString("nav", v).apply()
    var video: String get() = sp.getString("video", "newpipe")!!; set(v) = sp.edit().putString("video", v).apply()
    var weather: Boolean get() = sp.getBoolean("weather", true); set(v) = sp.edit().putBoolean("weather", v).apply()
    var lastTemp: String get() = sp.getString("lastTemp", "")!!; set(v) = sp.edit().putString("lastTemp", v).apply()
}

/** Paleta atual (dia ou noite + cor de destaque). */
data class Palette(
    val night: Boolean,
    val ink: Int, val bgHi: Int, val panel: Int, val panel2: Int, val line: Int,
    val text: Int, val muted: Int, val track: Int,
    val accent: Int, val onAccent: Int, val glow: Int,
) {
    fun accentSoft(alpha: Int = 0x2E) = (accent and 0x00FFFFFF) or (alpha shl 24)

    companion object {
        val ACCENTS = linkedMapOf(
            "cruzeiro" to ("Azul Cruzeiro" to 0xFF2F6FE0.toInt()),
            "vermelho" to ("Vermelho Fiesta" to 0xFFD72638.toInt()),
            "neon" to ("Azul neon" to 0xFF6A5CFF.toInt()),
            "prata" to ("Prata" to 0xFFC9CED8.toInt()),
            "ambar" to ("Âmbar" to 0xFFE8A33A.toInt()),
        )

        fun isNight(p: Prefs): Boolean = when (p.theme) {
            "dia" -> false
            "noite" -> true
            else -> Calendar.getInstance().get(Calendar.HOUR_OF_DAY).let { it < 6 || it >= 18 }
        }

        fun current(ctx: Context): Palette {
            val p = Prefs(ctx)
            val night = isNight(p)
            var acc = ACCENTS[p.accent]?.second ?: 0xFF2F6FE0.toInt()
            var onAcc = Color.WHITE
            if (p.accent == "prata") { if (night) onAcc = 0xFF0A0B0F.toInt() else acc = 0xFF5D6574.toInt() }
            if (p.accent == "ambar") { if (night) onAcc = 0xFF1A1206.toInt() else acc = 0xFFB9741A.toInt() }
            return if (night) Palette(
                true, 0xFF0A0B0F.toInt(), 0xFF161922.toInt(), 0xFF12141A.toInt(), 0xFF181B23.toInt(), 0x12FFFFFF,
                0xFFEEF0F4.toInt(), 0xFFA0A5B0.toInt(), 0x16FFFFFF, acc, onAcc, 0xFF4757FF.toInt()
            ) else Palette(
                false, 0xFFEEF1F6.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFF4F6FA.toInt(), 0x17101828,
                0xFF121722.toInt(), 0xFF545E6E.toInt(), 0x1A101828, acc, onAcc, 0xFF4757FF.toInt()
            )
        }
    }
}

/** Fontes do sistema (Roboto), sem download. */
object Fonts {
    val thin: Typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    val light: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val condensed: Typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    val script: Typeface = Typeface.create("cursive", Typeface.NORMAL)
}
