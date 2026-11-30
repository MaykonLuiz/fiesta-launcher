package br.fiesta.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.PathParser

val Context.density get() = resources.displayMetrics.density
fun Context.dp(v: Number): Int = (v.toFloat() * density + 0.5f).toInt()

/** Desenhos dos ícones, no mesmo traço da prévia (caixa 24 x 24). */
object Icons {
    val paths = mapOf(
        "back" to "M15 6l-6 6 6 6",
        "nav" to "M12 21s-7-6.1-7-11.5A7 7 0 0 1 19 9.5C19 14.9 12 21 12 21zM14.5 9.5a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0z",
        "video" to "M7 6h10a4 4 0 0 1 4 4v4a4 4 0 0 1-4 4H7a4 4 0 0 1-4-4v-4a4 4 0 0 1 4-4zM10.5 9.5l4 2.5-4 2.5z",
        "music" to "M9 18V5l11-2v13M9 18a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0zM20 16a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0z",
        "radio" to "M5 8h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2zM7 8l10-4M18 14a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0zM6 12h4M6 15h4",
        "phone" to "M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2",
        "car" to "M5 13l2-5a2 2 0 0 1 2-1.3h6A2 2 0 0 1 17 8l2 5M5 13h14a2 2 0 0 1 2 2v1a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-1a2 2 0 0 1 2-2zM6 18v2M18 18v2",
        "camera" to "M5 7h9a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2zM16 11l5-3v8l-5-3",
        "settings" to "M4 6h10M18 6h2M4 12h4M12 12h8M4 18h12M18 6a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM12 12a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM20 18a2 2 0 1 1-4 0 2 2 0 0 1 4 0z",
        "wifi" to "M2 9a15 15 0 0 1 20 0M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0M12 19.5h0.01",
        "bt" to "M7 7l10 10-5 4V3l5 4L7 17",
        "sun" to "M16 12a4 4 0 1 1-8 0 4 4 0 0 1 8 0zM12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4",
        "moon" to "M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z",
        "cloud" to "M8.5 12a3.5 3.5 0 0 1 6.9-.8M8 20h9a3.5 3.5 0 0 0 .5-7 5 5 0 0 0-9.6 1.6A2.8 2.8 0 0 0 8 20z",
        "prev" to "M6 5h2v14H6zM20 5v14L9 12z",
        "next" to "M16 5h2v14h-2zM4 5v14l11-7z",
        "play" to "M7 4v16l13-8z",
        "pause" to "M7 5h4v14H7zM13 5h4v14h-4z",
        "screen" to "M5 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM8 21h8M12 17v4",
        "home" to "M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z",
        "chip" to "M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2zM9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4",
        "sound" to "M4 9v6M8 6v12M12 3v18M16 7v10M20 10v4",
        "search" to "M10.5 4a6.5 6.5 0 1 1 0 13 6.5 6.5 0 0 1 0-13zM20 20l-4.8-4.8",
        "apps" to "M5 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1zM15 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1zM5 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1zM15 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z",
        "lock" to "M7 11h10a1 1 0 0 1 1 1v7a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-7a1 1 0 0 1 1-1zM8.5 11V8a3.5 3.5 0 0 1 7 0v3",
    )
    private val cache = HashMap<String, Path>()
    fun path(name: String): Path = cache.getOrPut(name) { PathParser.createPathFromPathData(paths[name] ?: paths["chip"]!!) }
    val filled = setOf("prev", "next", "play", "pause")
}

/** Ícone vetorial desenhado direto no Canvas (leve, nítido em qualquer tamanho). */
class IconView(ctx: Context, var icon: String, var color: Int, var stroke: Float = 1.7f) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val m = Matrix()
    private val tmp = Path()
    fun set(name: String, c: Int = color) { icon = name; color = c; invalidate() }
    override fun onDraw(c: Canvas) {
        val s = minOf(width, height) / 24f
        m.reset(); m.setScale(s, s); m.postTranslate((width - 24 * s) / 2, (height - 24 * s) / 2)
        tmp.reset(); Icons.path(icon).transform(m, tmp)
        paint.color = color
        if (icon in Icons.filled) { paint.style = Paint.Style.FILL } else { paint.style = Paint.Style.STROKE; paint.strokeWidth = stroke * s }
        c.drawPath(tmp, paint)
    }
}

object Ui {
    fun round(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    fun vgrad(top: Int, bottom: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
            cornerRadius = radius; if (stroke > 0) setStroke(stroke, strokeColor)
        }

    fun diag(a: Int, b: Int, radius: Float) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(a, b)).apply { cornerRadius = radius }

    /** Fundo padrão de card. */
    fun card(ctx: Context, p: Palette) = vgrad(p.panel2, p.panel, ctx.dp(18).toFloat(), ctx.dp(1), p.line)

    fun text(ctx: Context, s: CharSequence, sizeSp: Float, color: Int, tf: Typeface = Fonts.regular, spacing: Float = 0f) =
        TextView(ctx).apply {
            text = s; textSize = sizeSp; setTextColor(color); typeface = tf
            letterSpacing = spacing; includeFontPadding = false
        }

    fun label(ctx: Context, s: String, p: Palette) = text(ctx, s.uppercase(), 11f, p.muted, Fonts.medium, 0.18f)

    fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    fun flp(w: Int, h: Int, gravity: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, h, gravity)
    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun row(ctx: Context, gravity: Int = Gravity.CENTER_VERTICAL) = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; this.gravity = gravity }
    fun col(ctx: Context) = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

    /** Leve "afundar" ao tocar, sem custo de memória. */
    @SuppressLint("ClickableViewAccessibility")
    fun press(v: View, scale: Float = 0.94f) {
        v.setOnTouchListener { view, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }
            false
        }
    }

    fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)
    val CLEAR = Color.TRANSPARENT
}
