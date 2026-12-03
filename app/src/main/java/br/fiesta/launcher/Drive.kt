package br.fiesta.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import java.util.Locale

/**
 * Estrada em 3D até o horizonte com o Fiesta Sedan vermelho visto de trás, e pontos turísticos do
 * Espírito Santo no horizonte (Convento da Penha, Terceira Ponte, Pedra Azul, Farol de Santa Luzia).
 * A estrada corre conforme a velocidade do GPS e faz curva quando o carro muda de direção.
 * Sem posição do GPS, roda uma demonstração (e avisa).
 * Serve no cartão pequeno da tela inicial e no cartão maior da tela do Carro (OBD2).
 * Anima só enquanto está na tela; parado, quase não redesenha.
 */
class DriveView(ctx: Context, private val night: Boolean, private val corner: Float = 0f, private val hud: Boolean = false) : View(ctx) {
    /** true quando ainda não há posição do GPS e a estrada está em demonstração. */
    var demo = true; private set

    private val d = ctx.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val flat = Paint()                              // grama: sem antisserrilhado, mais rápido
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }

    private var visible = false
    private var lastFrame = 0L
    private var travel = 0f          // quanto a estrada já andou (em "segmentos")
    private var curve = 0f           // curva atual (-1 esquerda .. 1 direita)
    private var target = 0f
    private var hills = 0f           // deslocamento do horizonte (paralaxe)
    private var shownSpeed = 0f
    private var demoSince = 0L
    private var brake = false
    private var lastFixTime = 0L
    private var lastBearing = Float.NaN

    // cores
    private val grassA = if (night) 0xFF0E2A1C.toInt() else 0xFF4E9A3E.toInt()
    private val grassB = if (night) 0xFF0B2317.toInt() else 0xFF468C37.toInt()
    private val roadA = if (night) 0xFF2B2F37.toInt() else 0xFF5A606B.toInt()
    private val roadB = if (night) 0xFF272B32.toInt() else 0xFF545A64.toInt()
    private val curbA = 0xFFD7263A.toInt()
    private val curbB = 0xFFF2F2F2.toInt()
    private val paint = 0xFFF5F5F5.toInt()
    private val fog = if (night) 0xFF2A1E48.toInt() else 0xFFF3D2B4.toInt()
    private val skyTop = if (night) 0xFF060A18.toInt() else 0xFF4F86D1.toInt()
    private val skyLow = if (night) 0xFF2A1E48.toInt() else 0xFFF3D2B4.toInt()
    private val hillFar = if (night) 0xFF1B1836.toInt() else 0xFF9DB4C2.toInt()
    private val land = if (night) 0xFF201C3E.toInt() else 0xFF7F9AAB.toInt()       // silhueta dos pontos turísticos
    private val landLit = if (night) 0xFF8D88B5.toInt() else 0xFFF2EEE6.toInt()    // paredes brancas (convento, farol)
    private val hillNear = if (night) 0xFF13142A.toInt() else 0xFF6D8E83.toInt()

    private var skyShader: Shader? = null
    private var skyKey = 0
    private val hillPath = Path()
    private val lp = Path()
    private val clip = Path()

    init { setLayerType(LAYER_TYPE_HARDWARE, null) }

    override fun onWindowVisibilityChanged(v: Int) {
        super.onWindowVisibilityChanged(v)
        visible = v == VISIBLE
        lastFrame = 0L
        if (visible) invalidate()
    }

    override fun onDetachedFromWindow() { visible = false; super.onDetachedFromWindow() }

    private fun mix(a: Int, b: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f); val v = 1 - u
        return (0xFF shl 24) or
            ((((a shr 16) and 0xFF) * v + ((b shr 16) and 0xFF) * u).toInt() shl 16) or
            ((((a shr 8) and 0xFF) * v + ((b shr 8) and 0xFF) * u).toInt() shl 8) or
            (((a and 0xFF) * v + (b and 0xFF) * u).toInt())
    }

    private fun readGps(dt: Float, now: Long) {
        val fix = Trip.lastFix
        demo = fix == null || !Trip.hasFix
        if (demo) {
            // demonstração: anda a 50 km/h e faz curvas suaves
            shownSpeed += (50f - shownSpeed) * minOf(1f, dt)
            target = (Math.sin(now / 5200.0) * 0.55 + Math.sin(now / 2300.0) * 0.2).toFloat()
            brake = false
            return
        }
        val sp = Trip.speedKmh.toFloat()
        brake = sp < 2f || sp < shownSpeed - 3f
        shownSpeed += (sp - shownSpeed) * minOf(1f, dt * 2f)
        if (fix!!.time != lastFixTime) {
            val dtFix = if (lastFixTime == 0L) 1f else ((fix.time - lastFixTime) / 1000f).coerceIn(0.5f, 5f)
            if (fix.hasBearing() && sp > 6f) {
                if (!lastBearing.isNaN()) {
                    var delta = fix.bearing - lastBearing
                    if (delta > 180) delta -= 360
                    if (delta < -180) delta += 360
                    target = (delta / dtFix / 22f).coerceIn(-1f, 1f)        // ~22°/s = curva bem fechada
                }
                lastBearing = fix.bearing
            } else target = 0f
            lastFixTime = fix.time
        }
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1000f).coerceAtMost(0.1f)
        lastFrame = now
        readGps(dt, now)
        curve += (target - curve) * minOf(1f, dt * 1.2f)
        travel += dt * shownSpeed / 3.6f * 0.32f

        val w = width.toFloat(); val h = height.toFloat()
        if (w < 10 || h < 10) return
        hills -= (0.004f + curve * 0.006f) * dt * shownSpeed * w      // o horizonte corre para trás com o carro

        if (corner > 0) { clip.rewind(); clip.addRoundRect(RectF(0f, 0f, w, h), corner, corner, Path.Direction.CW); c.save(); c.clipPath(clip) }

        val hor = h * 0.42f
        drawSky(c, w, hor, now)
        val carW = minOf(w * 0.58f, h * 0.68f)
        val carX = w * 0.42f
        val base = h - h * 0.05f
        drawRoad(c, w, h, hor, carX, base)

        // faróis iluminando a pista à frente (à direita, para onde o carro vai)
        if (night) {
            val fx = carX + carW * 0.75f; val fy = base - carW * 0.3f
            p.color = -0x1000000; p.shader = RadialGradient(fx, fy, carW * 0.8f, 0x40FFF1C8, 0x00FFF1C8, Shader.TileMode.CLAMP)
            c.drawOval(RectF(fx - carW * 0.8f, fy - carW * 0.22f, fx + carW * 0.8f, fy + carW * 0.22f), p)
            p.shader = null
        }

        // o carro: inclina um pouco na curva e balança de leve andando
        val moving = shownSpeed > 2f
        val bob = if (moving) (Math.sin(now / 90.0) * 0.004 * carW).toFloat() else 0f
        c.save()
        c.translate(carX, base + bob)
        c.rotate(-curve * 1.5f)
        ManualCar.draw(context, c, carW, brake, night)
        c.restore()

        if (hud) drawHud(c, w, h)
        else if (demo) {
            txt.textAlign = Paint.Align.CENTER; txt.textSize = minOf(11 * d, w / 18f); txt.alpha = 220
            txt.setShadowLayer(4 * d, 0f, d, 0x99000000.toInt())
            c.drawText(if (Trip.source == "OBD2") "Sem GPS · velocidade pelo OBD2" else Trip.gpsShort(), w / 2, txt.textSize + 8 * d, txt)
        }

        if (corner > 0) c.restore()

        if (!visible) return
        val animating = moving || Math.abs(curve - target) > 0.01f
        // Central quente (o processador chega a 100 °C e diminui a velocidade): poupa trabalho.
        // Andando de verdade: 25 quadros/s na tela Carro e 20 no cartão. Sem GPS: demonstração a 12 quadros/s
        // por 20 s e depois para (só confere a cada 1 s se o GPS voltou).
        if (!demo) demoSince = 0L else if (demoSince == 0L) demoSince = now
        val idleDemo = demo && now - demoSince > 20_000
        postInvalidateDelayed(when {
            !animating || idleDemo -> 1000L
            demo -> 80L
            hud -> 40L
            else -> 50L
        })
    }

    /** Velocidade, km e tempo por cima da animação (cartão do Carro). */
    private fun drawHud(c: Canvas, w: Float, h: Float) {
        txt.setShadowLayer(6 * d, 0f, d, 0xAA000000.toInt()); txt.alpha = 255
        txt.textAlign = Paint.Align.LEFT; txt.typeface = Fonts.thin; txt.textSize = 44 * d
        val x = 16 * d
        c.drawText(Trip.speedKmh.toString(), x, h - 26 * d, txt)
        txt.typeface = Fonts.medium; txt.textSize = 10 * d; txt.letterSpacing = 0.2f
        c.drawText("KM/H", x + 2 * d, h - 12 * d, txt); txt.letterSpacing = 0f
        txt.typeface = Fonts.regular; txt.textAlign = Paint.Align.RIGHT; txt.textSize = 14 * d
        val s = Trip.seconds
        c.drawText(String.format(Locale("pt", "BR"), "%.1f km", Trip.meters / 1000.0), w - 16 * d, h - 30 * d, txt)
        txt.textSize = 12 * d; txt.alpha = 210
        c.drawText(String.format(Locale.US, "%d:%02d", s / 3600, (s / 60) % 60) + if (Trip.avgKmh > 0) " · média ${Trip.avgKmh}" else "", w - 16 * d, h - 13 * d, txt)
        txt.alpha = 255
        if (demo) {
            txt.textAlign = Paint.Align.CENTER; txt.textSize = 11 * d
            c.drawText(if (Trip.source == "OBD2") "Sem GPS · velocidade pelo OBD2" else "Demonstração · " + Trip.gpsText(), w / 2, 20 * d, txt)
        }
    }

    // ------------------------------------------------------------------ estrada
    /** Faixa vertical da estrada: bordas esquerda/direita ponto a ponto, desenhada como um polígono só. */
    // ---- estrada vista de lado (3/4): sobe da esquerda para a direita até um ponto de fuga fora da tela,
    // no mesmo ângulo do carro do manual. z = distância à frente (1 = onde está o carro), u = posição
    // atravessando a pista (0 = chão do carro, negativo = lado de lá).
    private var vpX = 0f; private var vpY = 0f; private var qx = 0f; private var qy = 0f; private var hw = 1f
    private fun sx(z: Float) = vpX + (qx - vpX) / z
    private fun sy(z: Float, u: Float) = vpY + (qy + u * hw - vpY) / z
    private val quad = Path()
    private val fogP = Paint(Paint.ANTI_ALIAS_FLAG)
    private var fogKey = 0f

    private fun band(c: Canvas, z0: Float, z1: Float, u0: Float, u1: Float, color: Int) {
        quad.rewind()
        quad.moveTo(sx(z0), sy(z0, u0)); quad.lineTo(sx(z1), sy(z1, u0))
        quad.lineTo(sx(z1), sy(z1, u1)); quad.lineTo(sx(z0), sy(z0, u1)); quad.close()
        p.color = color; c.drawPath(quad, p)
    }

    private fun drawRoad(c: Canvas, w: Float, h: Float, hor: Float, carX: Float, carY: Float) {
        vpX = carX + 1.5f * h; vpY = hor
        qx = carX; qy = carY; hw = h * 0.12f
        val uSky = (vpY - qy) / hw                      // u que cai exatamente no horizonte
        val zMin = ((vpX - qx) / (vpX + 0.25f * w)).coerceAtLeast(0.05f)
        val zMax = 14f
        val seg = 0.3f
        val far = 400f
        p.shader = null; p.style = Paint.Style.FILL
        // fundo: grama, acostamentos, pista e faixas inteiros; depois só os trechos alternados por cima
        flat.color = grassA; c.drawRect(0f, hor, w, h, flat)
        band(c, zMin, far, -2.18f, -2.0f, curbB); band(c, zMin, far, 0.55f, 0.73f, curbB)
        band(c, zMin, far, -2.0f, 0.55f, roadA)
        val f = travel - Math.floor(travel.toDouble()).toFloat()
        val base = Math.floor(travel.toDouble()).toInt()
        var i = (zMax / seg).toInt() + 1
        while (true) {
            val z0 = ((i - f) * seg).coerceAtLeast(zMin); val z1 = ((i + 1 - f) * seg).coerceAtMost(zMax)
            if (z1 <= zMin) break
            if (z0 < z1 && (i + base) % 2 == 0) {
                band(c, z0, z1, uSky, -2.18f, grassB); band(c, z0, z1, 0.73f, 8f, grassB)
                band(c, z0, z1, -2.18f, -2.0f, curbA); band(c, z0, z1, 0.55f, 0.73f, curbA)
                band(c, z0, z1, -2.0f, 0.55f, roadB)
                band(c, z0, z1, -0.75f, -0.69f, paint)                         // faixa tracejada do meio
            }
            i--
        }
        band(c, zMin, far, -1.9f, -1.86f, paint); band(c, zMin, far, 0.42f, 0.46f, paint)   // linhas de borda
        // névoa perto do ponto de fuga: o fundo some suave no horizonte
        val r = (vpX - qx) * 1.15f
        if (fogKey != r + vpX) {
            fogP.shader = RadialGradient(vpX, vpY, r, intArrayOf(fog, Ui.withAlpha(fog, 0xC0), Ui.withAlpha(fog, 0)),
                floatArrayOf(0f, .35f, 1f), Shader.TileMode.CLAMP)
            fogKey = r + vpX
        }
        c.drawRect(0f, hor, w, h, fogP)
    }

    // ------------------------------------------------------------------ céu e horizonte
    private fun drawSky(c: Canvas, w: Float, hor: Float, now: Long) {
        if (skyShader == null || skyKey != hor.toInt()) {
            skyShader = LinearGradient(0f, 0f, 0f, hor, skyTop, skyLow, Shader.TileMode.CLAMP); skyKey = hor.toInt()
        }
        p.color = -0x1000000; p.shader = skyShader; c.drawRect(0f, 0f, w, hor + 1, p); p.shader = null
        // sol (dia) ou lua (noite), com brilho
        val sx = w * 0.8f + hills * 0.08f; val sy = hor * (if (night) 0.3f else 0.45f)
        val r = hor * 0.1f
        p.color = -0x1000000; p.shader = RadialGradient(sx, sy, r * 4, if (night) 0x30C9D6FF else 0x66FFE2A8, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawCircle(sx, sy, r * 4, p); p.shader = null
        p.color = if (night) 0xFFE4E8F5.toInt() else 0xFFFFF0C8.toInt(); c.drawCircle(sx, sy, r, p)
        if (night) {
            p.color = 0xAAFFFFFF.toInt()
            for (i in 0 until 40) {
                val x = ((i * 137.5f / 1024f * w + hills * 0.05f) % w + w) % w
                val yy = (i * 53f / 450f * hor) % (hor * 0.75f)
                c.drawCircle(x, yy, if (i % 5 == 0) 1.3f * d else 0.7f * d, p)
            }
        }
        drawHills(c, w, hor, hor * 0.12f, hills * 0.25f, 0.011f, hillFar)
        drawLandmarks(c, w, hor, hills * 0.35f, now)
        drawHills(c, w, hor, hor * 0.06f, hills * 0.6f, 0.019f, hillNear)
    }

    private fun drawHills(c: Canvas, w: Float, hor: Float, amp: Float, shift: Float, freq: Float, color: Int) {
        hillPath.rewind(); hillPath.moveTo(0f, hor + 1)
        var x = 0f
        val step = maxOf(4f, w / 120f)
        while (x <= w + step) {
            val k = (x - shift) / w * 1024f
            val y = hor - amp * (0.55f + 0.3f * Math.sin(k * freq.toDouble()).toFloat() + 0.15f * Math.sin(k * freq * 2.7 + 1.3).toFloat())
            hillPath.lineTo(x, y); x += step
        }
        hillPath.lineTo(w, hor + 1); hillPath.close()
        p.color = color; c.drawPath(hillPath, p)
    }

    /**
     * Pontos turísticos do ES num panorama que dá a volta (1,9 larguras de tela) e anda com as curvas.
     * Desenhados como silhuetas, com detalhes claros de dia e luzes à noite.
     */
    private fun drawLandmarks(c: Canvas, w: Float, hor: Float, shift: Float, now: Long) {
        val pano = w * 1.9f
        val s = hor * 1.2f                                  // escala: proporcional à altura do céu
        fun at(f: Float): Float { var x = (f * pano + shift) % pano; if (x < 0) x += pano; return x - w * 0.3f }
        pedraAzul(c, at(0.05f), hor, s)
        convento(c, at(0.33f), hor, s)
        ponte(c, at(0.55f), hor, s, w)
        farol(c, at(0.86f), hor, s, now)
    }

    /** Pedra Azul (Domingos Martins): pedra alta e arredondada, com a "pedra do lagarto" no ombro. */
    private fun pedraAzul(c: Canvas, x: Float, hor: Float, s: Float) {
        if (x < -s * 0.6f || x > width + s * 0.6f) return
        lp.rewind()
        lp.moveTo(x - 0.5f * s, hor)
        lp.cubicTo(x - 0.32f * s, hor - 0.08f * s, x - 0.26f * s, hor - 0.12f * s, x - 0.2f * s, hor - 0.2f * s)
        lp.cubicTo(x - 0.17f * s, hor - 0.42f * s, x + 0.03f * s, hor - 0.47f * s, x + 0.09f * s, hor - 0.34f * s)
        lp.cubicTo(x + 0.11f * s, hor - 0.3f * s, x + 0.12f * s, hor - 0.27f * s, x + 0.15f * s, hor - 0.25f * s)
        lp.cubicTo(x + 0.19f * s, hor - 0.27f * s, x + 0.23f * s, hor - 0.24f * s, x + 0.23f * s, hor - 0.2f * s)    // lagarto
        lp.cubicTo(x + 0.3f * s, hor - 0.12f * s, x + 0.4f * s, hor - 0.06f * s, x + 0.55f * s, hor)
        lp.close()
        p.color = land; c.drawPath(lp, p)
        // brilho na face da pedra (de dia ela fica azulada)
        if (!night) {
            p.color = -0x1000000; p.shader = LinearGradient(x - 0.15f * s, 0f, x + 0.1f * s, 0f, 0x00FFFFFF, 0x22B8D4FF, Shader.TileMode.CLAMP)
            c.drawPath(lp, p); p.shader = null
        }
    }

    /** Convento da Penha (Vila Velha): morro de pedra com o convento branco no alto. */
    private fun convento(c: Canvas, x: Float, hor: Float, s: Float) {
        if (x < -s * 0.6f || x > width + s * 0.6f) return
        lp.rewind()
        lp.moveTo(x - 0.42f * s, hor)
        lp.cubicTo(x - 0.25f * s, hor - 0.05f * s, x - 0.16f * s, hor - 0.2f * s, x - 0.09f * s, hor - 0.27f * s)
        lp.lineTo(x + 0.1f * s, hor - 0.28f * s)
        lp.cubicTo(x + 0.16f * s, hor - 0.2f * s, x + 0.26f * s, hor - 0.06f * s, x + 0.45f * s, hor)
        lp.close()
        p.color = land; c.drawPath(lp, p)
        // convento: corpo, telhado, igreja com torre
        val top = hor - 0.275f * s
        p.color = landLit
        c.drawRect(x - 0.075f * s, top - 0.045f * s, x + 0.085f * s, top + 0.004f * s, p)
        c.drawRect(x - 0.06f * s, top - 0.085f * s, x - 0.025f * s, top - 0.04f * s, p)                 // torre
        lp.rewind(); lp.moveTo(x - 0.065f * s, top - 0.085f * s); lp.lineTo(x - 0.0425f * s, top - 0.11f * s)
        lp.lineTo(x - 0.02f * s, top - 0.085f * s); lp.close(); c.drawPath(lp, p)                       // ponta da torre
        p.color = if (night) 0xFF5A4E7A.toInt() else 0xFFB5543E.toInt()                                 // telhado
        c.drawRect(x - 0.02f * s, top - 0.055f * s, x + 0.09f * s, top - 0.044f * s, p)
        if (night) { p.color = 0xFFFFD98A.toInt(); for (i in 0 until 4) c.drawRect(x + (-0.01f + i * 0.025f) * s, top - 0.03f * s, x + (-0.003f + i * 0.025f) * s, top - 0.02f * s, p) }
    }

    /** Terceira Ponte (Vitória–Vila Velha): tabuleiro longo que sobe até o vão central alto, com pilares. */
    private fun ponte(c: Canvas, x: Float, hor: Float, s: Float, w: Float) {
        val half = 0.95f * s
        if (x < -half || x > width + half) return
        fun deckY(t: Float): Float { val u = (t - x) / half; return hor - (0.035f + 0.16f * (1 - u * u).coerceAtLeast(0f)) * s }
        p.color = land
        // pilares
        val n = 12
        for (i in 0..n) {
            val px = x - half + i * (2 * half / n)
            val pw = if (Math.abs(i - n / 2) <= 1) 0.022f * s else 0.012f * s
            c.drawRect(px - pw / 2, deckY(px), px + pw / 2, hor, p)
        }
        // tabuleiro
        lp.rewind()
        var t = x - half
        lp.moveTo(t, deckY(t))
        val step = half / 30
        while (t <= x + half) { lp.lineTo(t, deckY(t)); t += step }
        t = x + half
        while (t >= x - half) { lp.lineTo(t, deckY(t) + 0.022f * s); t -= step }
        lp.close(); c.drawPath(lp, p)
        // luzes à noite
        if (night) {
            p.color = 0xFFFFD27A.toInt()
            var q = x - half + step
            while (q < x + half) { c.drawCircle(q, deckY(q) - 0.004f * s, maxOf(0.8f, 0.006f * s), p); q += step * 2 }
        }
    }

    /** Farol de Santa Luzia (Vila Velha): torre branca sobre as pedras; à noite, o facho gira. */
    private fun farol(c: Canvas, x: Float, hor: Float, s: Float, now: Long) {
        if (x < -s * 0.6f || x > width + s * 0.6f) return
        lp.rewind()
        lp.moveTo(x - 0.22f * s, hor)
        lp.cubicTo(x - 0.15f * s, hor - 0.07f * s, x + 0.1f * s, hor - 0.09f * s, x + 0.24f * s, hor)
        lp.close()
        p.color = land; c.drawPath(lp, p)
        val baseY = hor - 0.075f * s
        lp.rewind()
        lp.moveTo(x - 0.03f * s, baseY); lp.lineTo(x - 0.019f * s, baseY - 0.17f * s)
        lp.lineTo(x + 0.019f * s, baseY - 0.17f * s); lp.lineTo(x + 0.03f * s, baseY); lp.close()
        p.color = landLit; c.drawPath(lp, p)
        p.color = land
        c.drawRect(x - 0.026f * s, baseY - 0.07f * s, x + 0.026f * s, baseY - 0.055f * s, p)                   // faixa
        c.drawRect(x - 0.028f * s, baseY - 0.185f * s, x + 0.028f * s, baseY - 0.17f * s, p)                   // varanda
        val ly = baseY - 0.2f * s
        p.color = if (night) 0xFFFFE9A8.toInt() else 0xFF5C6E7A.toInt()
        c.drawRect(x - 0.014f * s, ly, x + 0.014f * s, baseY - 0.185f * s, p)                                  // lanterna
        p.color = land
        lp.rewind(); lp.moveTo(x - 0.018f * s, ly); lp.lineTo(x, ly - 0.02f * s); lp.lineTo(x + 0.018f * s, ly); lp.close(); c.drawPath(lp, p)
        if (night) {
            val cy = ly + 0.007f * s
            p.color = -0x1000000; p.shader = RadialGradient(x, cy, 0.08f * s, 0x99FFE9A8.toInt(), 0x00FFE9A8, Shader.TileMode.CLAMP)
            c.drawCircle(x, cy, 0.08f * s, p); p.shader = null
            // facho girando
            val a = (now % 6000L) / 6000.0 * 2 * Math.PI
            val len = 0.9f * s * Math.cos(a).toFloat()
            val spread = 0.03f * s
            lp.rewind(); lp.moveTo(x, cy); lp.lineTo(x + len, cy - spread); lp.lineTo(x + len, cy + spread); lp.close()
            p.color = -0x1000000; p.shader = LinearGradient(x, cy, x + len, cy, 0x55FFE9A8, 0x00FFE9A8, Shader.TileMode.CLAMP)
            c.drawPath(lp, p); p.shader = null
        }
    }
}

