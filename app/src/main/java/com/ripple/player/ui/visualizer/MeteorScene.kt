package com.ripple.player.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.ripple.player.audio.AudioFrame
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Where the meteor falls. */
enum class MeteorStyle(val title: String) {
    NIGHT("Night Side"), DAWN("Dawn Limb"), STORM("Over the Storm");

    companion object {
        fun fromName(name: String?) = entries.firstOrNull { it.name == name } ?: NIGHT
    }
}

/**
 * A shooting star falling toward Earth, drawn like an anime sky: a painted sky and cel-shaded
 * Earth (painted once), a glowing head with a layered trail, sparkles, and a smoke plume when
 * it bursts. Everything is laid out in a 700 x 700 space that covers the view.
 *
 *  - bass: how hot it burns and how long the trail is;  kick: shock ring, speed lines, a shake;
 *  - snare: a piece breaks off (over the storm, lightning flashes in the clouds);
 *  - hi-hats: sparkles in the trail, twinkling stars;  brightness: the trail's colour;
 *  - mids/vocals: the green airglow above the Earth.
 * Each fall lasts 14.5 s of playing time (sooner on a big drop) and ends in a burst and smoke;
 * once the smoke has gone the sky stays empty for a few seconds. Paused, the meteor cools and stops.
 */
class MeteorScene(private val preview: Boolean) : Scene {
    var style = MeteorStyle.NIGHT

    private class Look(
        val top: Int, val mid: Int, val hor: Int, val rim: Int, val sea: Int, val land: Int,
        val c1: Int, val c2: Int, val c3: Int, val city: Int,
    )

    private fun lookFor(s: MeteorStyle) = when (s) {
        MeteorStyle.NIGHT -> Look(rgb(7, 8, 33), rgb(27, 31, 94), rgb(58, 89, 201), rgb(127, 233, 255), rgb(14, 20, 58), rgb(20, 30, 52),
            rgb(44, 54, 110), rgb(78, 94, 168), rgb(122, 140, 214), rgb(255, 178, 92))
        MeteorStyle.DAWN -> Look(rgb(10, 10, 42), rgb(59, 44, 122), rgb(255, 138, 92), rgb(255, 226, 176), rgb(28, 52, 120), rgb(40, 58, 80),
            rgb(70, 82, 150), rgb(196, 170, 210), rgb(255, 236, 214), rgb(255, 190, 110))
        MeteorStyle.STORM -> Look(rgb(6, 10, 30), rgb(24, 50, 104), rgb(47, 111, 176), rgb(143, 244, 232), rgb(12, 20, 50), rgb(18, 28, 48),
            rgb(40, 52, 100), rgb(76, 96, 170), rgb(140, 160, 226), rgb(255, 178, 92))
    }

    private val skies = HashMap<MeteorStyle, Backdrop>()
    private fun skyArt(s: MeteorStyle) = skies.getOrPut(s) { val l = lookFor(s); Backdrop(0.5f) { c, bw, bh -> paintSky(c, bw, bh, s, l) } }

    // ---- simulation ----
    private var clock = 0f
    private var level = 0f
    private var cycleStart = 0f
    private var blasted = false
    private var loudAvg = 0.1f
    private var heat = 0f
    private var bass = 0f
    private var kick = 0f
    private var hats = 0f
    private var mel = 0.5f
    private var voc = 0f
    private var snareCool = 0f
    private var kickSeed = 0
    private var p = 0f
    private var alive = true
    private var flare = 0f
    private var appear = 0f
    private val rnd = Random(11)

    private class Spark(var x: Float, var y: Float, val vx: Float, val vy: Float, val life: Float, val r: Float) { var a = 0f }
    private class Frag(var x: Float, var y: Float, val vx: Float, val vy: Float) { var a = 0f }
    private class Puff(var x: Float, var y: Float, val vx: Float, val vy: Float, val r0: Float, val g: Float, var a: Float, val life: Float, val seed: Float) { var r = 0f }
    private class Bolt(val x: Float, val y: Float, val size: Float) { var a = 0f }
    private val sparks = ArrayList<Spark>()
    private val frags = ArrayList<Frag>()
    private val puffs = ArrayList<Puff>()
    private val bolts = ArrayList<Bolt>()

