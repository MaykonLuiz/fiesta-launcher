package br.fiesta.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View

/**
 * Desenhos de linha da abertura (carroceria, painel, motor...), tirados do índice ilustrado
 * do manual do Fiesta 2011. Vêm no APK em assets/abertura.fiesta.
 *
 * Formato: "#NOME largura altura" e depois uma linha por traço, com comandos M/L/C/Z
 * em coordenadas de 0 a 1000.
 */
object Blueprint {
    class Piece(val name: String, val w: Float, val h: Float, val lines: List<Path>, val lengths: FloatArray)

    private var cache: List<Piece>? = null

    fun release() { cache = null }

    fun load(ctx: Context): List<Piece>? {
        cache?.let { return it }
        val p = runCatching { ctx.assets.open("abertura.fiesta").use { parse(it.readBytes().toString(Charsets.UTF_8)) } }
            .getOrNull()?.takeIf { it.isNotEmpty() }
        cache = p
        return p
    }

    private fun parse(text: String): List<Piece> {
        val out = ArrayList<Piece>()
        var name = ""; var w = 0f; var h = 0f
        var lines = ArrayList<Path>()
        fun close() {
            if (name.isEmpty() || lines.isEmpty()) return
            val pm = PathMeasure()
            val len = FloatArray(lines.size) { pm.setPath(lines[it], false); pm.length.coerceAtLeast(0.01f) }
            out.add(Piece(name, w, h, lines, len))
        }
        for (raw in text.lineSequence()) {
            val ln = raw.trim()
            if (ln.isEmpty()) continue
            if (ln[0] == '#') {
                close()
                val t = ln.substring(1).split(' ')
                name = t[0]; w = t.getOrNull(1)?.toFloatOrNull() ?: 1000f; h = t.getOrNull(2)?.toFloatOrNull() ?: 1000f
                lines = ArrayList()
                continue
            }
            // cada "M" começa um traço separado, para desenhar um por um
            val tk = ln.split(' ')
            var i = 0; var cur: Path? = null
            fun n() = tk[i++].toFloat()
            while (i < tk.size) {
                when (tk[i++]) {
                    "M" -> { cur = Path().also { lines.add(it) }; cur.moveTo(n(), n()) }
                    "L" -> cur?.lineTo(n(), n()) ?: run { i += 2 }
                    "C" -> cur?.cubicTo(n(), n(), n(), n(), n(), n()) ?: run { i += 6 }
                    "Z" -> cur?.close()
                }
            }
        }
        close()
        return out
    }
}

/**
 * Abertura em estilo planta técnica: as partes do Fiesta se desenham em linhas azuis,
 * cada uma com sua etiqueta, vão para os cantos, a carroceria se completa no centro
 * e é pintada de vermelho: o mesmo desenho do manual vira o carro. Toque para pular.
 */
