package br.fiesta.launcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.Locale

/**
 * Bateria "em repouso": a tensão lida pelo adaptador OBD2 assim que a central liga, antes da partida
 * (motor parado). É o melhor retrato da carga depois de uma noite parado, e mostra se o adaptador
 * deixado na tomada está puxando a bateria.
 *
 * Referência (bateria de chumbo 12 V, em repouso): 12,6 V cheia; 12,4 V uns 75%; 12,2 V uns 50%;
 * abaixo de 12,0 V a partida pode falhar. O ELM327 mede com erro de uns 0,2 V, por isso os limites são folgados.
 */
object BatteryWatch {
    data class Reading(val at: Long, val volts: Double)

    /** Aviso pendente para a tela inicial (null = nada a avisar). */
    @Volatile var alert: String? = null; private set
    private var lastSession = 0L
    private val main = Handler(Looper.getMainLooper())
    private val listeners = ArrayList<() -> Unit>()
    fun listen(f: () -> Unit) { if (f !in listeners) listeners += f }
    fun unlisten(f: () -> Unit) { listeners -= f }

    private fun sp(c: Context) = c.getSharedPreferences("bateria", Context.MODE_PRIVATE)

    fun history(c: Context): List<Reading> = sp(c).getString("h", "").orEmpty().lines().mapNotNull {
        val p = it.split(';'); if (p.size == 2) Reading(p[0].toLongOrNull() ?: return@mapNotNull null, p[1].toDoubleOrNull() ?: return@mapNotNull null) else null
    }

    /**
     * Chamado pelo OBD2 uma vez por conexão, com o motor parado (rotação nula ou abaixo de 300).
     * Guarda no máximo uma leitura a cada 2 horas (a primeira da manhã é a que conta).
     */
    fun restReading(c: Context, volts: Double?, rpm: Int?) {
        if (volts == null || volts < 9.0 || volts > 15.5) return
        if (rpm != null && rpm >= 300) return
        val now = System.currentTimeMillis()
        if (now - lastSession < 10 * 60_000) return
        lastSession = now
        val h = history(c).toMutableList()
        val prev = h.lastOrNull()
        if (prev != null && now - prev.at < 2 * 3600_000L) return
        h += Reading(now, volts)
        while (h.size > 30) h.removeAt(0)
        sp(c).edit().putString("h", h.joinToString("\n") { "${it.at};${it.volts}" }).apply()

        val drop = prev?.let { it.volts - volts } ?: 0.0
        alert = when {
            volts < 11.9 -> "Bateria muito fraca (${fmt(volts)} com o motor parado). A partida pode falhar. " +
                "Tire o adaptador OBD2 da tomada se o carro for ficar parado e confira a bateria."
            volts < 12.2 -> "Bateria fraca (${fmt(volts)} com o motor parado). Se o carro for ficar parado, " +
                "tire o adaptador OBD2 da tomada para ele não continuar puxando a bateria."
            drop >= 0.3 && volts < 12.4 -> "A bateria caiu de ${fmt(prev!!.volts)} para ${fmt(volts)} desde a última vez. " +
                "Se o carro for ficar parado, tire o adaptador OBD2 da tomada."
            else -> null
        }
        main.post { listeners.toList().forEach { it() } }
    }

    fun dismiss() { alert = null }

    fun fmt(v: Double) = String.format(Locale("pt", "BR"), "%.1f V", v)

    /** Frase curta para a tela Carro: a última leitura em repouso e a anterior. */
    fun summary(c: Context): String {
        val h = history(c)
        val last = h.lastOrNull() ?: return "Bateria parada: ainda sem leitura (é medida ao ligar, antes da partida)"
        val prev = h.getOrNull(h.size - 2)
        val day = java.text.SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")).format(java.util.Date(last.at))
        return "Bateria parada: ${fmt(last.volts)} ($day)" + (prev?.let { " · antes ${fmt(it.volts)}" } ?: "")
    }
}