    private val twinkles = Array(46) {
        floatArrayOf(Noise.value(it * 7.3f, 1f, 91) * 700f, Noise.value(it * 3.9f, 2f, 92) * 430f,
            0.4f + Noise.value(it * 5.1f, 3f, 93) * 1.2f, Noise.value(it * 2.7f, 4f, 94) * 6.28f)
    }

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        level += ((if (f.playing) 1f else 0f) - level) * min(1f, dt * 2.2f)
        clock += dt * level
        var ct = clock - cycleStart
        loudAvg += (f.energy - loudAvg) * min(1f, dt * 0.4f)
        if (f.bassHit > 0.7f && f.energy > loudAvg * 2.1f && ct > 11.5f && ct < FALL) { cycleStart = clock - FALL; ct = FALL }
        if (ct >= CYCLE) { cycleStart = clock; ct = 0f; blasted = false }
        p = min(1f, ct / FALL)
        alive = ct < FALL
        val fT = ct - FALL
        flare = if (fT >= 0f) max(0f, exp(-fT * 2.4f) - 0.04f) / 0.96f else 0f
        appear = min(1f, ct / 1.2f)

        val sm = { cur: Float, v: Float, r: Float -> cur + (v - cur) * min(1f, dt * r) }
        val e0 = ((p - 0.05f) / 0.25f).coerceIn(0f, 1f)
        val e = e0 * e0 * (3 - 2 * e0)
        heat = sm(heat, (if (alive) 1f else 0f) * e * (0.35f + 0.65f * min(1f, f.bass * 1.6f)) * (0.15f + 0.85f * level), 6f)
        bass = sm(bass, min(1f, f.bass * 2f), 8f)
        if (f.bassHit > 0.3f) kickSeed++
        kick = max(kick * exp(-dt * 8f), f.bassHit)
        hats = max(hats * exp(-dt * 14f), min(1f, max(f.trebleHit, f.treble * 1.5f)))
        mel = sm(mel, ((f.brightness - 0.15f) / 0.45f).coerceIn(0f, 1f), 1.5f)
        voc = sm(voc, min(1f, f.mid * 2.5f), 3f)
        snareCool -= dt
        val snare = f.midHit > 0.4f && snareCool <= 0f
        if (snare) snareCool = 0.35f

        val hx = HX0 + 260f * p
        val hy = HY0 + 250f * p
        if (style == MeteorStyle.STORM && snare && level > 0.5f) bolts.add(Bolt(120f + rnd.nextFloat() * 460f, 540f + rnd.nextFloat() * 140f, 20f + rnd.nextFloat() * 30f))
        if (alive) {
            val wd = 6f + 9f * heat
            if (heat > 0.15f && rnd.nextFloat() < hats * 1.4f * dt * 60f * (if (preview) 0.5f else 1f)) repeat(2) {
                val sd = (rnd.nextFloat() - 0.5f) * wd * 2.2f
                val sp = 90f + rnd.nextFloat() * 140f
                sparks.add(Spark(hx - UY * sd, hy + UX * sd, -UX * sp + (rnd.nextFloat() - 0.5f) * 40f, -UY * sp + (rnd.nextFloat() - 0.5f) * 40f,
                    0.7f + rnd.nextFloat() * 0.8f, 2f + rnd.nextFloat() * 4f))
            }
            if (snare && heat > 0.3f) {
                val sgn = if (rnd.nextBoolean()) -1f else 1f
                val side = 70f + rnd.nextFloat() * 60f
                frags.add(Frag(hx, hy, UX * 60f - UY * sgn * side, UY * 60f + UX * sgn * side))
            }
        } else if (!blasted) {
            blasted = true
            repeat(7) {
                val an = rnd.nextFloat() * 6.28f
                val sp = 120f + rnd.nextFloat() * 160f
                frags.add(Frag(hx, hy, cos(an) * sp + UX * 80f, sin(an) * sp + UY * 80f))
            }
            puffs.clear()
            repeat(if (preview) 24 else 40) {
                val an = rnd.nextFloat() * 6.28f
                val sp = 20f + rnd.nextFloat() * 70f
                val back = rnd.nextFloat().pow(1.5f) * 200f
                puffs.add(Puff(hx - UX * back + cos(an) * 8f, hy - UY * back + sin(an) * 8f, cos(an) * sp + UX * 30f, sin(an) * sp + UY * 30f - 14f,
                    max(4f, 6f + rnd.nextFloat().pow(1.6f) * 26f - back * 0.04f), 26f + rnd.nextFloat() * 30f, -rnd.nextFloat() * 0.15f,
                    2.4f + rnd.nextFloat() * 1.2f, rnd.nextFloat()))
            }
        }

