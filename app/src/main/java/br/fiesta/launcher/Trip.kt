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

    /** Quando chegou a última posição, pelo relógio da central (o GPS de algumas centrais manda o horário dele zerado). */
    var lastFixAt = 0L; private set
    /** Satélites vistos e usados na posição (para mostrar que o GPS está vivo mesmo sem posição). */
    var satsSeen = 0; private set
    var satsUsed = 0; private set
    private var satsAt = 0L
    val hasFix get() = lastFixAt != 0L && SystemClock.elapsedRealtime() - lastFixAt < 15_000
    private var lm: LocationManager? = null

    /** Frase curta do estado do GPS, para as telas. */
    fun gpsText(): String = when {
        hasFix -> "GPS ok · $satsUsed satélites"
        satsAt == 0L || SystemClock.elapsedRealtime() - satsAt > 20_000 -> "GPS sem resposta"
        satsSeen == 0 -> "Procurando satélites…"
        else -> "Procurando posição · $satsSeen satélites vistos, $satsUsed em uso"
    }

    fun gpsShort(): String = when {
        hasFix -> "GPS ok"
        satsAt == 0L || SystemClock.elapsedRealtime() - satsAt > 20_000 -> "GPS sem resposta"
        else -> "GPS: $satsSeen vistos · $satsUsed em uso"
    }

    @SuppressLint("MissingPermission")
    fun start(ctx: Context) {
        if (started) return
        val m = ctx.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        lm = m
        try {
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, object : LocationListener {
                override fun onLocationChanged(l: Location) = onFix(l)
                override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
                override fun onProviderEnabled(p: String) {}
                override fun onProviderDisabled(p: String) {}
            })
            started = true
            m.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { lastFix = it }
        } catch (_: SecurityException) { } catch (_: Exception) { }
        // satélites: mostra que o GPS está trabalhando e ajuda a ver se a antena chega a pegar sinal
        try {
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                m.registerGnssStatusCallback(object : android.location.GnssStatus.Callback() {
                    override fun onSatelliteStatusChanged(st: android.location.GnssStatus) {
                        var used = 0
                        for (i in 0 until st.satelliteCount) if (st.usedInFix(i)) used++
                        satsSeen = st.satelliteCount; satsUsed = used; satsAt = SystemClock.elapsedRealtime()
                    }
                })
            }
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

    private var rawPrev: Location? = null
    private var rawPrevAt = 0L
    private var calcKmh = 0f

    private fun onFix(l: Location) {
        val now = SystemClock.elapsedRealtime()
        lastGpsMs = now; source = "GPS"
        // velocidade: a do GPS quando ele manda; se não manda (comum em centrais), calcula pela distância entre posições
        val rp = rawPrev
        if (rp != null) {
            val dt = (now - rawPrevAt) / 1000f
            if (dt in 0.5f..10f) {
                val v = rp.distanceTo(l) / dt * 3.6f
                if (v < 250f) calcKmh = calcKmh * 0.5f + v * 0.5f
            }
        }
        rawPrev = l; rawPrevAt = now
        lastFix = l; lastFixAt = now
        if (startMs == 0L) startMs = now
        speedKmh = (if (l.hasSpeed() && l.speed > 0.3f) l.speed * 3.6f else if (calcKmh >= 4f) calcKmh else 0f).toInt()
        val prev = last
        // centrais costumam dar precisão de 30 a 80 m: aceita até 80 m e exige um passo maior quando a precisão é ruim
        val acc = if (l.hasAccuracy()) l.accuracy else 20f
        if (acc <= 80f) {
            if (prev == null) {
                last = l; points += doubleArrayOf(l.latitude, l.longitude)
            } else {
                val d = prev.distanceTo(l)
                val dt = maxOf(1L, (now - lastStepAt) / 1000)
                val step = maxOf(8f, acc * 0.6f)
                if (d / dt > 70f) {                                     // salto impossível (> 250 km/h): GPS se achando
                    points.clear(); last = l; points += doubleArrayOf(l.latitude, l.longitude)
                } else if (d >= step && (speedKmh > 2 || d > 25f)) {          // ignora o "tremido" do GPS parado
                    meters += d; last = l; lastStepAt = now
                    points += doubleArrayOf(l.latitude, l.longitude)
                    if (points.size > 3000) points.removeAt(0)
                }
            }
        }
        emit()
    }
    private var lastStepAt = 0L
}
