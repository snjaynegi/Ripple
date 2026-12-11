package com.ripple.player.ui.visualizer

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.ripple.player.audio.AudioFrame
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private fun hex(v: Long): Int = v.toInt()

/** The looks Solaris comes in. Colours are the nebula, the sun (core, middle, edge) and the light it casts. */
enum class SolarisStyle(
    val title: String,
    val bg: IntArray,
    val neb: Array<IntArray>,
    val sun: IntArray,
    val corona: Int,
    val arc: Int,
    val rim: Int,
    val star: Int,
    val flares: Float,
    val eclipse: Boolean,
) {
    SOLAR_GOLD(
        "Solar Gold", intArrayOf(hex(0xFF02060D), hex(0xFF03101C)),
        arrayOf(intArrayOf(30, 215, 255), intArrayOf(20, 110, 230), intArrayOf(255, 120, 40)),
        intArrayOf(hex(0xFFFFF7D6), hex(0xFFFFB320), hex(0xFFD83A00)),
        rgb(255, 150, 30), rgb(255, 190, 70), rgb(255, 150, 50), rgb(230, 245, 255), 1f, false,
    ),
    DEEP_SPACE(
        "Deep Space", intArrayOf(hex(0xFF01030A), hex(0xFF050D24)),
        arrayOf(intArrayOf(70, 140, 255), intArrayOf(40, 80, 210), intArrayOf(150, 210, 255)),
        intArrayOf(hex(0xFFFFFFFF), hex(0xFF9FD6FF), hex(0xFF1F55E0)),
        rgb(120, 190, 255), rgb(150, 210, 255), rgb(140, 200, 255), rgb(220, 235, 255), 0.8f, false,
    ),
    ECLIPSE(
        "Eclipse", intArrayOf(hex(0xFF040306), hex(0xFF0E0A0C)),
        arrayOf(intArrayOf(255, 110, 40), intArrayOf(150, 60, 30), intArrayOf(110, 100, 120)),
        intArrayOf(hex(0xFF000000), hex(0xFF000000), hex(0xFF000000)),
        rgb(255, 125, 35), rgb(255, 150, 60), rgb(255, 120, 40), rgb(255, 235, 220), 1.3f, true,
    ),
    NEBULA_BLOOM(
        "Nebula Bloom", intArrayOf(hex(0xFF04030C), hex(0xFF08081C)),
        arrayOf(intArrayOf(170, 80, 255), intArrayOf(50, 240, 170), intArrayOf(255, 80, 200)),
        intArrayOf(hex(0xFFEFFFFF), hex(0xFF3EF0DE), hex(0xFF0B6C90)),
        rgb(60, 240, 220), rgb(120, 255, 230), rgb(90, 240, 220), rgb(240, 230, 255), 0.9f, false,
    ),
    SUPERNOVA(
        "Supernova", intArrayOf(hex(0xFF02040A), hex(0xFF071228)),
        arrayOf(intArrayOf(80, 170, 255), intArrayOf(255, 150, 60), intArrayOf(255, 235, 200)),
        intArrayOf(hex(0xFFFFFFFF), hex(0xFFFFF0C0), hex(0xFFFF8A20)),
        rgb(255, 225, 160), rgb(255, 220, 140), rgb(255, 200, 120), rgb(255, 255, 255), 1.8f, false,
    );

    companion object {
        fun fromName(name: String?): SolarisStyle = entries.firstOrNull { it.name == name } ?: SOLAR_GOLD
    }
}

private class SolarisTex(val nebula: Bitmap, val sun: Bitmap?)

