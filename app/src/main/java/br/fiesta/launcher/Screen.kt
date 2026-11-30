package br.fiesta.launcher

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.fiesta.launcher.Ui.MATCH
import br.fiesta.launcher.Ui.WRAP

/** Base das telas internas (Rádio, Música, Telefone): mesmo topo, mesmas cores, tela cheia. */
abstract class Screen : Activity() {
    protected lateinit var pal: Palette
    protected lateinit var clock: TextView

    abstract val screenTitle: String
    abstract val icon: String
    abstract val tint: Pair<Int, Int>
    abstract fun content(): View
    open fun headerExtra(row: LinearLayout) {}

    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { Clock.tick(this@Screen); clock.text = android.text.format.DateFormat.format("HH:mm", Clock.now()); h.postDelayed(this, 15_000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pal = Palette.current(this)
        immersive()
        val root = FrameLayout(this).apply { setBackgroundColor(pal.ink) }
        // brilho discreto da cor da tela no canto
        root.addView(View(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(Ui.withAlpha(tint.first, if (pal.night) 0x30 else 0x1C), Ui.CLEAR, Ui.CLEAR))
        }, Ui.flp(MATCH, MATCH))
        val col = Ui.col(this).apply { setPadding(dp(22), dp(10), dp(22), dp(14)) }
        col.addView(header(), Ui.lp(MATCH, dp(52)))
        col.addView(content(), Ui.lp(MATCH, 0, 1f).apply { topMargin = dp(10) })
        root.addView(col, Ui.flp(MATCH, MATCH))
        setContentView(root)
    }

    private fun header(): View {
        val row = Ui.row(this)
        val back = Ui.row(this).apply {
            background = Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
            setPadding(dp(12), dp(8), dp(18), dp(8))
            addView(IconView(context, "back", pal.text), Ui.lp(dp(18), dp(18)).apply { rightMargin = dp(6) })
            addView(Ui.text(context, "Início", 14f, pal.text))
            setOnClickListener { finish() }
        }
        Ui.press(back)
        row.addView(back)
        val badge = FrameLayout(this).apply { background = Ui.diag(tint.first, tint.second, dp(10).toFloat()) }
        badge.addView(IconView(this, icon, 0xFFFFFFFF.toInt(), 1.8f), Ui.flp(dp(18), dp(18), Gravity.CENTER))
        row.addView(badge, Ui.lp(dp(34), dp(34)).apply { leftMargin = dp(16) })
        row.addView(Ui.text(this, screenTitle, 20f, pal.text, Fonts.light), Ui.lp(WRAP, WRAP).apply { leftMargin = dp(12) })
        val extra = Ui.row(this, Gravity.CENTER_VERTICAL or Gravity.END)
        headerExtra(extra)
        row.addView(extra, Ui.lp(0, WRAP, 1f))
        clock = Ui.text(this, "", 20f, pal.text, Fonts.light)
        row.addView(clock, Ui.lp(WRAP, WRAP).apply { leftMargin = dp(18) })
        return row
    }

    override fun onResume() { super.onResume(); immersive(); h.post(tick) }
    override fun onPause() { super.onPause(); h.removeCallbacks(tick) }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    /** Botão redondo com ícone. */
    protected fun roundButton(icon: String, size: Int, fill: Int, iconColor: Int, iconSize: Int = size / 2, action: () -> Unit): FrameLayout {
        val f = FrameLayout(this).apply { background = Ui.round(fill, dp(999).toFloat(), if (fill == pal.panel2) dp(1) else 0, pal.line) }
        f.addView(IconView(this, icon, iconColor), Ui.flp(dp(iconSize), dp(iconSize), Gravity.CENTER))
        f.setOnClickListener { action() }
        Ui.press(f, 0.9f)
        f.layoutParams = Ui.lp(dp(size), dp(size))
        return f
    }

    /** Pílula de texto (chip). */
    protected fun chip(text: String, active: Boolean = false, action: () -> Unit): TextView =
        Ui.text(this, text, 14f, if (active) pal.onAccent else pal.text, Fonts.medium).apply {
            background = if (active) Ui.round(pal.accent, dp(999).toFloat()) else Ui.round(pal.panel2, dp(999).toFloat(), dp(1), pal.line)
            setPadding(dp(16), dp(9), dp(16), dp(9)); gravity = Gravity.CENTER
            setOnClickListener { action() }
            Ui.press(this)
        }

    protected fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show()
}
