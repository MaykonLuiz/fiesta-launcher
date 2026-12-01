package br.fiesta.launcher

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.audiofx.AudioEffect
import android.media.audiofx.Equalizer
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import br.fiesta.launcher.Ui.MATCH
import br.fiesta.launcher.Ui.WRAP

/**
 * Equalizador de 5 faixas aplicado pelo próprio Android (android.media.audiofx.Equalizer):
 *  - no som geral (sessão 0), que pega Android Auto/ZLink, NewPipe, Spotify etc. quando a central permite;
 *  - e em cada app que avisa que abriu um player (OPEN_AUDIO_EFFECT_CONTROL_SESSION; NewPipe e a maioria avisam).
 * O aviso com.nwd.ACTION_ANDROIDEQ_CHANGE da fábrica continua sendo mandado, mas só o player de música de fábrica
 * o escuta (descoberto em 01/12/2026), por isso sozinho não mudava nada.
 * O rádio não passa pelo Android (vai direto pelo chip de som), então não é afetado.
 */
object Eq {
    val BANDS = listOf("60HZ" to "60 Hz", "230HZ" to "230 Hz", "910HZ" to "910 Hz", "3600HZ" to "3,6 kHz", "14KHZ" to "14 kHz")
    private val CENTER_HZ = intArrayOf(60, 230, 910, 3600, 14000)
    const val FLAT = 10
    const val MAX = 20
    /** Até quanto cada faixa sobe/desce (em milésimos de dB): ±12 dB, abaixo do máximo para não distorcer. */
    private const val RANGE_MB = 1200

    val PRESETS = linkedMapOf(
        "Plano" to intArrayOf(10, 10, 10, 10, 10),
        "Grave" to intArrayOf(16, 14, 10, 10, 11),
        "Rock" to intArrayOf(15, 12, 8, 12, 15),
        "Pop" to intArrayOf(9, 12, 14, 12, 9),
        "Voz" to intArrayOf(7, 9, 14, 14, 10),
        "Clássico" to intArrayOf(13, 11, 9, 11, 13),
    )

    private val effects = LinkedHashMap<Int, Equalizer>()
    /** Texto curto para a tela: onde o equalizador está valendo. */
    @Volatile var status = ""; private set

    private fun sp(c: Context) = c.getSharedPreferences("eq", Context.MODE_PRIVATE)
    fun get(c: Context, i: Int) = sp(c).getInt("b$i", FLAT).coerceIn(0, MAX)
    fun preset(c: Context): String = sp(c).getString("preset", "Plano")!!
    private fun touched(c: Context) = sp(c).contains("preset")

    fun set(c: Context, i: Int, v: Int, presetName: String = "Personalizado") {
        val x = v.coerceIn(0, MAX)
        sp(c).edit().putInt("b$i", x).putString("preset", presetName).apply()
        send(c, i, x)
    }

    fun send(c: Context, i: Int, v: Int) {
        try { c.sendBroadcast(Intent("com.nwd.ACTION_ANDROIDEQ_CHANGE").putExtra("AndroidEQ_" + BANDS[i].first, v.toString())) } catch (_: Throwable) { }
        attach(c, 0)
        synchronized(effects) { effects.values.forEach { applyBand(it, i, v) } }
    }

    /** Reaplica tudo (o launcher chama ao abrir, para valer depois de reiniciar). */
    fun restore(c: Context) {
        if (!touched(c)) return     // nunca mexeu: deixa como a fábrica deixou
        attach(c, 0)
        for (i in BANDS.indices) send(c, i, get(c, i))
    }

    /** Liga o equalizador numa sessão de áudio (0 = som geral). */
    fun attach(c: Context, session: Int) {
        if (!touched(c)) return
        synchronized(effects) {
            if (effects.containsKey(session)) return
            val eq = try { Equalizer(1, session) } catch (_: Throwable) { null }
            if (eq == null) { if (session == 0) status = "A central não deixou ligar no som geral"; return }
            try { eq.enabled = true } catch (_: Throwable) { }
            effects[session] = eq
            for (i in BANDS.indices) applyBand(eq, i, get(c, i))
            updateStatus()
        }
    }