/** Nebula and sun textures, painted off the main thread the first time a style is shown, then kept. */
private object SolarisTextures {
    private val cache = ConcurrentHashMap<SolarisStyle, SolarisTex>()
    private val pending = ConcurrentHashMap.newKeySet<SolarisStyle>()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "solaris-textures").apply { isDaemon = true } }

    @Volatile
    var rock: Bitmap? = null
        private set

    init {
        worker.execute { rock = paint(128) { i, j ->
            val n = Noise.fbm(i / 18f, j / 18f, 41, 5)
            val m = Noise.fbm(i / 5f, j / 5f, 77, 3)
            val v = 0.35f + 0.9f * n + 0.25f * (m - 0.5f)
            rgb((70 * v).toInt().coerceIn(0, 255), (50 * v).toInt().coerceIn(0, 255), (40 * v).toInt().coerceIn(0, 255))
        } }
    }

    fun get(style: SolarisStyle): SolarisTex? {
        cache[style]?.let { return it }
        if (pending.add(style)) worker.execute { cache[style] = build(style) }
        return null
    }

    private fun paint(size: Int, fn: (Int, Int) -> Int): Bitmap {
        val px = IntArray(size * size)
        for (j in 0 until size) for (i in 0 until size) px[j * size + i] = fn(i, j)
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun build(s: SolarisStyle): SolarisTex {
        val n = s.neb
        // Soft clouds with bright filaments, strongest along a diagonal band like a galaxy arm.
        val nebula = paint(192) { i, j ->
            val n1 = Noise.fbm(i / 39f, j / 39f, 3, 5)
            val n2 = Noise.fbm(i / 28f + 9f, j / 28f, 11, 5)
            val n3 = Noise.fbm(i / 52f + 3f, j / 52f + 5f, 23, 4)
            val d = (i * 0.75f - j + 30f) / 80f
            val band = exp(-d * d) * 0.9f + 0.12f
            val cloud = ((n1 - 0.46f) / 0.3f).coerceIn(0f, 1f).pow(1.5f) * band
            val fil = (1f - abs(2f * n2 - 1f)).pow(7) * cloud
            val warm = ((n3 - 0.55f) / 0.2f).coerceIn(0f, 1f) * (1f - band * 0.6f)
            val ch = IntArray(3) { k ->
                (n[0][k] * (cloud * 0.55f + fil * 1.4f) + n[1][k] * cloud * 0.35f + n[2][k] * warm * 0.5f + 255f * fil * 0.25f)
                    .toInt().coerceIn(0, 255)
            }
            rgb(ch[0], ch[1], ch[2])
        }
        val sun = if (s.eclipse) null else {
            val c = s.sun.map { intArrayOf((it shr 16) and 255, (it shr 8) and 255, it and 255) }
            // Boiling surface: bright granules split by darker veins.
            paint(200) { i, j ->
                val nn = Noise.fbm(i / 22f, j / 22f, 5, 5)
                val cells = (1f - abs(2f * Noise.fbm(i / 14f, j / 14f, 13, 3) - 1f)).pow(3)
                val v = (0.4f + 0.75f * nn - 0.35f * cells).coerceIn(0f, 1f)
                val (a, b, m) = if (v < 0.5f) Triple(c[2], c[1], v / 0.5f) else Triple(c[1], c[0], (v - 0.5f) / 0.5f)
                rgb(
                    (a[0] + (b[0] - a[0]) * m).toInt(),
                    (a[1] + (b[1] - a[1]) * m).toInt(),
                    (a[2] + (b[2] - a[2]) * m).toInt(),
                )
            }
        }
        return SolarisTex(nebula, sun)
    }
}

/**
 * A sun in a nebula, ringed by asteroids. Deep bass swells the corona and lengthens the flares,
 * kicks give the asteroids a shove, the snare sends a comet across, the highs make the stars
 * twinkle, the mids brighten the nebula and the vocal range lights the sun's core. In silence it
 * all slows to a gentle drift.
 */
class SolarisScene(preview: Boolean) : Scene {
    var style: SolarisStyle = SolarisStyle.SOLAR_GOLD

    private val rnd = FastRandom(7)
    private fun r() = rnd.next()

    private val starN = if (preview) 110 else 220
    private val starX = FloatArray(starN) { r() }
    private val starY = FloatArray(starN) { r() }
    private val starS = FloatArray(starN) { 0.5f + r() * r() * r() * 2.6f }
    private val starF = FloatArray(starN) { 0.5f + r() * 3f }
    private val starP = FloatArray(starN) { r() * 6.3f }
    private val starHat = BooleanArray(starN) { r() < 0.35f }

    private val sparkN = 8
    private val spX = FloatArray(sparkN) { r() }
    private val spY = FloatArray(sparkN) { r() }
    private val spS = FloatArray(sparkN) { 7f + r() * 12f }
    private val spP = FloatArray(sparkN) { r() * 6.3f }

    private class Rock(val rx: Float, var a: Float, val w: Float, val s: Float, var rot: Float, val spin: Float, val pa: FloatArray, val pd: FloatArray)

