package br.fiesta.launcher

import android.content.Context
import android.location.Geocoder
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Temperatura da região pelo Open-Meteo (gratuito, sem cadastro).
 * Envia só a posição arredondada (cerca de 1 km), nada mais.
 */
object Weather {
    private var lastFetch = 0L
    private val main = Handler(Looper.getMainLooper())

    fun refresh(ctx: Context, force: Boolean = false, done: (String) -> Unit) {
        val prefs = Prefs(ctx)
        if (!prefs.weather) return
        if (!force && System.currentTimeMillis() - lastFetch < 30 * 60 * 1000L) return
        val loc = Trip.lastFix ?: return
        lastFetch = System.currentTimeMillis()
        val lat = String.format(Locale.US, "%.2f", loc.latitude)
        val lon = String.format(Locale.US, "%.2f", loc.longitude)
        Thread {
            try {
                val c = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m")
                    .openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                val body = c.inputStream.bufferedReader().use { it.readText() }
                val t = JSONObject(body).getJSONObject("current").getDouble("temperature_2m")
                var city = ""
                try {
                    val a = Geocoder(ctx, Locale("pt", "BR")).getFromLocation(loc.latitude, loc.longitude, 1)
                    if (!a.isNullOrEmpty()) city = a[0].subAdminArea ?: a[0].locality ?: ""
                } catch (_: Exception) { }
                val s = "${Math.round(t)}°" + if (city.isNotEmpty()) " · $city" else ""
                prefs.lastTemp = s
                main.post { done(s) }
            } catch (_: Exception) {
                lastFetch = 0L
            }
        }.start()
    }
}