        for (s in sparks) { s.a += dt; s.x += s.vx * dt; s.y += s.vy * dt }
        sparks.removeAll { it.a >= it.life }
        while (sparks.size > 140) sparks.removeAt(0)
        for (q in frags) { q.a += dt; q.x += q.vx * dt; q.y += q.vy * dt }
        frags.removeAll { it.a >= 1.8f }
        for (b in bolts) b.a += dt
        bolts.removeAll { it.a >= 0.6f }
        for (q in puffs) {
            q.a += dt
            if (q.a < 0f) continue
            val drag = exp(-q.a * 1.4f)
            q.x += q.vx * dt * drag; q.y += q.vy * dt * drag
            val life = q.a / q.life
            q.r = (q.r0 + q.g * (1f - exp(-q.a * 1.3f))) * min(1f, q.a * 8f) * (1f - life * life * life)
        }
        puffs.removeAll { it.a >= it.life }
    }

    // ---- drawing ----
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val atop = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
    private val dstOut = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    private val path = Path()
    private val earthClip = Path().apply { addCircle(EX, EY, ER, Path.Direction.CW) }
    private val oval = RectF()
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val noiseTex: Bitmap by lazy {
        paintBitmap(128, 128) { i, j -> val n = (Noise.fbm(i / 11f, j / 11f, 77, 4) * 255).toInt(); rgb(n, n, n) }
    }
    private val topPts = FloatArray(27 * 2)
    private val botPts = FloatArray(27 * 2)

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val w = size.width
        val h = size.height
        val s = max(w, h) / 700f
        val ox = (w - 700f * s) / 2f
        val oy = (h - 700f * s) / 2f
        val shake = (if (kick > 0.5f) 1.6f * kick else 0f) * heat + flare * 6f
        val shx = sin(t * 97f) * shake * s
        val shy = cos(t * 83f) * shake * s
        skyArt(style).get(w, h)?.let { drawBitmapRect(it, -8f + shx, -8f + shy, w + 8f + shx, h + 8f + shy) }
        drawIntoCanvas { cv ->
            val c = cv.nativeCanvas
            c.save()
            c.translate(ox + shx, oy + shy)
            c.scale(s, s)
            draw(c, t)
            c.restore()
        }
    }

    private fun sparkle(c: Canvas, x: Float, y: Float, r: Float, col: Int, a: Float) {
        if (a <= 0.003f || r <= 0.05f) return
        path.rewind()
        path.moveTo(x, y - r)
        path.quadTo(x, y, x + r * 0.9f, y); path.quadTo(x, y, x, y + r)
        path.quadTo(x, y, x - r * 0.9f, y); path.quadTo(x, y, x, y - r)
        fill.shader = null; fill.color = withAlpha(col, min(1f, a))
        c.drawPath(path, fill)
    }

    /** A tapering trail with a round head; the edges ripple a little with the hats. */
    private fun ribbon(c: Canvas, hx: Float, hy: Float, ux: Float, uy: Float, len: Float, wd: Float, t: Float, wob: Float, shader: Shader) {
        if (len < 1f || wd < 0.1f) return
        val nx = -uy
        val ny = ux
        val n = 26
        for (k in 0..n) {
            val q = k / n.toFloat()
            val x = hx - ux * len * q
            val y = hy - uy * len * q
            val ww = wd * sqrt(max(0f, 1f - q * q)) * (1f - q).pow(1.3f) * (1f + wob * sin(q * 19f - t * 23f) * q) + 0.6f
            topPts[k * 2] = x + nx * ww; topPts[k * 2 + 1] = y + ny * ww
            botPts[k * 2] = x - nx * ww; botPts[k * 2 + 1] = y - ny * ww
        }
        path.rewind()
        path.moveTo(topPts[0], topPts[1])
        val r = wd + 0.6f
        oval.set(hx - r, hy - r, hx + r, hy + r)
        path.arcTo(oval, Math.toDegrees(atan2(ny, nx).toDouble()).toFloat(), -180f, false)
        for (k in 1..n) path.lineTo(botPts[k * 2], botPts[k * 2 + 1])
        for (k in n downTo 1) path.lineTo(topPts[k * 2], topPts[k * 2 + 1])
        path.close()
        fill.shader = shader; fill.alpha = 255
        c.drawPath(path, fill)
        fill.shader = null
    }

    private fun hue(): Int {
        val m = if (mel < 0.5f) mel * 2f else (mel - 0.5f) * 2f
        return if (mel < 0.5f) mixRgb(rgb(255, 150, 70), rgb(110, 255, 170), m) else mixRgb(rgb(110, 255, 170), rgb(170, 130, 255), m)
    }

    private fun draw(c: Canvas, t: Float) {
        val hueC = hue()
        val hx = HX0 + 260f * p
        val hy = HY0 + 250f * p

        // stars that twinkle with the hats
        fill.xfermode = add
        for (s in twinkles) {
            val tw = 0.35f + 0.65f * max(0f, sin(t * 1.3f + s[3])) * (0.5f + hats)
            sparkle(c, s[0], s[1], s[2] * (2.2f + 2.5f * hats * max(0f, sin(s[3] * 7f + t * 3f))), 0xFFDFE8FF.toInt(), tw * 0.8f)
        }
        // airglow above the limb, brighter with the vocals
        stroke.xfermode = add
        val glow = if (style == MeteorStyle.DAWN) rgb(158, 255, 194) else rgb(125, 255, 176)
        oval.set(EX - ER - 17f, EY - ER - 17f, EX + ER + 17f, EY + ER + 17f)
        stroke.color = withAlpha(glow, 0.18f + 0.5f * voc); stroke.strokeWidth = 2.2f
        c.drawArc(oval, 216f, 108f, false, stroke)
        stroke.color = withAlpha(glow, 0.08f + 0.25f * voc); stroke.strokeWidth = 9f
        c.drawArc(oval, 216f, 108f, false, stroke)

        // light from the fireball on the clouds below, and storm lightning
        c.save(); c.clipPath(earthClip)
        val gi = min(1f, heat * 0.35f + flare * 1.2f)
        if (gi > 0.01f) {
            val gx = hx + 60f
            val rad = 260f + flare * 200f
            fill.shader = RadialGradient(gx, 520f, rad, withAlpha(rgb(255, 200, 140), gi), 0, Shader.TileMode.CLAMP)
            c.drawRect(gx - rad, 470f, gx + rad, 710f, fill); fill.shader = null
        }
        for (b in bolts) {
            val a = exp(-b.a * 7f) * (0.7f + 0.3f * sin(b.a * 90f))
            fill.shader = RadialGradient(b.x, b.y, b.size * 2.4f,
                intArrayOf(withAlpha(rgb(235, 245, 255), a), withAlpha(rgb(160, 190, 255), a * 0.6f), withAlpha(rgb(120, 150, 255), 0f)),
                floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
            c.save(); c.scale(1f, 0.5f, b.x, b.y)
            c.drawCircle(b.x, b.y, b.size * 2.4f, fill); c.restore(); fill.shader = null
        }
        c.restore()

        // dawn: the sun just over the limb
        if (style == MeteorStyle.DAWN) {
            fill.shader = RadialGradient(612f, 474f, 150f,
                intArrayOf(withAlpha(rgb(255, 245, 220), 0.95f), withAlpha(rgb(255, 210, 150), 0.6f), withAlpha(rgb(255, 140, 80), 0f)),
                floatArrayOf(0f, 0.08f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(462f, 324f, 762f, 624f, fill); fill.shader = null
            fill.color = withAlpha(rgb(255, 230, 190), 0.55f); c.drawRect(282f, 472.8f, 942f, 475.2f, fill)
            sparkle(c, 612f, 474f, 40f, 0xFFFFF6E6.toInt(), 0.8f)
        }

        if (alive || flare > 0.01f) {
            val aliveK = if (alive) 1f else flare
            val len = (160f + 420f * heat * (0.75f + 0.35f * bass)) * (if (alive) 1f else flare * flare)
            val wd = (6f + 9f * heat) * aliveK + (if (kick > 0.5f) 6f * kick else 0f) * heat + flare * 14f
            // speed lines on the kick
            if (kick > 0.2f && heat > 0.2f && alive) {
                val r = Random(kickSeed)
                for (i in 0 until 9) {
                    val off = (r.nextFloat() - 0.5f) * 220f
                    val along = r.nextFloat() * 160f
                    val ln = 90f + r.nextFloat() * 200f
                    val x0 = hx + UY * off - UX * along
                    val y0 = hy - UX * off - UY * along
                    stroke.color = withAlpha(-1, kick * heat * 0.45f * (1f - abs(off) / 130f))
                    stroke.strokeWidth = 1f + r.nextFloat() * 1.5f
                    c.drawLine(x0, y0, x0 - UX * ln, y0 - UY * ln, stroke)
                }
            }
            // the trail: a soft coloured glow, a hot middle, a white core
            val ex = hx - UX * len
            val ey = hy - UY * len
            ribbon(c, hx, hy, UX, UY, len * 1.1f, wd * 3.2f, t, 0.12f + 0.25f * hats,
                LinearGradient(hx, hy, ex, ey, intArrayOf(withAlpha(hueC, 0.22f), withAlpha(hueC, 0.08f), withAlpha(hueC, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP))
            ribbon(c, hx, hy, UX, UY, len * 1.05f, wd * 2.1f, t, 0.12f + 0.25f * hats,
                LinearGradient(hx, hy, ex, ey, intArrayOf(withAlpha(hueC, 0.55f), withAlpha(hueC, 0.22f), withAlpha(hueC, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP))
            ribbon(c, hx, hy, UX, UY, len * 0.75f, wd * 1.1f, t + 0.3f, 0.1f + 0.2f * hats,
                LinearGradient(hx, hy, hx - UX * len * 0.75f, hy - UY * len * 0.75f,
                    intArrayOf(withAlpha(rgb(255, 236, 190), 0.95f), withAlpha(rgb(255, 190, 120), 0.55f), withAlpha(rgb(255, 150, 90), 0f)),
                    floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP))
            ribbon(c, hx, hy, UX, UY, len * 0.42f, wd * 0.45f, t, 0.05f,
                LinearGradient(hx, hy, hx - UX * len * 0.42f, hy - UY * len * 0.42f, -1, 0x00FFFFFF, Shader.TileMode.CLAMP))

            // the head: white-hot core, coloured halo, a four-point glint
            val hr = (7f + 7f * heat + 4f * kick * heat) * aliveK + flare * 40f
            fill.shader = RadialGradient(hx, hy, hr * 6f,
                intArrayOf(-1, withAlpha(rgb(255, 240, 210), 0.9f), withAlpha(hueC, 0.35f), withAlpha(hueC, 0f)),
                floatArrayOf(0f, 0.16f, 0.4f, 1f), Shader.TileMode.CLAMP)
            fill.alpha = (255 * (if (alive) appear else flare * flare)).toInt()
            c.drawCircle(hx, hy, hr * 6f, fill); fill.shader = null
            if (heat < 0.3f && alive) {
                fill.xfermode = null
                fill.color = withAlpha(rgb(42, 36, 48), (1f - heat * 3f) * appear)
                c.save(); c.rotate(34f, hx, hy); oval.set(hx - 9f, hy - 7f, hx + 9f, hy + 7f); c.drawOval(oval, fill); c.restore()
                fill.xfermode = add
            }
            sparkle(c, hx, hy, hr * (3.2f + 2f * kick), -1, 0.9f * (if (alive) heat else flare))
            // a shock ring on each kick
            if (kick > 0.05f && heat > 0.2f && alive) {
                c.save(); c.translate(hx + UX * 6f, hy + UY * 6f); c.rotate(ANGLE)
                val rr = hr * (1.6f + (1f - kick) * 3.5f)
                stroke.color = withAlpha(rgb(255, 244, 220), kick * heat * 0.8f); stroke.strokeWidth = 2f
                oval.set(-rr * 0.45f, -rr * 1.4f, rr * 0.45f, rr * 1.4f)
                c.drawArc(oval, -74.5f, 149f, false, stroke)
                c.restore()
            }
        }
        for (q in sparks) {
            val k = 1f - q.a / q.life
            sparkle(c, q.x, q.y, q.r * k, if (q.a < 0.2f) -1 else hueC, k)
        }
        for (q in frags) {
            val a = exp(-q.a * 1.6f) * max(0f, 1f - q.a / 1.8f)
            val sp = hypot(q.vx, q.vy)
            val fx = q.vx / sp
            val fy = q.vy / sp
            ribbon(c, q.x, q.y, fx, fy, 45f, 2.6f, t, 0f,
                LinearGradient(q.x, q.y, q.x - fx * 45f, q.y - fy * 45f, withAlpha(rgb(255, 230, 180), a), withAlpha(rgb(255, 160, 90), 0f), Shader.TileMode.CLAMP))
            sparkle(c, q.x, q.y, 7f, -1, a)
        }
        fill.xfermode = null
        stroke.xfermode = null
        drawSmoke(c)

        // the burst: a streak of light and a white wash
        if (flare > 0.01f) {
            fill.xfermode = add
            fill.color = withAlpha(rgb(255, 242, 218), flare * 0.9f)
            c.drawRect(hx - 420f, hy - 2.5f * flare - 1f, hx + 420f, hy + 2.5f * flare + 1f, fill)
            fill.color = withAlpha(rgb(255, 246, 234), flare * 0.35f)
            c.drawRect(-10f, -10f, 710f, 710f, fill)
            fill.xfermode = null
        }
    }

    /** All puffs go into one layer so they merge into a single cel-shaded cloud, which then breaks up. */
    private fun drawSmoke(c: Canvas) {
        var n = 0
        var hot = 0f
        var fade = 0f
        for (q in puffs) if (q.a >= 0f && q.r > 0.3f) { n++; hot += exp(-q.a * 1.8f); fade += 1f - q.a / q.life }
        if (n == 0) return
        hot /= n; fade /= n
        val base = mixRgb(rgb(96, 92, 140), rgb(230, 120, 80), hot * 0.8f)
        val lite = mixRgb(rgb(190, 184, 228), rgb(255, 226, 170), hot * 0.85f)
        val dark = mixRgb(rgb(46, 42, 82), rgb(130, 56, 64), hot * 0.6f)
        // a soft halo first, in place of a blur
        fill.color = withAlpha(base, 0.14f * fade)
        for (q in puffs) if (q.a >= 0f && q.r > 0.3f) c.drawCircle(q.x, q.y, q.r * 1.35f, fill)
        val layer = c.saveLayerAlpha(-10f, -10f, 710f, 710f, (255 * min(1f, 1.3f * fade) * 0.8f).toInt())
        fill.color = base
        lobes(c, 0f, 0f, 1f)
        fill.xfermode = atop
        fill.color = dark; lobes(c, -0.25f, 0.42f, 0.8f)
        fill.color = lite; lobes(c, 0.3f, -0.36f, 0.46f)
        fill.xfermode = null
        bmpPaint.xfermode = atop; bmpPaint.alpha = 56
        oval.set(0f, 0f, 700f, 700f); c.drawBitmap(noiseTex, null, oval, bmpPaint)
        bmpPaint.xfermode = dstOut; bmpPaint.alpha = (255 * min(0.9f, (1f - fade).pow(1.3f) * 1.4f)).toInt()
        c.drawBitmap(noiseTex, null, oval, bmpPaint)
        oval.set(60f, 40f, 580f, 560f); c.drawBitmap(noiseTex, null, oval, bmpPaint)
        bmpPaint.xfermode = null; bmpPaint.alpha = 255
        c.restoreToCount(layer)
    }

    private fun lobes(c: Canvas, ox: Float, oy: Float, k: Float) {
        for (q in puffs) {
            if (q.a < 0f || q.r <= 0.3f) continue
            val r = q.r
            for (j in 0 until 3) {
                val an = q.seed * 20f + j * 2.1f
                c.drawCircle(q.x + ox * r + cos(an) * r * 0.35f, q.y + oy * r + sin(an) * r * 0.3f, r * k * 0.7f, fill)
            }
        }
    }

    /** The painted sky and cel-shaded Earth, in the same 700-unit space as the scene. */
    private fun paintSky(c: Canvas, bw: Int, bh: Int, st: MeteorStyle, l: Look) {
        val dawn = st == MeteorStyle.DAWN
        val storm = st == MeteorStyle.STORM
        val vs = max(bw, bh) / 700f
        val vox = (bw - 700f * vs) / 2f
        val voy = (bh - 700f * vs) / 2f
        val px = 1f / vs
        c.drawBitmap(paintBitmap(bw, bh) { i, j ->
            val x = (i - vox) / vs
            val y = (j - voy) / vs
            val dx = x - EX
            val dy = y - EY
            val hgt = sqrt(dx * dx + dy * dy) - ER
            if (hgt > 0f) {
                var col = mixRgb(l.hor, l.mid, smooth(0f, 160f, hgt))
                col = mixRgb(col, l.top, smooth(120f, 520f, hgt))
                if (dawn) col = mixRgb(col, l.hor, exp(-(x - 610f) * (x - 610f) / 26000f) * exp(-hgt / 110f) * 0.9f)
                val bq = (x * 0.55f + y - 330f) / 120f
                val band = exp(-bq * bq)
                col = mixRgb(col, if (dawn) rgb(150, 110, 190) else rgb(110, 120, 210), band * smooth(0.45f, 0.8f, Noise.fbm(x / 90f, y / 90f, 3, 5)) * 0.35f)
                col = mixRgb(col, rgb(200, 160, 230), band * smooth(0.62f, 0.85f, Noise.fbm(x / 30f, y / 30f, 9, 3)) * 0.18f)
                val g = exp(-hgt / max(9f, px * 2f)) * 0.9f + exp(-hgt / 40f) * 0.35f
                col = mixRgb(col, l.rim, min(1f, g * (if (dawn) 0.6f + 0.6f * exp(-(x - 610f) * (x - 610f) / 40000f) else 1f)))
                val star = cellRand(i, j, 991)
                if (star > 0.9965f) col = mixRgb(col, rgb(255, 250, 240), 0.35f + 0.65f * (star - 0.9965f) / 0.0035f)
                col
            } else {
                val sd = -hgt
                val sc = 1f / (0.18f + sd / 520f)
                val tx = dx * sc * 0.32f + 400f
                val ty = sqrt(sd) * 26f
                val lit = if (dawn) smooth(380f, 640f, x) * smooth(-40f, 120f, 260f - sd) * 0.6f + smooth(470f, 660f, x) * 0.4f else 0f
                val land = Noise.fbm(tx / 230f, ty / 150f, 21, 4) > 0.53f
                var col = if (land) l.land else l.sea
                if (lit > 0f) col = mixRgb(col, if (land) rgb(70, 110, 90) else rgb(40, 90, 170), lit)
                val seed = if (storm) 31 else 41
                val cq1 = (tx - 420f) / 160f
                val cq2 = (ty - 300f) / 120f
                val cl = Noise.fbm(tx / 62f, ty / 40f, seed, 5) + (if (storm) 0.112f * exp(-cq1 * cq1 - cq2 * cq2) else 0f)
                val cov = if (storm) 0.5f else 0.56f
                if (land && cl <= cov) {
                    val cluster = Noise.fbm(tx / 28f, ty / 18f, 51, 3)
                    val hh = cellRand(floor(tx / 2.2f).toInt(), floor(ty / 2.2f).toInt(), 61)
                    if (cluster > 0.58f && hh > 0.82f - (cluster - 0.58f) * 1.2f) col = mixRgb(col, l.city, 0.65f + 0.35f * cellRand(i + 3, j, 62))
                    else if (cluster > 0.62f) col = mixRgb(col, l.city, 0.12f)
                }
                if (cl > cov) {
                    val thick = cl > cov + 0.07f
                    var cc = if (thick) {
                        val lift = Noise.fbm(tx / 62f - 0.06f, ty / 40f + 0.1f, seed, 5)
                        if (cl - lift > 0.004f) l.c3 else l.c2
                    } else l.c1
                    if (lit > 0f) cc = mixRgb(cc, if (thick) rgb(255, 236, 220) else rgb(200, 170, 200), lit * 0.8f)
                    col = cc
                }
                mixRgb(col, l.rim, exp(-sd / max(3f, px * 1.2f)) * 0.9f + exp(-sd / 45f) * 0.28f)
            }
        }, 0f, 0f, null)
    }

    private companion object {
        const val FALL = 14.5f
        const val CYCLE = 21f
        const val EX = 350f
        const val EY = 1720f
        const val ER = 1250f
        const val HX0 = 215f
        const val HY0 = 150f
        const val UX = 0.722f
        const val UY = 0.692f
        val ANGLE = Math.toDegrees(atan2(UY.toDouble(), UX.toDouble())).toFloat()
    }
}