/**
 * O Fiesta do índice ilustrado do manual (traseira 3/4), pintado de vermelho no PC a partir das
 * mesmas linhas usadas na abertura. A imagem tem margem para a sombra no chão.
 */
object ManualCar {
    // medidas do desenho original (largura 2000) e das margens da imagem
    private const val SRC_W = 2000f; private const val SRC_H = 1285f
    private const val PL = 60f; private const val PT = 20f; private const val PR = 60f; private const val PB = 90f
    private var bmp: android.graphics.Bitmap? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val night = android.graphics.LightingColorFilter(0xFF9C9CB8.toInt(), 0)

    fun release() { bmp = null }      // o Android recolhe; a imagem é lida de novo quando precisar

    fun bitmap(ctx: Context): android.graphics.Bitmap? {
        bmp?.let { return it }
        bmp = runCatching { android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.fiesta_manual) }.getOrNull()
        return bmp
    }

    /** Onde desenhar a imagem para que o carro ocupe exatamente [box] (a área das linhas). */
    fun dest(box: RectF): RectF {
        val k = box.width() / SRC_W
        return RectF(box.left - PL * k, box.top - PT * k, box.right + PR * k, box.bottom + PB * k)
    }

    /** Desenha com o chão (pneu traseiro) na origem e o carro centrado; [w] = largura do carro. */
    fun draw(ctx: Context, c: Canvas, w: Float, brake: Boolean, isNight: Boolean) {
        val b = bitmap(ctx) ?: return
        val k = w / SRC_W
        val box = RectF(-w / 2, -SRC_H * k, w / 2, 0f)
        p.colorFilter = if (isNight) night else null
        c.drawBitmap(b, null, dest(box), p)
        p.colorFilter = null
        if (brake) {   // luz de freio acesa na lanterna
            val cx = box.left + 650 * k; val cy = box.top + 770 * k; val r = 260 * k
            p.shader = RadialGradient(cx, cy, r, 0xC0FF2A2A.toInt(), 0x00FF2A2A, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r, p); p.shader = null
        }
    }
}