    fun detach(session: Int) {
        if (session == 0) return
        synchronized(effects) { effects.remove(session)?.let { try { it.release() } catch (_: Throwable) { } }; updateStatus() }
    }

    private fun updateStatus() {
        val apps = effects.keys.count { it != 0 }
        status = buildString {
            append(if (effects.containsKey(0)) "Ligado no som geral" else "Som geral indisponível")
            if (apps > 0) append(" · $apps player(s)")
        }
    }

    /** Valor 0..20 da tela → nível da faixa do Android mais próxima da frequência. */
    private fun applyBand(eq: Equalizer, i: Int, v: Int) {
        try {
            val r = eq.bandLevelRange
            val mb = ((v - FLAT) * RANGE_MB / FLAT).coerceIn(r[0].toInt(), r[1].toInt())
            val band = eq.getBand(CENTER_HZ[i] * 1000)
            if (band >= 0) eq.setBandLevel(band, mb.toShort())
        } catch (_: Throwable) { }
    }
}

/** Players avisam quando abrem/fecham uma sessão de áudio; o equalizador entra nela. */
class EqSessionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val s = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
        if (s <= 0) return
        when (i.action) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> Eq.attach(c, s)
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> Eq.detach(s)
        }
    }
}


class EqActivity : Screen() {
    override val screenTitle = "Equalizador"
    override val icon = "sound"
    override val tint = 0xFF9B51E0.toInt() to 0xFF2F6FE0.toInt()

    private val sliders = ArrayList<EqSlider>()
    private val values = ArrayList<TextView>()
    private val presetChips = LinkedHashMap<String, TextView>()
    private val h = Handler(Looper.getMainLooper())
    private var statusText: TextView? = null
    private val showStatus = object : Runnable { override fun run() { statusText?.text = Eq.status.ifEmpty { "Mexa numa faixa para ligar" }; h.postDelayed(this, 1000) } }

    override fun content(): View {
        val row = Ui.row(this, Gravity.TOP)

        // esquerda: as 5 faixas
        val left = Ui.col(this).apply { background = Ui.card(this@EqActivity, pal); setPadding(dp(22), dp(16), dp(22), dp(14)) }
        val head = Ui.row(this)
        head.addView(Ui.label(this, "Faixas", pal), Ui.lp(0, WRAP, 1f))
        head.addView(Ui.text(this, "Arraste para cima ou para baixo", 12f, pal.muted))
        left.addView(head)
        val bands = Ui.row(this, Gravity.CENTER_HORIZONTAL)
        Eq.BANDS.forEachIndexed { i, (_, label) ->
            val c = Ui.col(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
            val v = Ui.text(this, "", 16f, pal.text, Fonts.medium).apply { gravity = Gravity.CENTER }
            c.addView(v, Ui.lp(MATCH, WRAP))
            val s = EqSlider(this, pal) { x, done ->
                showValue(i, x)
                if (done) { Eq.set(this, i, x); markPreset() }
            }
            c.addView(s, Ui.lp(dp(64), 0, 1f).apply { topMargin = dp(6); bottomMargin = dp(6) })
            c.addView(Ui.text(this, label, 13f, pal.muted).apply { gravity = Gravity.CENTER }, Ui.lp(MATCH, WRAP))
            sliders += s; values += v
            bands.addView(c, Ui.lp(0, MATCH, 1f))
        }
        left.addView(bands, Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(10) })
        row.addView(left, Ui.lp(0, MATCH, 1.6f))

        // direita: predefinições e atalhos
        val right = Ui.col(this).apply { background = Ui.card(this@EqActivity, pal); setPadding(dp(18), dp(16), dp(18), dp(14)) }
        right.addView(Ui.label(this, "Predefinições", pal))
        val grid = Ui.col(this)
        Eq.PRESETS.keys.chunked(2).forEach { pair ->
            val r = Ui.row(this)
            pair.forEachIndexed { k, name ->
                val chip = chip(name) { applyPreset(name) }
                presetChips[name] = chip
                r.addView(chip, Ui.lp(0, WRAP, 1f).apply { if (k == 0) rightMargin = dp(8) })
            }
            grid.addView(r, Ui.lp(MATCH, WRAP).apply { topMargin = dp(8) })
        }
        right.addView(grid, Ui.lp(MATCH, WRAP).apply { topMargin = dp(4) })
        right.addView(View(this), Ui.lp(1, 0, 1f))
        statusText = Ui.text(this, "", 13f, pal.text, Fonts.medium)
        right.addView(statusText)
        right.addView(Ui.text(this, "Vale para o som do Android (Android Auto, NewPipe, Spotify). " +
            "O rádio vai direto pelo chip de som e não muda aqui; balanço e subwoofer continuam na tela de fábrica.", 12f, pal.muted).apply { setLineSpacing(0f, 1.15f); setPadding(0, dp(4), 0, 0) })
        right.addView(chip("Balanço e mais (fábrica)") { Apps.open(this, Apps.AUDIO, name = "Ajuste de áudio") },
            Ui.lp(MATCH, WRAP).apply { topMargin = dp(10) })
        row.addView(right, Ui.lp(0, MATCH, 1f).apply { leftMargin = dp(14) })
        return row
    }