    private fun rockShape(n: Int, jitter: Float): Pair<FloatArray, FloatArray> =
        FloatArray(n) { k -> k * TAU / n + (r() - 0.5f) * jitter } to FloatArray(n) { 0.68f + r() * 0.38f }

    private val rocks = List(if (preview) 26 else 46) {
        val rx = 150f + r() * 240f
        val (pa, pd) = rockShape(11, 0.35f)
        Rock(rx, r() * TAU, (0.12f + r() * 0.22f) * (240f / rx), 4f + r().pow(2.4f) * 30f, r() * 6.3f, (r() - 0.5f) * 1.2f, pa, pd)
    }
    private val order = IntArray(rocks.size) { it }
    private val depth = FloatArray(rocks.size)

    private class Fore(val x: Float, val y: Float, val s: Float, var rot: Float, val spin: Float, val pa: FloatArray, val pd: FloatArray)
    private val fore = listOf(
        rockShape(12, 0f).let { (pa, pd) -> Fore(70f, 640f, 95f, 0.4f, 0.05f, pa, pd) },
        rockShape(12, 0f).let { (pa, pd) -> Fore(655f, 600f, 62f, 1.9f, -0.07f, pa, pd) },
    )

    private val loopA = FloatArray(4) { k -> k * 1.571f + 0.5f + r() * 0.6f }
    private val loopSpan = FloatArray(4) { 0.25f + r() * 0.25f }
    private val loopH = FloatArray(4) { 0.25f + r() * 0.35f }
    private val loopF = FloatArray(4) { 0.3f + r() * 0.5f }

    private val cometX = FloatArray(MAX_COMETS)
    private val cometY = FloatArray(MAX_COMETS)
    private val cometVx = FloatArray(MAX_COMETS)
    private val cometVy = FloatArray(MAX_COMETS)
    private val cometLife = FloatArray(MAX_COMETS)

    // Levels, smoothed from the audio frame.
    private var level = 0f
    private var bass = 0f
    private var mids = 0f
    private var vocals = 0f
    private var hats = 0f
    private var flash = 0f
    private var boost = 0f

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        val k = min(1f, dt * 10f)
        level += ((if (f.playing) 1f else 0f) - level) * min(1f, dt * 2.2f)
        bass += ((f.bass * 1.5f).coerceIn(0f, 1f) - bass) * k
        mids += ((f.mid * 1.6f).coerceIn(0f, 1f) - mids) * min(1f, dt * 4f)
        vocals += ((f.band(0.42f) * 1.6f).coerceIn(0f, 1f) - vocals) * min(1f, dt * 6f)
        hats = max(hats * exp(-dt * 8f), (f.trebleHit * 1.4f).coerceAtMost(1f))
        boost = if (f.bassHit > 0.15f) 1f else boost * exp(-dt * 5f)
        flash = max(flash * exp(-dt * 9f), f.midHit)
        if (f.playing && f.midHit > 0.25f) spawnComet()

