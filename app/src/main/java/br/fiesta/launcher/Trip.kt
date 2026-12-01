package br.fiesta.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock

/** Viagem pelo GPS da central: velocidade, km, tempo e o desenho do percurso. */
object Trip {
    var speedKmh = 0; private set
    var meters = 0.0; private set
    private var startMs = 0L
    private var last: Location? = null
    val points = ArrayList<DoubleArray>()          // lat, lon
    var lastFix: Location? = null; private set
    private val listeners = ArrayList<() -> Unit>()
    private var started = false

    val seconds get() = if (startMs == 0L) 0L else (SystemClock.elapsedRealtime() - startMs) / 1000
    val avgKmh get() = if (seconds < 60) 0 else (meters / 1000.0 / (seconds / 3600.0)).toInt()

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }

    fun reset() { meters = 0.0; startMs = SystemClock.elapsedRealtime(); points.clear(); last = null; emit() }

    private fun emit() = listeners.toList().forEach { it() }

    @SuppressLint("MissingPermission")
    fun start(ctx: Context) {
        if (started) return
        val lm = ctx.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, object : LocationListener {
                override fun onLocationChanged(l: Location) = onFix(l)
                override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
                override fun onProviderEnabled(p: String) {}
                override fun onProviderDisabled(p: String) {}
            })
            started = true
            lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { lastFix = it }
        } catch (_: SecurityException) { } catch (_: Exception) { }
    }

    private var lastGpsMs = 0L
    private var lastObdMs = 0L
    /** Fonte da velocidade agora: "GPS", "OBD2" ou "". */
    var source = ""; private set

    /**
     * Velocidade vinda do OBD2. Só vale quando o GPS está mudo (sem posição há 5 s):
     * aí a distância é somada pela velocidade x tempo.
     */
    fun obdSpeed(kmh: Int?) {
        val now = SystemClock.elapsedRealtime()
        if (kmh == null) { lastObdMs = 0L; if (source == "OBD2") { source = ""; speedKmh = 0; emit() }; return }
        if (now - lastGpsMs < 5000) { lastObdMs = now; return }
        if (startMs == 0L) startMs = now
        if (lastObdMs != 0L) {
            val dt = (now - lastObdMs) / 1000.0
            if (dt in 0.0..5.0 && kmh in 1..250) meters += kmh / 3.6 * dt
        }
        lastObdMs = now
        source = "OBD2"
        if (speedKmh != kmh) { speedKmh = kmh; emit() } else emit()
    }

    private fun onFix(l: Location) {
        lastGpsMs = SystemClock.elapsedRealtime(); source = "GPS"
        lastFix = l
        if (startMs == 0L) startMs = SystemClock.elapsedRealtime()
        speedKmh = if (l.hasSpeed()) (l.speed * 3.6f).toInt() else 0
        val prev = last
        if (l.accuracy <= 30f) {
            if (prev == null) {
                last = l; points += doubleArrayOf(l.latitude, l.longitude)
            } else {
                val d = prev.distanceTo(l)
                val dt = maxOf(1L, (l.time - prev.time) / 1000)
                if (d / dt > 70f) {                                     // salto impossível (> 250 km/h): GPS se achando
                    points.clear(); last = l; points += doubleArrayOf(l.latitude, l.longitude)
                } else if (d >= 8f && (speedKmh > 2 || d > 25f)) {          // ignora o "tremido" do GPS parado
                    meters += d; last = l
                    points += doubleArrayOf(l.latitude, l.longitude)
                    if (points.size > 3000) points.removeAt(0)
                }
            }
        }
        emit()
    }
}

