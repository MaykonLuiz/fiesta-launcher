package br.fiesta.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock
import android.view.View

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

/** Percurso desenhado como uma pista. */
class RouteView(ctx: Context, var pal: Palette, val thick: Float = 10f) : View(ctx) {
    private val base = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f }
    private val done = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.regular }
    private val path = Path()
    private val d = ctx.density

    init { setLayerType(LAYER_TYPE_HARDWARE, null) }

    override fun onDraw(c: Canvas) {
        val pts = Trip.points
        val pad = 14 * d
        val w = width - 2 * pad; val h = height - 2 * pad
        path.reset()
        val xy: List<FloatArray>
        if (pts.size < 2) {
            // ainda sem percurso: pista ilustrativa, bem apagada
            xy = listOf(floatArrayOf(0.02f, .86f), floatArrayOf(.3f, .5f), floatArrayOf(.5f, .66f), floatArrayOf(.72f, .55f), floatArrayOf(.98f, .14f))
                .map { floatArrayOf(pad + it[0] * w, pad + it[1] * h) }
        } else {
            var minLa = 90.0; var maxLa = -90.0; var minLo = 180.0; var maxLo = -180.0
            for (p in pts) { minLa = minOf(minLa, p[0]); maxLa = maxOf(maxLa, p[0]); minLo = minOf(minLo, p[1]); maxLo = maxOf(maxLo, p[1]) }
            val k = Math.cos(Math.toRadians((minLa + maxLa) / 2))
            val spanX = maxOf((maxLo - minLo) * k, 1e-5); val spanY = maxOf(maxLa - minLa, 1e-5)
            val s = minOf(w / spanX, h / spanY)
            val ox = pad + (w - spanX * s) / 2; val oy = pad + (h - spanY * s) / 2
            xy = pts.map { floatArrayOf((ox + (it[1] - minLo) * k * s).toFloat(), (oy + (maxLa - it[0]) * s).toFloat()) }
        }
        path.moveTo(xy[0][0], xy[0][1])
        for (i in 1 until xy.size) {
            val a = xy[i - 1]; val b = xy[i]
            path.quadTo(a[0], a[1], (a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
        }
        path.lineTo(xy.last()[0], xy.last()[1])

        val real = pts.size >= 2
        base.color = if (real) pal.track else Ui.withAlpha(pal.track, (pal.track ushr 24) / 2)
        base.strokeWidth = thick * d
        c.drawPath(path, base)
        if (real) {
            edge.color = pal.line; edge.pathEffect = DashPathEffect(floatArrayOf(3 * d, 6 * d), 0f)
            c.drawPath(path, edge)
        } else {
            label.color = pal.muted; label.textSize = 13 * d
            c.drawText(if (Trip.source == "OBD2") "Sem GPS · velocidade pelo OBD2" else "Aguardando GPS", width / 2f, height / 2f + 4 * d, label)
        }
        if (real) {
            done.color = pal.accent; done.strokeWidth = 4 * d
            c.drawPath(path, done)
        }
        val start = xy.first(); val end = xy.last()
        if (real) {
            dot.style = Paint.Style.FILL; dot.color = pal.panel; c.drawCircle(start[0], start[1], 5 * d, dot)
            dot.style = Paint.Style.STROKE; dot.strokeWidth = 2 * d; dot.color = pal.muted; c.drawCircle(start[0], start[1], 5 * d, dot)
            dot.style = Paint.Style.FILL
            dot.color = Ui.withAlpha(pal.accent, 0x40); c.drawCircle(end[0], end[1], 11 * d, dot)
            dot.color = pal.accent; c.drawCircle(end[0], end[1], 5.5f * d, dot)
        }
    }
}