class IntroView(
    ctx: Context,
    private val pieces: List<Blueprint.Piece>?,
    private val greeting: String,
    private val accent: Int,
    private val onDone: () -> Unit,
    private val onStart: () -> Unit = {},
) : View(ctx) {

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.light }
    private val seg = Path()
    private val pm = PathMeasure()
    private val pos = FloatArray(2)
    private var t0 = 0L
    private var done = false

    // ordem: quatro partes vão para os cantos, a carroceria fica no centro
    private val order: List<Blueprint.Piece> = pieces?.let { ps ->
        val by = ps.associateBy { it.name }
        val side = listOf("MOTOR", "PAINEL", "INSTRUMENTOS", "CARROCERIA").mapNotNull { by[it] }
        val main = by["TRASEIRA"] ?: ps.last()
        (side + ps.filter { it !in side && it != main }).take(4) + main
    } ?: emptyList()
    private val labels = mapOf("MOTOR" to "Motor", "PAINEL" to "Painel", "INSTRUMENTOS" to "Instrumentos",
        "TRASEIRA" to "Seu Fiesta", "CARROCERIA" to "Carroceria")

    // tempos (ms)
    private val hasArt = order.size >= 2
    private val start = 450L
    private val step = 850L
    private val drawMs = 750L
    private val moveMs = 520L
    private val mainDraw = 2400L       // a traseira se monta devagar: é o destaque
    private val mainStart = start + (order.size - 1) * step
    private val carIn = if (hasArt) mainStart + mainDraw + 300 else 500L
    private val paintMs = 2000L
    private val wordIn = carIn + paintMs + 200
    private val endAt = wordIn + 1700

    private val blue = 0xFF8CC8FF.toInt()
    private val bgPaint = Paint()
    private val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) }

    fun skip() { if (!done) { done = true; onDone() } }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        bgPaint.shader = RadialGradient(w / 2f, h * .45f, w * .65f, 0xFF10254A.toInt(), 0xFF040A14.toInt(), Shader.TileMode.CLAMP)
        sheet.forEach { it?.recycle() }; sheet.fill(null)
    }

    /** Área central onde cada parte se desenha, mantendo a proporção. */
    private fun centerBox(pc: Blueprint.Piece): RectF {
        val maxW = width * .5f; val maxH = height * .56f
        val s = minOf(maxW / pc.w, maxH / pc.h)
        val bw = pc.w * s; val bh = pc.h * s
        val cx = width / 2f; val cy = height * .47f
        return RectF(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2)
    }

    private fun slotBox(i: Int, pc: Blueprint.Piece): RectF {
        val sw = width * .21f; val sh = height * .3f
        val left = i % 2 == 0
        val top = i < 2
        val x0 = if (left) width * .035f else width * .965f - sw
        val y0 = if (top) height * .1f else height * .52f
        val s = minOf(sw / pc.w, sh / pc.h)
        val bw = pc.w * s; val bh = pc.h * s
        return RectF(x0 + (sw - bw) / 2, y0 + (sh - bh) / 2, x0 + (sw + bw) / 2, y0 + (sh + bh) / 2)
    }

    override fun onDraw(c: Canvas) {
        if (t0 == 0L) { t0 = SystemClock.uptimeMillis(); onStart() }   // o som começa junto com o primeiro quadro
        val t = SystemClock.uptimeMillis() - t0
        val w = width.toFloat(); val h = height.toFloat()

        c.drawRect(0f, 0f, w, h, bgPaint)
        drawGrid(c, ramp(t, 0, 600) * (1f - ramp(t, carIn, 700)))

        if (hasArt) {
            val n = order.size
            val sideFade = 1f - ramp(t, carIn + 200, 700)
            for (i in 0 until n) {
                val pc = order[i]
                val isMain = i == n - 1
                val s = start + i * step
                if (t < s) continue
                val dur = if (isMain) mainDraw else drawMs
                val prog = ramp(t, s, dur)
                val from = centerBox(pc)
                val box = if (isMain) from else lerp(from, slotBox(i, pc), ease(ramp(t, s + dur + 40, moveMs)))
                val a = if (isMain) 1f - ramp(t, carIn + paintMs - 300, 700) else sideFade
                if (isMain && t >= carIn) paint(c, from, ramp(t, carIn, paintMs))
                if (a <= 0f) continue
                if (prog < 1f) {
                    drawLive(c, i, pc, from, prog, a)
                    scan(c, from, prog, a)
                } else {
                    val bmp = bake(i, pc, from)
                    p.reset(); p.isFilterBitmap = true; p.alpha = (255 * a).toInt()
                    c.drawBitmap(bmp, null, box, p)
                    if (isMain) {   // a carroceria "acende" antes de virar o carro
                        val glow = ramp(t, s + dur, 350) * (1f - ramp(t, carIn + 200, 500))
                        if (glow > 0f) {
                            p.alpha = (110 * glow * a).toInt()
                            c.drawBitmap(bmp, null, box, p)
                        }
                    }
                }
                val la = ramp(t, s + 150, 400) * a
                if (la > 0f) label(c, labels[pc.name] ?: pc.name.lowercase().replaceFirstChar { it.uppercase() }, box, la, if (box.width() < w * .3f) 11f else 14f)
            }
        }

        if (!hasArt && t >= carIn) {   // sem desenhos: só o carro aparecendo
            val bw = width * .5f
            val box = RectF(width / 2f - bw / 2, height * .47f - bw * .321f, width / 2f + bw / 2, height * .47f + bw * .321f)
            paint(c, box, ramp(t, carIn, paintMs))
        }

        val wa = ramp(t, wordIn, 700)
        if (wa > 0f) words(c, wa, t)

        if (t >= endAt) skip()
        if (!done) postInvalidateOnAnimation()
    }

    private fun drawGrid(c: Canvas, a: Float) {
        if (a <= 0f) return
        val gap = 32 * d
        p.reset(); p.color = blue; p.strokeWidth = 1f
        p.alpha = (18 * a).toInt()
        var x = (width % gap) / 2
        while (x < width) { c.drawLine(x, 0f, x, height.toFloat(), p); x += gap }
        var y = (height % gap) / 2
        while (y < height) { c.drawLine(0f, y, width.toFloat(), y, p); y += gap }
        // cantos de enquadramento no centro, como numa folha técnica
        val r = RectF(width * .24f, height * .14f, width * .76f, height * .8f)
        val k = 18 * d
        p.alpha = (90 * a).toInt(); p.strokeWidth = 1.2f * d
        for ((cx, cy, sx, sy) in listOf(floatArrayOf(r.left, r.top, 1f, 1f), floatArrayOf(r.right, r.top, -1f, 1f),
            floatArrayOf(r.left, r.bottom, 1f, -1f), floatArrayOf(r.right, r.bottom, -1f, -1f))) {
            c.drawLine(cx, cy, cx + k * sx, cy, p); c.drawLine(cx, cy, cx, cy + k * sy, p)
        }
    }

    private val sheet = arrayOfNulls<Bitmap>(5)
    private val inked = IntArray(5)

    private fun window(k: Int, n: Int, prog: Float): Float {
        val st = .86f * k / n
        return ((prog - st) / .14f).coerceIn(0f, 1f)
    }

    private fun stroke(pass: Int, s: Float, a: Float) {
        p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        p.color = if (pass == 0) blue else 0xFFDDF0FF.toInt()
        p.alpha = ((if (pass == 0) 55 else 235) * a).toInt()
        p.strokeWidth = (if (pass == 0) 3.6f else 1.1f) * d / s
    }

    /**
     * Traços prontos vão para uma imagem da parte uma única vez; a cada quadro só os poucos
     * traços que estão sendo desenhados naquele instante são calculados, com o "lápis" na ponta.
     */
    private fun drawLive(c: Canvas, i: Int, pc: Blueprint.Piece, box: RectF, prog: Float, a: Float) {
        val bw = box.width().toInt().coerceAtLeast(1); val bh = box.height().toInt().coerceAtLeast(1)
        val bmp = sheet[i] ?: Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888).also { sheet[i] = it; inked[i] = 0 }
        val s = bmp.width / pc.w
        val n = pc.lines.size
        // passa para a imagem os traços que terminaram (em ordem, porque cada um começa depois do anterior)
        var k = inked[i]
        if (k < n && window(k, n, prog) >= 1f) {
            val bc = Canvas(bmp); bc.scale(s, s)
            val from = k
            while (k < n && window(k, n, prog) >= 1f) k++
            for (pass in 0..1) { stroke(pass, s, 1f); for (j in from until k) bc.drawPath(pc.lines[j], p) }
            inked[i] = k
        }
        p.reset(); p.isFilterBitmap = true; p.alpha = (255 * a).toInt()
        c.drawBitmap(bmp, null, box, p)
        if (k >= n) return
        c.save(); c.translate(box.left, box.top); c.scale(box.width() / pc.w, box.width() / pc.w)
        val sc = box.width() / pc.w
        stroke(1, sc, a)
        var tipsN = 0
        var j = k
        while (j < n) {
            val local = window(j, n, prog)
            if (local <= 0f) break
            pm.setPath(pc.lines[j], false)
            val len = pc.lengths[j] * local
            seg.reset(); pm.getSegment(0f, len, seg, true)
            c.drawPath(seg, p)
            if (pm.getPosTan(len, pos, null) && tipsN < 64) { tips[tipsN * 2] = pos[0]; tips[tipsN * 2 + 1] = pos[1]; tipsN++ }
            j++
        }
        p.style = Paint.Style.FILL; p.color = 0xFFFFFFFF.toInt(); p.alpha = (210 * a).toInt()
        for (q in 0 until tipsN) c.drawCircle(tips[q * 2], tips[q * 2 + 1], 1.8f * d / sc, p)
        c.restore()
    }
    private val tips = FloatArray(128)

    /** Linha de varredura descendo pela parte enquanto ela se desenha. */
    private fun scan(c: Canvas, box: RectF, prog: Float, a: Float) {
        val y = box.top + box.height() * ease(prog)
        p.reset(); p.isAntiAlias = true
        p.shader = LinearGradient(box.left - 30 * d, 0f, box.right + 30 * d, 0f,
            intArrayOf(0, 0x66BFE3FF, 0), null, Shader.TileMode.CLAMP)
        p.alpha = (255 * a * (1f - prog)).toInt()
        c.drawRect(box.left - 30 * d, y - 1f * d, box.right + 30 * d, y + 1f * d, p)
        p.shader = null
    }

    /** Parte já desenhada: termina a imagem (se faltou algum traço) e a reutiliza para mover e encolher. */
    private fun bake(i: Int, pc: Blueprint.Piece, box: RectF): Bitmap {
        if (sheet[i] == null || inked[i] < pc.lines.size) {
            val tmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            drawLive(Canvas(tmp), i, pc, box, 1f, 1f)
            tmp.recycle()
        }
        return sheet[i]!!
    }

    private fun label(c: Canvas, s: String, box: RectF, a: Float, size: Float) {
        tp.textSize = size * d; tp.letterSpacing = .18f; tp.color = 0xFFCFE6FF.toInt(); tp.alpha = (255 * a).toInt()
        val text = s.uppercase()
        val y = box.top - 10 * d
        val x = box.left
        p.reset(); p.isAntiAlias = true; p.color = accent; p.alpha = (255 * a).toInt()
        c.drawCircle(x + 3 * d, y - tp.textSize * .35f, 3 * d, p)
        c.drawText(text, x + 12 * d, y, tp)
        val tw = tp.measureText(text)
        p.color = blue; p.alpha = (110 * a).toInt(); p.strokeWidth = 1f * d
        c.drawLine(x + 12 * d + tw + 8 * d, y - tp.textSize * .35f, x + 12 * d + tw + 8 * d + 40 * d * a, y - tp.textSize * .35f, p)
    }

    /**
     * "Pinta" o desenho do manual: a versão vermelha (mesmo desenho, mesmas linhas) é revelada
     * da traseira para a frente, com uma faixa de luz na borda da tinta.
     */
    private fun paint(c: Canvas, box: RectF, pr: Float) {
        if (pr <= 0f) return
        val bmp = ManualCar.bitmap(context) ?: return
        val dst = ManualCar.dest(box)
        val e = ease(pr)
        val soft = dst.width() * .26f
        val edge = dst.left - soft + (dst.width() + soft * 2) * e
        c.saveLayer(dst, null)
        p.reset(); p.isFilterBitmap = true
        c.drawBitmap(bmp, null, dst, p)
        mask.shader = LinearGradient(edge - soft, 0f, edge, 0f, 0xFF000000.toInt(), 0, Shader.TileMode.CLAMP)
        c.drawRect(dst, mask)
        c.restore()
        if (pr < 1f) {   // faixa de luz passando
            p.reset(); p.isAntiAlias = true
            p.shader = LinearGradient(edge - soft * .6f, 0f, edge, 0f, intArrayOf(0, Ui.withAlpha(0xFFFFFFFF.toInt(), (70 * (1f - pr)).toInt()), 0), null, Shader.TileMode.CLAMP)
            c.drawRect(edge - soft * .6f, dst.top, edge, dst.bottom, p)
            p.shader = null
        }
        // linha de luz no chão
        val lw = width * .46f * e
        p.reset(); p.isAntiAlias = true
        p.shader = LinearGradient(width / 2f - lw / 2, 0f, width / 2f + lw / 2, 0f, intArrayOf(0, accent, 0), null, Shader.TileMode.CLAMP)
        c.drawRect(width / 2f - lw / 2, dst.bottom + 2 * d, width / 2f + lw / 2, dst.bottom + 4 * d, p)
        p.shader = null
    }

    private fun words(c: Canvas, a: Float, t: Long) {
        val y = height * .9f
        tp.textAlign = Paint.Align.CENTER
        tp.typeface = Fonts.light; tp.textSize = 30 * d; tp.color = 0xFFF4F6FA.toInt(); tp.alpha = (255 * a).toInt()
        tp.letterSpacing = .7f - .5f * ease(ramp(t, wordIn, 1100))
        c.drawText("FIESTA", width / 2f, y, tp)
        val ga = ramp(t, wordIn + 450, 600)
        if (ga > 0f) {
            tp.typeface = Fonts.regular; tp.textSize = 13 * d; tp.letterSpacing = .14f; tp.color = 0xFFA0A5B0.toInt(); tp.alpha = (255 * ga).toInt()
            c.drawText(greeting.uppercase(), width / 2f, height - 12 * d, tp)
        }
        tp.textAlign = Paint.Align.LEFT; tp.typeface = Fonts.light
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        done = true
        sheet.forEach { it?.recycle() }; sheet.fill(null)
    }

    private fun ramp(t: Long, at: Long, dur: Long) = ((t - at).toFloat() / dur).coerceIn(0f, 1f)
    private fun ease(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
    private fun lerp(a: RectF, b: RectF, f: Float) = RectF(a.left + (b.left - a.left) * f, a.top + (b.top - a.top) * f,
        a.right + (b.right - a.right) * f, a.bottom + (b.bottom - a.bottom) * f)
}