        val speed = 0.35f + 0.9f * bass + 1.6f * boost * level
        for (rk in rocks) {
            rk.a += rk.w * dt * speed
            rk.rot += rk.spin * dt * (0.5f + speed)
        }
        for (fr in fore) fr.rot += fr.spin * dt
        for (i in 0 until MAX_COMETS) if (cometLife[i] > 0f) {
            cometLife[i] -= dt
            cometX[i] += cometVx[i] * dt
            cometY[i] += cometVy[i] * dt
        }
    }

    private fun spawnComet() {
        val i = (0 until MAX_COMETS).firstOrNull { cometLife[it] <= 0f } ?: return
        cometX[i] = 420f + r() * 300f
        cometY[i] = -20f + r() * 160f
        cometVx[i] = -(520f + r() * 300f)
        cometVy[i] = 270f + r() * 160f
        cometLife[i] = 0.7f
    }

    // ---- paints and shaders (rebuilt when the style or the size changes) ----
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = add }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; xfermode = add }
    private val bmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rockTex = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rockLight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val matrix = Matrix()

    private var builtFor: SolarisStyle? = null
    private var builtW = 0f
    private var builtH = 0f
    private var bgShader: Shader? = null
    private var vignette: Shader? = null
    private var unitGlow: Shader? = null
    private var limb: Shader? = null
    private var plainSun: Shader? = null
    private var arcShader: Shader? = null
    private var rockBitmap: Bitmap? = null

    private fun build(w: Float, h: Float) {
        val s = style
        if (builtFor == s && builtW == w && builtH == h) return
        builtFor = s
        builtW = w
        builtH = h
        bgShader = LinearGradient(0f, 0f, 0f, h, s.bg[0], s.bg[1], Shader.TileMode.CLAMP)
        val m = min(w, h)
        vignette = RadialGradient(w / 2, h / 2, max(w, h) * 0.75f, intArrayOf(0, 0, withAlpha(0, 0.6f)), floatArrayOf(0f, 0.43f, 1f), Shader.TileMode.CLAMP)
        unitGlow = RadialGradient(0f, 0f, 1f, intArrayOf(0xFFFFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        limb = RadialGradient(0f, 0f, 1f, intArrayOf(0, 0, withAlpha(s.sun[2], 0.35f), withAlpha(s.sun[2], 0.85f)), floatArrayOf(0f, 0.55f, 0.8f, 1f), Shader.TileMode.CLAMP)
        plainSun = RadialGradient(-0.2f, -0.2f, 1.2f, s.sun, floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        // Energy rings: brightness varies round the ring and travels as it turns.
        val stops = 64
        arcShader = SweepGradient(0f, 0f, IntArray(stops + 1) { i ->
            val a = i * TAU / stops
            val wave = 0.1f + 0.9f * ((sin(a) + 1f) / 2f).pow(2.5f)
            withAlpha(s.arc, wave)
        }, null)
        rockLight.shader = LinearGradient(
            1f, 0f, -1f, 0f,
            intArrayOf(withAlpha(s.rim, 0.95f), withAlpha(s.rim, 0.18f), withAlpha(0, 0.15f), withAlpha(0, 0.75f)),
            floatArrayOf(0f, 0.28f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        if (m <= 0f) return
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return
        drawIntoCanvas { draw(it.nativeCanvas, w, h, t) }
    }

    private fun draw(c: Canvas, w: Float, h: Float, t: Float) {
        val s = style
        build(w, h)
        val k = min(w, h) / 700f
        val cx = w / 2f
        val cy = h / 2f
        val tex = SolarisTextures.get(s)
        val rb = SolarisTextures.rock
        if (rb != null && rockBitmap !== rb) {
            rockBitmap = rb
            rockTex.shader = BitmapShader(rb, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                setLocalMatrix(Matrix().apply { setScale(1f / 50f, 1f / 50f) })
            }
        }

        // Background and nebula.
        fill.shader = bgShader
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
        if (tex != null) {
            bmp.xfermode = add
            val half = max(w, h) * 0.62f
            for (copy in 0..1) {
                bmp.alpha = (255 * (if (copy == 1) 0.3f else 0.8f) * (0.7f + 0.4f * mids)).toInt().coerceIn(0, 255)
                c.save()
                c.translate(cx + sin(t * 0.03f + copy * 2f) * 25f * k, cy + cos(t * 0.025f + copy) * 18f * k)
                c.rotate(if (copy == 1) 180f + t * 0.23f else -t * 0.17f)
                rect.set(-half, -half, half, half)
                c.drawBitmap(tex.nebula, null, rect, bmp)
                c.restore()
            }
            bmp.xfermode = null
            bmp.alpha = 255
        }

        // Stars, twinkling with the highs.
        glow.shader = null
        for (i in 0 until starN) {
            val tw = 0.35f + 0.65f * abs(sin(t * starF[i] + starP[i]))
            val a = min(1f, tw * (if (starHat[i]) 0.45f + hats * 1.2f else 0.7f))
            glow.color = withAlpha(s.star, a)
            c.drawCircle(starX[i] * w, starY[i] * h, starS[i] * 0.6f * k, glow)
        }
        for (i in 0 until sparkN) {
            val q = (0.4f + 0.6f * abs(sin(t * 1.3f + spP[i]))) * (0.6f + hats)
            val len = spS[i] * q * k
            val x = spX[i] * w
            val y = spY[i] * h
            glowAt(c, x, y, len * 0.8f, s.star, 0.8f)
            line.shader = null
            line.color = withAlpha(s.star, 0.55f * q + 0.2f)
            line.strokeWidth = 1.4f * k
            c.drawLine(x - len * 1.6f, y, x + len * 1.6f, y, line)
            c.drawLine(x, y - len * 1.6f, x, y + len * 1.6f, line)
        }

        // Asteroids behind the sun, sun, then the near ones.
        for (i in rocks.indices) depth[i] = sin(rocks[i].a)
        sortByDepth()
        drawArcs(c, cx, cy, k, t, front = false)
        for (o in order) if (depth[o] < 0f) drawRock(c, rocks[o], cx, cy, k)
        drawSun(c, cx, cy, k, t, tex)
        drawArcs(c, cx, cy, k, t, front = true)
        for (o in order) if (depth[o] >= 0f) drawRock(c, rocks[o], cx, cy, k)

        // Comets and the snare flash.
        for (i in 0 until MAX_COMETS) if (cometLife[i] > 0f) {
            val x = cx + (cometX[i] - 350f) * k
            val y = cy + (cometY[i] - 350f) * k
            val tx = x - cometVx[i] * 0.2f * k
            val ty = y - cometVy[i] * 0.2f * k
            val a = min(1f, cometLife[i] * 2f)
            line.shader = LinearGradient(x, y, tx, ty, withAlpha(rgb(255, 250, 230), a), withAlpha(s.corona, 0f), Shader.TileMode.CLAMP)
            line.strokeWidth = 4f * k
            c.drawLine(x, y, tx, ty, line)
            line.shader = null
            glowAt(c, x, y, 14f * k, rgb(255, 250, 230), a)
        }
        if (flash > 0.01f) {
            glow.color = withAlpha(s.corona, flash * 0.07f)
            c.drawRect(0f, 0f, w, h, glow)
        }

        // Two big rocks close to the camera, for depth.
        for (fr in fore) {
            val x = cx + (fr.x + sin(t * 0.3f + fr.s) * 6f - 350f) * k
            val y = cy + (fr.y + cos(t * 0.25f + fr.s) * 5f - 350f) * k
            rockAt(c, x, y, fr.s * k, fr.rot, fr.pa, fr.pd, cx, cy, 0.8f)
        }

        fill.shader = vignette
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
    }

    private fun glowAt(c: Canvas, x: Float, y: Float, radius: Float, color: Int, alpha: Float) {
        if (radius <= 0f) return
        c.save()
        c.translate(x, y)
        c.scale(radius, radius)
        glow.shader = unitGlow
        glow.color = withAlpha(color, alpha)
        glow.colorFilter = android.graphics.PorterDuffColorFilter(withAlpha(color, 1f), PorterDuff.Mode.MULTIPLY)
        c.drawCircle(0f, 0f, 1f, glow)
        glow.colorFilter = null
        glow.shader = null
        c.restore()
    }

    private fun sortByDepth() {
        for (i in 1 until order.size) {
            val v = order[i]
            var j = i - 1
            while (j >= 0 && depth[order[j]] > depth[v]) {
                order[j + 1] = order[j]
                j--
            }
            order[j + 1] = v
        }
    }

    private fun orbit(cx: Float, cy: Float, k: Float, rx: Float, ang: Float, out: FloatArray) {
        val x = cos(ang) * rx * k
        val y = sin(ang) * rx * 0.3f * k
        out[0] = cx + x * TILT_COS - y * TILT_SIN
        out[1] = cy + x * TILT_SIN + y * TILT_COS
    }

    private val pt = FloatArray(2)

    private fun drawRock(c: Canvas, rk: Rock, cx: Float, cy: Float, k: Float) {
        orbit(cx, cy, k, rk.rx, rk.a, pt)
        val d = sin(rk.a)
        val size = rk.s * k * (0.7f + 0.45f * (d + 1f) / 2f)
        val dist = hypot(cx - pt[0], cy - pt[1])
        val strength = (0.6f + 0.4f * (1f - min(1f, dist / (420f * k))) + 0.2f * bass).coerceAtMost(1f)
        rockAt(c, pt[0], pt[1], size, rk.rot, rk.pa, rk.pd, cx, cy, strength)
    }

    /** Draws a rock turned so its lit side faces the sun; one shared gradient does the lighting. */
    private fun rockAt(c: Canvas, x: Float, y: Float, size: Float, rot: Float, pa: FloatArray, pd: FloatArray, cx: Float, cy: Float, strength: Float) {
        val dir = atan2(cy - y, cx - x)
        path.reset()
        for (i in pa.indices) {
            val a = pa[i] + rot - dir
            val px = cos(a) * pd[i]
            val py = sin(a) * pd[i]
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        c.save()
        c.translate(x, y)
        c.rotate(dir * DEG)
        c.scale(size, size)
        if (rockTex.shader != null) c.drawPath(path, rockTex) else { fill.color = rgb(60, 42, 34); c.drawPath(path, fill) }
        rockLight.alpha = (255 * strength).toInt()
        c.drawPath(path, rockLight)
        c.restore()
    }

    private fun drawArcs(c: Canvas, cx: Float, cy: Float, k: Float, t: Float, front: Boolean) {
        line.shader = arcShader
        for (i in 0 until 3) {
            val r = RINGS[i] * k * (1f + 0.06f * bass * (if (i % 2 == 1) 1f else -0.6f))
            matrix.setRotate(-(t * (0.4f + i * 0.15f) + i * 2f) * DEG)
            arcShader?.setLocalMatrix(matrix)
            c.save()
            c.translate(cx, cy)
            c.rotate(TILT * DEG)
            c.scale(1f, 0.3f)
            rect.set(-r, -r, r, r)
            for (q in 0 until 3) {
                line.strokeWidth = ARC_W[q] * k * 1.6f
                line.alpha = (255 * ARC_A[q] * (0.5f + 0.7f * bass)).toInt().coerceIn(0, 255)
                c.drawArc(rect, if (front) 0f else 180f, 180f, false, line)
            }
            c.restore()
        }
        line.shader = null
        line.alpha = 255
    }

    private fun drawSun(c: Canvas, cx: Float, cy: Float, k: Float, t: Float, tex: SolarisTex?) {
        val s = style
        val big = 104f * k * (1f + 0.05f * bass + 0.03f * boost)

        // Corona: swells with the bass.
        val reach = big * (2.6f + 0.9f * bass)
        val q = (0.7f * big / reach).coerceIn(0f, 0.9f)
        glow.shader = RadialGradient(
            cx, cy, reach,
            intArrayOf(withAlpha(s.corona, 0.6f + 0.3f * bass), withAlpha(s.corona, 0.6f + 0.3f * bass), withAlpha(s.corona, 0.22f), withAlpha(s.corona, 0f)),
            floatArrayOf(0f, q, q + 0.25f * (1f - q), 1f), Shader.TileMode.CLAMP,
        )
        glow.color = 0xFFFFFFFF.toInt()
        c.drawCircle(cx, cy, reach, glow)

        // Flame tongues licking off the rim, taller on deep bass.
        glow.shader = RadialGradient(
            cx, cy, big * 1.8f,
            intArrayOf(withAlpha(s.corona, 0.6f), withAlpha(s.corona, 0.6f), withAlpha(s.corona, 0.22f), withAlpha(s.corona, 0f)),
            floatArrayOf(0f, 0.5f, 0.72f, 1f), Shader.TileMode.CLAMP,
        )
        for (i in 0 until FLAMES) {
            val n = 0.5f + 0.5f * sin(t * (1.1f + (i % 5) * 0.37f) + i * 2.1f)
            val a = i * TAU / FLAMES + t * 0.03f + sin(t * 0.7f + i) * 0.04f
            val mul = if (i % 4 == 0) 1.5f else if (i % 2 == 1) 0.5f else 0.9f
            val len = big * (0.06f + 0.06f * n + 0.45f * bass * s.flares * n * mul)
            val wA = 0.045f + 0.04f * n
            val bend = sin(t * 1.3f + i * 1.7f) * 0.12f
            path.reset()
            path.moveTo(cx + cos(a - wA) * big * 0.97f, cy + sin(a - wA) * big * 0.97f)
            path.quadTo(
                cx + cos(a - wA * 0.6f + bend * 0.5f) * (big + len * 0.55f), cy + sin(a - wA * 0.6f + bend * 0.5f) * (big + len * 0.55f),
                cx + cos(a + bend) * (big + len), cy + sin(a + bend) * (big + len),
            )
            path.quadTo(
                cx + cos(a + wA * 0.6f + bend * 0.7f) * (big + len * 0.5f), cy + sin(a + wA * 0.6f + bend * 0.7f) * (big + len * 0.5f),
                cx + cos(a + wA) * big * 0.97f, cy + sin(a + wA) * big * 0.97f,
            )
            path.close()
            c.drawPath(path, glow)
        }
        glow.shader = null

        // Prominence loops.
        line.shader = null
        for (i in 0 until 4) {
            val a = loopA[i] + t * 0.02f
            val hh = big * (1f + loopH[i] * (0.6f + 0.8f * bass * s.flares) * (0.8f + 0.2f * sin(t * loopF[i])))
            path.reset()
            path.moveTo(cx + cos(a) * big, cy + sin(a) * big)
            val mid = a + loopSpan[i] / 2f
            path.quadTo(cx + cos(mid) * hh * 1.25f, cy + sin(mid) * hh * 1.25f, cx + cos(a + loopSpan[i]) * big, cy + sin(a + loopSpan[i]) * big)
            for (q in 0 until 3) {
                line.color = withAlpha(s.corona, LOOP_A[q])
                line.strokeWidth = LOOP_W[q] * k
                c.drawPath(path, line)
            }
        }

        if (s.eclipse) {
            fill.color = 0xFF000000.toInt()
            c.drawCircle(cx, cy, big, fill)
            for (q in 0 until 3) {
                line.color = withAlpha(s.corona, ECL_A[q] * (0.7f + 0.3f * bass))
                line.strokeWidth = ECL_W[q] * k
                c.drawCircle(cx, cy, big, line)
            }
            // Diamond ring: one bright bead on the rim, glowing with the vocals.
            val bx = cx + cos(-2.3f) * big
            val by = cy + sin(-2.3f) * big
            val br = (26f + 20f * vocals) * k
            glowAt(c, bx, by, br, s.corona, 0.6f)
            glowAt(c, bx, by, br * 0.35f, rgb(255, 250, 235), 0.95f)
            return
        }

        c.save()
        path.reset()
        path.addCircle(cx, cy, big, Path.Direction.CW)
        c.clipPath(path)
        if (tex?.sun != null) {
            c.save()
            c.translate(cx, cy)
            c.rotate(t * 0.05f * DEG)
            rect.set(-big * 1.1f, -big * 1.1f, big * 1.1f, big * 1.1f)
            c.drawBitmap(tex.sun, null, rect, bmp)
            c.restore()
        } else {
            c.save()
            c.translate(cx, cy)
            c.scale(big, big)
            fill.shader = plainSun
            c.drawCircle(0f, 0f, 1f, fill)
            fill.shader = null
            c.restore()
        }
        // Darker, redder edge, and a core that glows with the vocals.
        c.save()
        c.translate(cx, cy)
        c.scale(big, big)
        fill.shader = limb
        c.drawCircle(0f, 0f, 1f, fill)
        fill.shader = null
        c.restore()
        glowAt(c, cx - big * 0.15f, cy - big * 0.15f, big * 0.9f, rgb(255, 250, 235), 0.35f + 0.45f * vocals)
        c.restore()
        for (q in 0 until 2) {
            line.color = withAlpha(s.corona, RIM_A[q])
            line.strokeWidth = RIM_W[q] * k
            c.drawCircle(cx, cy, big, line)
        }
    }

    private companion object {
        const val TAU = (2 * PI).toFloat()
        const val DEG = (180.0 / PI).toFloat()
        const val TILT = -0.22f
        val TILT_COS = cos(TILT)
        val TILT_SIN = sin(TILT)
        const val MAX_COMETS = 6
        const val FLAMES = 44
        val RINGS = floatArrayOf(185f, 255f, 335f)
        val ARC_W = floatArrayOf(10f, 4f, 1.6f)
        val ARC_A = floatArrayOf(0.07f, 0.18f, 0.7f)
        val LOOP_W = floatArrayOf(10f, 4f, 1.5f)
        val LOOP_A = floatArrayOf(0.06f, 0.16f, 0.45f)
        val ECL_W = floatArrayOf(18f, 8f, 3f)
        val ECL_A = floatArrayOf(0.12f, 0.3f, 0.95f)
        val RIM_W = floatArrayOf(10f, 3f)
        val RIM_A = floatArrayOf(0.18f, 0.6f)
    }
}
