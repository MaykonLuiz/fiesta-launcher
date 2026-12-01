package br.fiesta.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.fiesta.launcher.Ui.MATCH
import br.fiesta.launcher.Ui.WRAP

/** Rádio em tela cheia, conversando direto com o serviço de rádio da central. */
class RadioActivity : Screen() {
    override val screenTitle = "Rádio"
    override val icon = "radio"
    override val tint = 0xFFFFB347.toInt() to 0xFFE0602A.toInt()

    private lateinit var tvBand: TextView
    private lateinit var tvPs: TextView
    private lateinit var tvFreq: TextView
    private lateinit var tvUnit: TextView
    private lateinit var tvRt: TextView
    private lateinit var tvStatus: TextView
    private lateinit var dial: DialView
    private lateinit var presetGrid: GridLayout
    private val h = Handler(Looper.getMainLooper())
    private val listener: () -> Unit = { render() }

    override fun content(): View {
        val row = Ui.row(this, Gravity.TOP)

        // esquerda: frequência grande, escala e controles
        val left = FrameLayout(this).apply { background = Ui.card(context, pal) }
        val lc = Ui.col(this).apply { setPadding(dp(26), dp(20), dp(26), dp(18)) }
        val top = Ui.row(this)
        tvBand = Ui.text(this, "FM", 13f, pal.onAccent, Fonts.medium, 0.12f).apply {
            background = Ui.round(pal.accent, dp(999).toFloat()); setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        top.addView(tvBand)
        tvPs = Ui.text(this, "", 16f, pal.text, Fonts.medium, 0.08f).apply { maxLines = 1 }
        top.addView(tvPs, Ui.lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        tvStatus = Ui.text(this, "", 13f, pal.muted)
        top.addView(tvStatus)
        lc.addView(top)

        val freqRow = Ui.row(this, Gravity.BOTTOM)
        tvFreq = Ui.text(this, "--", 112f, pal.text, Fonts.thin, -0.02f)
        freqRow.addView(tvFreq)
        tvUnit = Ui.text(this, "MHz", 22f, pal.muted, Fonts.light)
        freqRow.addView(tvUnit, Ui.lp(WRAP, WRAP).apply { leftMargin = dp(10); bottomMargin = dp(22) })
        lc.addView(freqRow, Ui.lp(WRAP, WRAP).apply { topMargin = dp(2) })
        tvRt = Ui.text(this, "", 14f, pal.muted).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MARQUEE; isSelected = true; marqueeRepeatLimit = -1 }
        lc.addView(tvRt, Ui.lp(MATCH, WRAP))

        dial = DialView(this, pal) { f -> if (check()) RadioLink.tune(Station(RadioLink.band, f)) }
        lc.addView(dial, Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(8) })

        val ctr = Ui.row(this, Gravity.CENTER)
        ctr.addView(roundButton("prev", 54, pal.panel2, pal.text) { if (check()) RadioLink.seek(false) })
        ctr.addView(stepButton("−") { if (check()) RadioLink.step(false) }, Ui.lp(dp(54), dp(54)).apply { leftMargin = dp(14) })
        val power = roundButton("radio", 66, pal.accent, pal.onAccent, 28) {
            if (RadioLink.on) { RadioLink.release(this); toast("Rádio desligado") } else { takeAudio(); toast("Rádio ligado") }
        }
        // segurar: último recurso, abre o rádio de fábrica de propósito
        power.setOnLongClickListener { Apps.open(this, Apps.RADIO, name = "Rádio de fábrica"); true }
        ctr.addView(power, Ui.lp(dp(66), dp(66)).apply { leftMargin = dp(18); rightMargin = dp(18) })
        ctr.addView(stepButton("+") { if (check()) RadioLink.step(true) }, Ui.lp(dp(54), dp(54)).apply { rightMargin = dp(14) })
        ctr.addView(roundButton("next", 54, pal.panel2, pal.text) { if (check()) RadioLink.seek(true) })
        lc.addView(ctr, Ui.lp(MATCH, WRAP).apply { topMargin = dp(8) })
        left.addView(lc, Ui.flp(MATCH, MATCH))
        row.addView(left, Ui.lp(0, MATCH, 1.35f))

        // direita: memórias
        val right = FrameLayout(this).apply { background = Ui.card(context, pal) }
        val rc = Ui.col(this).apply { setPadding(dp(18), dp(18), dp(18), dp(16)) }
        val rh = Ui.row(this)
        rh.addView(Ui.label(this, "Memórias", pal), Ui.lp(0, WRAP, 1f))
        rh.addView(Ui.text(this, "Segure para gravar", 12f, pal.muted))
        rc.addView(rh)
        presetGrid = GridLayout(this).apply { columnCount = 2 }
        rc.addView(presetGrid, Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(12) })
        val actions = Ui.row(this)
        actions.addView(chip("FM / AM") { if (check()) RadioLink.changeBand() }, Ui.lp(0, WRAP, 1f))
        actions.addView(chip("Buscar") { if (check()) { RadioLink.autoStore(); toast("Buscando estações, aguarde") } }, Ui.lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        actions.addView(chip("Desligar") { RadioLink.release(this); toast("Rádio desligado") }, Ui.lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        rc.addView(actions, Ui.lp(MATCH, WRAP).apply { topMargin = dp(10) })
        right.addView(rc, Ui.flp(MATCH, MATCH))
        row.addView(right, Ui.lp(0, MATCH, 1f).apply { leftMargin = dp(14) })
        return row
    }

    private fun stepButton(t: String, action: () -> Unit) = FrameLayout(this).apply {
        background = Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
        addView(Ui.text(context, t, 26f, pal.text, Fonts.light).apply { gravity = Gravity.CENTER }, Ui.flp(MATCH, MATCH))
        setOnClickListener { action() }
        Ui.press(this, 0.9f)
    }

    override fun onResume() {
        super.onResume()
        RadioLink.listen(listener)
        if (!RadioLink.connect(this)) tvStatus.text = "Serviço do rádio não encontrado"
        resumed = true
        // Só pede o som do rádio se ainda não pediu há pouco: repetir a troca de fonte a cada vez que a tela abre
        // pode derrubar o FM_Service. Também não pede se acabamos de voltar por cima da tela de fábrica.
        if (!RadioLink.recentlyTaken() && android.os.SystemClock.uptimeMillis() - bouncedAt > 10_000) takeAudio()
        render()
    }

    /** Avisa em vez de mandar comando quando o serviço do rádio está religando. */
    private fun check(): Boolean {
        if (RadioLink.ready) return true
        toast(if (RadioLink.restarting) "O rádio está reiniciando, aguarde uns segundos" else "Conectando ao rádio…")
        return false
    }

    override fun onPause() { super.onPause(); resumed = false; RadioLink.unlisten(listener); h.removeCallbacksAndMessages(null) }

    private var resumed = false
    private var takenAt = 0L
    private var bouncedAt = 0L

    /**
     * Troca a fonte de som da central para o rádio direto pelo sistema (sem abrir o rádio de fábrica).
     * Se mesmo assim o sistema abrir a tela de fábrica por cima, voltamos para esta tela na hora.
     */
    private fun takeAudio() {
        takenAt = android.os.SystemClock.uptimeMillis()
        RadioLink.takeAudio(this)
        h.postDelayed({ RadioLink.refresh() }, 600)
    }

    override fun onStop() {
        super.onStop()
        // fomos cobertos logo depois de pedir o som: foi o sistema abrindo o rádio antigo, não o usuário
        val now = android.os.SystemClock.uptimeMillis()
        if (now - takenAt < 2000 && now - bouncedAt > 10_000 && !isFinishing) {
            bouncedAt = now
            h.postDelayed({
                startActivity(Intent(this, RadioActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NEW_TASK))
            }, 300)
        }
    }

    private fun render() {
        val f = RadioLink.freq
        tvFreq.text = RadioLink.number(f)
        tvUnit.text = RadioLink.unit(f)
        tvBand.text = RadioLink.bandName(RadioLink.band, f)
        tvPs.text = RadioLink.ps
        tvRt.text = RadioLink.rt
        tvStatus.text = when {
            RadioLink.restarting -> "Rádio reiniciando…"
            RadioLink.scanning -> "Buscando…"
            RadioLink.stereo -> "Estéreo"
            !RadioLink.connected -> "Conectando ao rádio…"
            else -> ""
        }
        dial.set(f)
        renderPresets()
    }

    private var presetSig = ""
    private fun renderPresets() {
        val list = RadioLink.presets.filter { RadioLink.isFm(it.freq) == RadioLink.isFm(RadioLink.freq) || RadioLink.freq <= 0 }.take(6)
        val sig = list.joinToString { "${it.freq}" } + "/" + RadioLink.freq
        if (sig == presetSig) return
        presetSig = sig
        presetGrid.removeAllViews()
        val w = (presetGrid.width.takeIf { it > 0 } ?: dp(330)) / 2
        for (i in 0 until 6) {
            val st = list.getOrNull(i)
            val on = st != null && st.freq == RadioLink.freq
            val cell = Ui.col(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = if (on) Ui.round(pal.accentSoft(0x40), dp(14).toFloat(), dp(1), pal.accent) else Ui.round(pal.panel2, dp(14).toFloat(), dp(1), pal.line)
                setPadding(dp(14), dp(8), dp(14), dp(8))
            }
            cell.addView(Ui.text(this, "${i + 1}", 11f, if (on) pal.accent else pal.muted, Fonts.medium))
            cell.addView(Ui.text(this, if (st == null || st.freq <= 0) "vazio" else RadioLink.number(st.freq), 24f, if (st == null) pal.muted else pal.text, Fonts.light))
            if (st != null && st.name.isNotBlank()) cell.addView(Ui.text(this, st.name, 11f, pal.muted).apply { maxLines = 1 })
            cell.setOnClickListener { if (st != null && st.freq > 0 && check()) RadioLink.tune(st) }
            cell.setOnLongClickListener { if (check()) { RadioLink.savePreset(i); toast("Memória ${i + 1} gravada") }; true }
            Ui.press(cell, 0.96f)
            presetGrid.addView(cell, GridLayout.LayoutParams(GridLayout.spec(i / 2, 1f), GridLayout.spec(i % 2, 1f)).apply {
                width = w - dp(6); height = 0; setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
    }
}

/** Escala do dial com marcações e agulha; toque ou arraste para sintonizar. */
@SuppressLint("ViewConstructor")
class DialView(ctx: Context, private val pal: Palette, private val onTune: (Int) -> Unit) : View(ctx) {
    private var freq = 0
    private var drag = -1
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = ctx.dp(11).toFloat(); typeface = Fonts.regular }
    private val needle = Paint(Paint.ANTI_ALIAS_FLAG)

    fun set(f: Int) { if (drag < 0 && f != freq) { freq = f; invalidate() } }

    private fun range() = if (RadioLink.isFm(freq) || freq <= 0) 8750 to 10800 else 530 to 1710
    private fun xOf(f: Int, w: Float): Float { val (a, b) = range(); val pad = context.dp(10); return pad + (f - a).toFloat() / (b - a) * (w - 2 * pad) }
    private fun fOf(x: Float): Int {
        val (a, b) = range(); val pad = context.dp(10)
        val f = a + ((x - pad) / (width - 2 * pad)).coerceIn(0f, 1f) * (b - a)
        return (Math.round(f / 10f) * 10)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val hgt = height.toFloat()
        val base = hgt * 0.62f
        val (a, b) = range()
        val step = if (a > 3000) 50 else 10
        var f = a
        while (f <= b) {
            val major = if (a > 3000) f % 500 == 0 else f % 100 == 0
            val x = xOf(f, w)
            tick.color = if (major) pal.muted else pal.track
            tick.strokeWidth = context.dp(if (major) 1.6f else 1f).toFloat()
            val len = if (major) hgt * 0.32f else hgt * 0.16f
            c.drawLine(x, base - len, x, base, tick)
            if (major) { txt.color = pal.muted; c.drawText(if (a > 3000) "${f / 100}" else "$f", x, base + context.dp(16), txt) }
            f += step
        }
        val cur = if (drag >= 0) drag else freq
        if (cur > 0) {
            val x = xOf(cur, w)
            needle.shader = LinearGradient(x, 0f, x, base, Ui.withAlpha(pal.accent, 0x00), pal.accent, Shader.TileMode.CLAMP)
            needle.strokeWidth = context.dp(3).toFloat()
            c.drawLine(x, base - hgt * 0.55f, x, base + context.dp(2), needle)
            needle.shader = null; needle.color = pal.accent
            c.drawCircle(x, base + context.dp(2), context.dp(4).toFloat(), needle)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> { drag = fOf(e.x); parent.requestDisallowInterceptTouchEvent(true); invalidate() }
            MotionEvent.ACTION_UP -> { val f = fOf(e.x); drag = -1; freq = f; invalidate(); onTune(f) }
            MotionEvent.ACTION_CANCEL -> { drag = -1; invalidate() }
        }
        return true
    }
}
