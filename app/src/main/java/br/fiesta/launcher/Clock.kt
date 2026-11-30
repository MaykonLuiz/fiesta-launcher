package br.fiesta.launcher

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.net.HttpURLConnection
import java.net.URL

/**
 * Relógio confiável para o launcher.
 *
 * A central não tem bateria de relógio: quando a chave de corte tira a energia, ela volta com a hora errada.
 * Sem GPS e sem internet não há de onde tirar a hora certa (não dá para saber quanto tempo ficou desligada).
 * Então:
 *  1. Percebemos quando a hora "voltou no tempo" (comparando com o último horário visto).
 *  2. Assim que houver internet, pegamos a hora certa (cabeçalho Date de um site do Google) e
 *     corrigimos o relógio do launcher. Também tentamos acertar o relógio do Android (só funciona se o sistema deixar).
 *  3. Sem internet, o início avisa "Hora pode estar errada · toque para acertar" (abre Data e hora).
 */
object Clock {
    /** Quanto somar à hora do sistema para chegar na hora certa (só vale até a central reiniciar). */
    @Volatile var offset = 0L; private set
    /** A hora do sistema parece errada e ainda não foi corrigida. */
    @Volatile var suspect = false; private set

    private val main = Handler(Looper.getMainLooper())
    private var registered = false
    private var checked = false
    private var lastTry = 0L
    private var lastSave = 0L
    private const val MIN_VALID = 1_735_689_600_000L   // 01/01/2025: antes disso a hora com certeza está errada

    fun now() = System.currentTimeMillis() + offset

    fun check(ctx: Context) {
        val app = ctx.applicationContext
        if (!registered) {
            registered = true
            // usuário acertou a hora no Android (ou a rede acertou): confia no sistema de novo
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    if (System.currentTimeMillis() >= MIN_VALID) { offset = 0; suspect = false; Prefs(c).lastWall = System.currentTimeMillis() }
                }
            }, IntentFilter().apply { addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_DATE_CHANGED) })
        }
        val sys = System.currentTimeMillis()
        val last = Prefs(app).lastWall
        if (!checked && offset == 0L && (sys < MIN_VALID || (last > 0 && sys < last - 120_000))) suspect = true
        checked = true
        sync(app)
    }

    /** Chamado pelo relógio da tela a cada poucos segundos. */
    fun tick(ctx: Context) {
        val up = SystemClock.elapsedRealtime()
        if (!checked) return                    // ainda não comparou com o último horário: não grava hora possivelmente errada
        if (!suspect && up - lastSave > 60_000) { lastSave = up; Prefs(ctx).lastWall = now() }
        if (suspect && up - lastTry > 90_000) sync(ctx.applicationContext)
    }

    private fun sync(app: Context) {
        val up = SystemClock.elapsedRealtime()
        if (up - lastTry < 20_000) return
        lastTry = up
        Thread {
            val net = netTime() ?: return@Thread
            val diff = net - System.currentTimeMillis()
            main.post {
                if (Math.abs(diff) < 60_000) { offset = 0; suspect = false }
                else {
                    val set = try { (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setTime(net); true } catch (_: Throwable) { false }
                    offset = if (set) 0 else diff
                    suspect = false
                }
                Prefs(app).lastWall = now()
            }
        }.start()
    }

    /** Hora da internet (precisão de 1 s, suficiente para o relógio). null sem conexão. */
    private fun netTime(): Long? {
        for (u in listOf("https://www.google.com/generate_204", "http://clients3.google.com/generate_204")) {
            try {
                val t0 = SystemClock.elapsedRealtime()
                val c = URL(u).openConnection() as HttpURLConnection
                c.requestMethod = "HEAD"; c.connectTimeout = 5000; c.readTimeout = 5000; c.useCaches = false
                c.connect(); c.responseCode
                val d = c.date; c.disconnect()
                if (d >= MIN_VALID) return d + (SystemClock.elapsedRealtime() - t0) / 2
            } catch (_: Exception) { }
        }
        return null
    }
}
