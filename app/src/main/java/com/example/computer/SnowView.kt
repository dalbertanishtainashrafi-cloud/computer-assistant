package com.example.computer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import java.util.Random
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class SnowView(context: Context) : View(context) {

    private class Flake(
        var x: Float, var y: Float, val r: Float, val speed: Float,
        val sway: Float, val freq: Float, val phase: Float, val alpha: Float
    )

    private val flakes = ArrayList<Flake>()
    private val rnd = Random()
    private val density = resources.displayMetrics.density
    private val flakePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var level = 0f
    private var target = 0f
    private var burst = 0f
    private var time = 0f
    private var last = 0L

    var drawBackground = true
    var glowY = -1f
    var glowBase = -1f
    var flakeCount = 70

    fun setActive(on: Boolean) {
        target = if (on) 1f else 0f
    }

    fun flash() {
        burst = 1f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        flakes.clear()
        repeat(flakeCount) {
            flakes.add(
                Flake(
                    rnd.nextFloat() * w,
                    rnd.nextFloat() * h,
                    (1f + rnd.nextFloat() * 2.2f) * density,
                    (14f + rnd.nextFloat() * 30f) * density,
                    (8f + rnd.nextFloat() * 18f) * density,
                    0.4f + rnd.nextFloat() * 0.9f,
                    rnd.nextFloat() * 6.28f,
                    0.35f + rnd.nextFloat() * 0.65f
                )
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else min(0.05f, (now - last) / 1_000_000_000f)
        last = now
        time += dt
        level += (target - level) * min(1f, dt * 3f)
        burst = max(0f, burst - dt * 1.4f)

        if (drawBackground) canvas.drawColor(0xFF05080F.toInt())

        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = if (glowY >= 0f) glowY else h / 2f
        val base = if (glowBase > 0f) glowBase else min(w, h)
        val pulse = 0.5f + 0.5f * sin(time * 2.4f)
        val radius = base * (0.45f + 0.10f * level + 0.05f * level * pulse + 0.10f * burst)
        val a = (50 + 110 * level + 70 * burst + 25 * level * pulse).toInt().coerceIn(0, 255)
        glowPaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.argb(a, 90, 200, 255), Color.argb(0, 90, 200, 255)),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, glowPaint)

        val speedMul = 0.35f + 0.9f * level + 1.2f * burst
        for (f in flakes) {
            f.y += f.speed * speedMul * dt
            f.x += sin(time * f.freq + f.phase) * f.sway * dt * (0.5f + level)
            if (f.y > h + f.r) {
                f.y = -f.r
                f.x = rnd.nextFloat() * w
            }
            if (f.x < -f.r) f.x = w + f.r else if (f.x > w + f.r) f.x = -f.r
            val fa = (255 * f.alpha * (0.4f + 0.6f * level)).toInt().coerceIn(0, 255)
            flakePaint.color = Color.argb(fa, 255, 255, 255)
            canvas.drawCircle(f.x, f.y, f.r, flakePaint)
        }
        postInvalidateOnAnimation()
    }
}
