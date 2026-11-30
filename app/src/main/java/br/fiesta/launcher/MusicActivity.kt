package br.fiesta.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import br.fiesta.launcher.Ui.MATCH
import br.fiesta.launcher.Ui.WRAP

/** Música do Bluetooth em tela cheia, com atalhos para Spotify e USB. */
class MusicActivity : Screen() {
    override val screenTitle = "Música"
    override val icon = "music"
    override val tint = 0xFFFF6FAE.toInt() to 0xFF8A2BE2.toInt()

    private lateinit var tvTitle: TextView
    private lateinit var tvArtist: TextView
    private lateinit var tvHint: TextView
    private lateinit var pp: IconView
    private lateinit var bars: BarsView
    private val listener: () -> Unit = { render() }

    override fun content(): View {
        val row = Ui.row(this, Gravity.TOP)

        // capa: degradê da cor da música com barras animadas
        val cover = FrameLayout(this).apply { background = Ui.diag(tint.first, tint.second, dp(26).toFloat()); elevation = dp(8).toFloat() }
        cover.addView(IconView(this, "music", 0x40FFFFFF, 1.2f), Ui.flp(dp(150), dp(150), Gravity.CENTER))
        bars = BarsView(this)
        cover.addView(bars, Ui.flp(MATCH, dp(70), Gravity.BOTTOM).apply { setMargins(dp(26), 0, dp(26), dp(24)) })
        row.addView(cover, Ui.lp(dp(400), MATCH))

        val info = Ui.col(this).apply { setPadding(dp(34), dp(10), dp(6), dp(4)) }
        info.addView(Ui.label(this, "Tocando pelo Bluetooth", pal))
        tvTitle = Ui.text(this, "", 38f, pal.text, Fonts.light).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        info.addView(tvTitle, Ui.lp(MATCH, WRAP).apply { topMargin = dp(14) })
        tvArtist = Ui.text(this, "", 18f, pal.muted).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        info.addView(tvArtist, Ui.lp(MATCH, WRAP).apply { topMargin = dp(8) })
        tvHint = Ui.text(this, "", 13f, pal.muted)
        info.addView(tvHint, Ui.lp(MATCH, WRAP).apply { topMargin = dp(10) })
        info.addView(View(this), Ui.lp(1, 0, 1f))

        val ctr = Ui.row(this)
        ctr.addView(roundButton("prev", 64, pal.panel2, pal.text) { key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) })
        val play = FrameLayout(this).apply { background = Ui.round(pal.accent, dp(999).toFloat()); elevation = dp(6).toFloat() }
        pp = IconView(this, "play", pal.onAccent)
        play.addView(pp, Ui.flp(dp(34), dp(34), Gravity.CENTER))
        play.setOnClickListener { NowPlaying.playing = !NowPlaying.playing; render(); key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
        Ui.press(play, 0.9f)
        ctr.addView(play, Ui.lp(dp(88), dp(88)).apply { leftMargin = dp(22); rightMargin = dp(22) })
        ctr.addView(roundButton("next", 64, pal.panel2, pal.text) { key(KeyEvent.KEYCODE_MEDIA_NEXT) })
        info.addView(ctr)

        info.addView(View(this), Ui.lp(1, dp(22)))
        info.addView(Ui.label(this, "Outras fontes", pal))
        val src = Ui.row(this)
        for ((label, pkg) in listOf("Spotify" to Apps.SPOTIFY, "Pendrive USB" to Apps.USB_MUSIC, "Player de fábrica" to Apps.BT_MUSIC)) {
            src.addView(chip(label) { Apps.open(this, pkg, name = label) }, Ui.lp(WRAP, WRAP).apply { rightMargin = dp(8) })
        }
        info.addView(src, Ui.lp(MATCH, WRAP).apply { topMargin = dp(10) })
        row.addView(info, Ui.lp(0, MATCH, 1f))
        return row
    }

    private fun key(code: Int) { Apps.mediaKey(this, code); window.decorView.postDelayed({ NowPlaying.ask(this) }, 700) }

    override fun onResume() {
        super.onResume()
        BtLink.connect(this)
        NowPlaying.listen(listener)
        NowPlaying.ask(this)
        render()
    }

    override fun onPause() { super.onPause(); NowPlaying.unlisten(listener); bars.running = false }

    private fun render() {
        val has = NowPlaying.title.isNotEmpty()
        tvTitle.text = if (has) NowPlaying.title else "Nada tocando agora"
        tvArtist.text = if (has) NowPlaying.artist.ifEmpty { "Artista desconhecido" } else "Conecte o celular pelo Bluetooth e dê play"
        tvHint.text = if (has) "" else "O nome da música aparece aqui assim que o celular enviar."
        pp.set(if (NowPlaying.playing) "pause" else "play")
        bars.running = NowPlaying.playing
    }
}

/** Barras de equalizador decorativas (só animam enquanto toca). */
@SuppressLint("ViewConstructor")
class BarsView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt() }
    private val r = RectF()
    private val n = 18
    private val seed = FloatArray(n) { (it * 37 % 11) / 11f }
    var running = false
        set(v) { field = v; invalidate() }

    override fun onDraw(c: Canvas) {
        val w = width / n.toFloat(); val t = System.currentTimeMillis() / 260.0
        for (i in 0 until n) {
            val amp = if (running) (0.25 + 0.75 * Math.abs(Math.sin(t + seed[i] * 6.0 + i * 0.5))).toFloat() else 0.12f + seed[i] * 0.1f
            val bh = height * amp
            r.set(i * w + w * 0.22f, height - bh, (i + 1) * w - w * 0.22f, height.toFloat())
            c.drawRoundRect(r, w * 0.3f, w * 0.3f, p)
        }
        if (running) postInvalidateDelayed(60)
    }
}
