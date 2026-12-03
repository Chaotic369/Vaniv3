package com.vani.app.executor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.provider.Settings
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The Vani button from the HTML UI (#orb), drawn natively so it can float over other apps: a thin outer circle,
 * four and three wavy rings and twelve curved spokes that rotate slowly (faster while listening / speaking / working),
 * and a dark centre disc with a mic, which turns into level bars while someone is talking.
 * Geometry is the same as the SVG in assets/ui/index.html (100 x 100 space).
 */
class OrbView(ctx: Context) : View(ctx) {
    var accent = 0xFFEC3B46.toInt()
    /** 0 idle, 1 listening, 2 speaking, 3 working. */
    @Volatile var mode = 0
    @Volatile private var level = 0f
    fun push(l: Float) { if (l > level) level = l }

    private val still = runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFF101010.toInt() }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val wavyA: List<Path> = List(4) { ring(39f, 7f, 5f, it * PI.toFloat() / 2f) }
    private val wavyB: List<Path> = List(3) { ring(28f, 4f, 4f, it * PI.toFloat() * 2f / 3f) }
    private val spokes: Path = Path().apply {
        for (i in 0 until 12) {
            val a = i * 30f
            val (x0, y0) = pt(22f, a); val (x1, y1) = pt(31f, a + 34f); val (x2, y2) = pt(40f, a - 4f); val (x3, y3) = pt(49f, a + 30f)
            moveTo(x0, y0); cubicTo(x1, y1, x2, y2, x3, y3)
        }
    }
    private var spin = 0f
    private var speed = 1f
    private var t = 0f
    private var last = 0L
    private val rect = RectF()

    private fun pt(r: Float, deg: Float): Pair<Float, Float> {
        val a = Math.toRadians(deg.toDouble())
        return (50 + r * cos(a)).toFloat() to (50 + r * sin(a)).toFloat()
    }
    private fun ring(r: Float, amp: Float, k: Float, o: Float): Path = Path().apply {
        for (i in 0 until 120) {
            val (x, y) = pt(r + amp * sin(k * i * PI.toFloat() / 60f + o), i * 3f)
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else min(0.05f, (now - last) / 1_000_000_000f)
        last = now
        if (!still) {
            val target = when (mode) { 1 -> 4f; 2 -> 3f; 3 -> 6f; else -> 1f }
            speed += (target - speed) * min(1f, dt * 2f)
            spin += dt * speed; t += dt
        }
        level *= exp(-dt * 5f)

        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val s = size / 100f
        val active = mode != 0
        val px = resources.displayMetrics.density
        val w = max(if (active) 0.9f else 0.6f, 1.1f * px / s)
        c.save()
        c.translate((width - size) / 2f, (height - size) / 2f)
        c.scale(s, s)

        line.color = accent
        if (active) { line.alpha = 70; line.strokeWidth = w * 3.2f; c.drawCircle(50f, 50f, 48f, line) }
        line.alpha = if (active) 255 else 165; line.strokeWidth = w
        c.drawCircle(50f, 50f, 49f, line)
        for (i in wavyA.indices) { c.save(); c.rotate(spin * 4f, 50f, 50f); c.drawPath(wavyA[i], line); c.restore() }
        for (i in wavyB.indices) { c.save(); c.rotate(-spin * 6f, 50f, 50f); c.drawPath(wavyB[i], line); c.restore() }
        c.save(); c.rotate(spin * 2f, 50f, 50f); c.drawPath(spokes, line); c.restore()

        // centre disc
        c.drawCircle(50f, 50f, 20.7f, fill)
        line.alpha = 255; line.strokeWidth = max(0.8f, 1f * px / s)
        c.drawCircle(50f, 50f, 20.7f, line)
        if ((mode == 1 || mode == 2) && level > 0.04f) {
            bar.color = accent
            for (i in 0 until 5) {
                val h = 4f + 20f * level * (0.55f + 0.45f * sin(t * 11f + i * 1.3f))
                rect.set(50f - 11.5f + i * 5.2f, 50f - h / 2f, 50f - 11.5f + i * 5.2f + 3.2f, 50f + h / 2f)
                c.drawRoundRect(rect, 1.6f, 1.6f, bar)
            }
        } else {
            bar.color = accent
            rect.set(45f, 36f, 55f, 55f); c.drawRoundRect(rect, 5f, 5f, bar)
            line.strokeWidth = max(1.6f, 1.4f * px / s)
            rect.set(40f, 42f, 60f, 62f); c.drawArc(rect, 0f, 180f, false, line)
            c.drawLine(50f, 62f, 50f, 67f, line); c.drawLine(44f, 67f, 56f, 67f, line)
        }
        c.restore()
        if (!still) postInvalidateOnAnimation()
    }
}