    override fun onResume() {
        super.onResume()
        for (i in Eq.BANDS.indices) { val v = Eq.get(this, i); sliders[i].value = v; showValue(i, v) }
        markPreset()
        Eq.restore(this)
        h.post(showStatus)
    }

    override fun onPause() { super.onPause(); h.removeCallbacks(showStatus) }

    private fun showValue(i: Int, v: Int) {
        val d = v - Eq.FLAT
        values[i].text = if (d > 0) "+$d" else "$d"
        values[i].setTextColor(if (d == 0) pal.muted else pal.text)
    }

    private fun applyPreset(name: String) {
        val p = Eq.PRESETS[name] ?: return
        p.forEachIndexed { i, v ->
            sliders[i].value = v; showValue(i, v)
            // um pouco de intervalo entre os avisos para a central não perder nenhum
            h.postDelayed({ Eq.set(this, i, v, name) }, i * 60L)
        }
        h.postDelayed({ markPreset() }, 400)
    }

    private fun markPreset() {
        val cur = Eq.preset(this)
        presetChips.forEach { (n, c) ->
            val on = n == cur
            c.background = if (on) Ui.round(pal.accent, dp(999).toFloat()) else Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
            c.setTextColor(if (on) pal.onAccent else pal.text)
        }
    }
}

/** Controle vertical de -10 a +10 (0 a 20), com marca no zero. Avisa ao arrastar e ao soltar. */
@SuppressLint("ViewConstructor")
class EqSlider(ctx: Context, private val pal: Palette, private val onChange: (Int, Boolean) -> Unit) : View(ctx) {
    var value = Eq.FLAT
        set(v) { field = v.coerceIn(0, Eq.MAX); invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    private fun top() = context.dp(14).toFloat()
    private fun bottom() = height - context.dp(14).toFloat()
    private fun yOf(v: Int) = bottom() - (bottom() - top()) * v / Eq.MAX
    private fun vOf(y: Float) = Math.round((bottom() - y) / (bottom() - top()) * Eq.MAX).coerceIn(0, Eq.MAX)

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val tw = context.dp(6).toFloat()
        p.color = pal.track
        r.set(cx - tw / 2, top(), cx + tw / 2, bottom()); c.drawRoundRect(r, tw, tw, p)
        // trilho colorido do zero até o valor
        val y0 = yOf(Eq.FLAT); val y = yOf(value)
        p.color = pal.accent
        r.set(cx - tw / 2, minOf(y, y0), cx + tw / 2, maxOf(y, y0)); c.drawRoundRect(r, tw, tw, p)
        // marca do zero
        p.color = pal.muted
        c.drawRect(cx - context.dp(14), y0 - 1, cx + context.dp(14), y0 + 1, p)
        // botão
        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(cx, y, context.dp(13).toFloat(), p)
        p.color = pal.accent
        c.drawCircle(cx, y, context.dp(6).toFloat(), p)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent.requestDisallowInterceptTouchEvent(true)
                val v = vOf(e.y); if (v != value) { value = v; onChange(v, false) }
            }
            MotionEvent.ACTION_UP -> { value = vOf(e.y); onChange(value, true) }
            MotionEvent.ACTION_CANCEL -> onChange(value, true)
        }
        return true
    }
}
