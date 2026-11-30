package br.fiesta.launcher

import android.content.Context
import android.content.Intent

/**
 * Luz dos botões físicos (3 LEDs: vermelho, verde e azul).
 * O ajuste de fábrica (com.android.car.setting) faz assim:
 *  - valores 0 a 7: chama android.os.Hardware.setthreeLedenable(valor)
 *  - valor 8 (multicor alternando): avisa o sistema com com.nwd.car.setting.ACTION_NOTITY_LOOP_THREE_LAMP.
 * Mapeamento dos valores (vermelho=1, verde=2, azul=4 e misturas) a confirmar na central.
 */
object ButtonLight {
    val COLORS = linkedMapOf(
        1 to ("Vermelho" to 0xFFE5484D.toInt()),
        2 to ("Verde" to 0xFF2FBF71.toInt()),
        4 to ("Azul" to 0xFF2F6FE0.toInt()),
        3 to ("Amarelo" to 0xFFF2C94C.toInt()),
        5 to ("Roxo" to 0xFF9B51E0.toInt()),
        6 to ("Ciano" to 0xFF56CCF2.toInt()),
        7 to ("Branco" to 0xFFF4F6FA.toInt()),
        8 to ("Multicor" to 0xFFFFFFFF.toInt()),
    )

    fun set(ctx: Context, v: Int): Boolean {
        return try {
            if (v < 8) {
                Class.forName("android.os.Hardware").getMethod("setthreeLedenable", Int::class.javaPrimitiveType).invoke(null, v)
            }
            ctx.sendBroadcast(Intent("com.nwd.car.setting.ACTION_NOTITY_LOOP_THREE_LAMP").putExtra("extra_three_lamp_color", v))
            true
        } catch (e: Throwable) {
            false
        }
    }
}
