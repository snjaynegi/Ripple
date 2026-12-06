package com.ripple.player.ui.visualizer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import com.ripple.player.audio.AudioFrame
import com.ripple.player.ui.theme.RippleCyan
import com.ripple.player.ui.theme.RippleViolet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Mirrored spectrum ring around the artwork; bass hits send out fading shockwave rings. */
class HaloScene(private val drawDisc: Boolean) : Scene {
    private val rings = ArrayList<FloatArray>() // [age, strength]

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        if (f.bassHit > 0.2f) rings += floatArrayOf(0f, f.bassHit)
        val it = rings.iterator()
        while (it.hasNext()) {
            val r = it.next()
            r[0] += dt
            if (r[0] > LIFE) it.remove()
        }
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val c = center
        val base = size.minDimension * 0.29f
        val maxLen = size.minDimension * 0.19f
        val stroke = size.minDimension * 0.011f
        val energy = f.energy

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(RippleViolet.copy(alpha = 0.10f + 0.35f * energy), Color.Transparent),
                center = c,
                radius = base + maxLen * (0.6f + energy),
            ),
            radius = base + maxLen * (0.6f + energy),
            center = c,
        )

        for (r in rings) {
            val k = r[0] / LIFE
            drawCircle(
                color = RippleCyan.copy(alpha = (1f - k) * (1f - k) * 0.55f * r[1]),
                radius = base + maxLen * (0.15f + 1.6f * k),
                center = c,
                style = Stroke(width = stroke * (1.4f - k)),
            )
        }

        // Bars mirrored left/right: bass at the top, treble at the bottom.
        val n = f.bandCount
        for (i in 0 until n) {
            val v = f.bands[i]
            val len = 2f + maxLen * v
            val color = lerp(RippleViolet, RippleCyan, i / n.toFloat()).copy(alpha = 0.45f + 0.55f * v)
            val u = (i + 0.5f) / n
            for (side in SIDES) {
                val angle = -PI / 2 + side * u * PI
                val dx = cos(angle).toFloat()
                val dy = sin(angle).toFloat()
                drawLine(
                    color = color,
                    start = Offset(c.x + dx * base, c.y + dy * base),
                    end = Offset(c.x + dx * (base + len), c.y + dy * (base + len)),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }

        if (drawDisc) {
            // Stand-in for the album art in picker previews.
            drawCircle(
                brush = Brush.linearGradient(listOf(RippleViolet.copy(alpha = 0.8f), RippleCyan.copy(alpha = 0.6f))),
                radius = size.minDimension * 0.26f,
                center = c,
            )
        }
    }

    private companion object {
        const val LIFE = 1.1f
        val SIDES = intArrayOf(1, -1)
    }
}
