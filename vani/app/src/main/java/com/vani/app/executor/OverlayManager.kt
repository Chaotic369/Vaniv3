package com.vani.app.executor

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.vani.app.VaniApp

/**
 * Floating status pill (with Stop) and recorder bubble. Uses TYPE_ACCESSIBILITY_OVERLAY while the accessibility
 * service is connected (no overlay permission needed); otherwise TYPE_APPLICATION_OVERLAY if "Display over other apps" is granted.
 */
class OverlayManager(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var svc: VaniAccessibilityService? = null
    private var pill: View? = null
    private var bubble: View? = null
    private var floatBtn: View? = null
    private var liveView: View? = null
    private var liveText: TextView? = null
    private var liveOrb: OrbView? = null
    private var liveCap: View? = null
    private val accent = Color.parseColor("#b3202b")
    companion object { const val ORB_IDLE = 0; const val ORB_LISTENING = 1; const val ORB_SPEAKING = 2; const val ORB_WORKING = 3 }

    fun attach(s: VaniAccessibilityService) { svc = s }
    fun detach() { main.post { hideAll(); svc = null } }

    private fun wm(): WindowManager? = (svc ?: ctx).getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private fun canDraw() = svc != null || Settings.canDrawOverlays(ctx)
    private fun lp(gravity: Int, y: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        if (svc != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT
    ).apply { this.gravity = gravity; this.y = y }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
    private fun chip(text: String, bg: Int = accent) = TextView(svc ?: ctx).apply {
        this.text = text; setTextColor(Color.WHITE); textSize = 13f; setPadding(dp(14), dp(8), dp(14), dp(8))
        background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(bg) }
    }

    /** Pass null to hide. Shows text and a Stop control that aborts the running action immediately. */
    fun showPill(text: String?) = main.post {
        pill?.let { runCatching { wm()?.removeView(it) } }; pill = null
        if (text == null || !canDraw()) return@post
        val row = LinearLayout(svc ?: ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(Color.parseColor("#E6101010")) }
            setPadding(dp(6), dp(4), dp(6), dp(4))
            addView(TextView(context).apply { this.text = text.take(40); setTextColor(Color.WHITE); textSize = 13f; setPadding(dp(12), 0, dp(10), 0) })
            addView(chip("Stop").apply { setOnClickListener { VaniApp.get(ctx).controller.stop() } })
        }
        runCatching { wm()?.addView(row, lp(Gravity.TOP or Gravity.CENTER_HORIZONTAL, dp(48))); pill = row }
    }

    /** Recorder bubble: draggable, tap to finish recording. */
    fun showRecorder(onStop: () -> Unit, countText: () -> String) = main.post {
        bubble?.let { runCatching { wm()?.removeView(it) } }
        if (!canDraw()) return@post
        val v = chip("● ${countText()} · tap to stop")
        val p = lp(Gravity.TOP or Gravity.END, dp(120)).apply { x = dp(12) }
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = p.x; oy = p.y; moved = false }
                MotionEvent.ACTION_MOVE -> { val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt(); if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > 12) moved = true
                    p.x = ox - dx; p.y = oy + dy; wm()?.updateViewLayout(v, p) }
                MotionEvent.ACTION_UP -> if (!moved) onStop()
            }; true
        }
        runCatching { wm()?.addView(v, p); bubble = v }
    }
    fun updateRecorder(text: String) = main.post { (bubble as? TextView)?.text = "● $text · tap to stop" }
    fun hideRecorder() = main.post { bubble?.let { runCatching { wm()?.removeView(it) } }; bubble = null }

    /**
     * Live mode overlay: the Vani orb fades in large in the middle of the screen, holds for a moment, then shrinks and
     * glides to the corner. Beside it a small caption shows live speech (you / Vani) with an End control. Drag the orb
     * to move it; tap it to hide or show the caption.
     */
    fun showLive(onEnd: () -> Unit) = main.post {
        removeLiveNow()
        if (!canDraw()) return@post
        val c = svc ?: ctx
        val dm = ctx.resources.displayMetrics
        val big = dp(190); val small = dp(58); val endX = dp(10); val endY = dp(84)
        val orb = OrbView(c)
        val tv = TextView(c).apply { text = "Connecting…"; setTextColor(Color.WHITE); textSize = 12f; maxLines = 3; maxWidth = dp(230); setPadding(dp(10), dp(4), dp(8), dp(4)) }
        val cap = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE; alpha = 0f
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(Color.parseColor("#CC101010")) }
            setPadding(dp(4), dp(3), dp(4), dp(3))
            addView(tv)
            addView(chip("End").apply { textSize = 11f; setPadding(dp(10), dp(4), dp(10), dp(4)); setOnClickListener { onEnd() } })
        }
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; alpha = 0f
            addView(orb, LinearLayout.LayoutParams(big, big))
            addView(cap, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
        }
        val p = lp(Gravity.TOP or Gravity.START, 0).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE   // pass touches through while it is large
            x = (dm.widthPixels - big) / 2; y = (dm.heightPixels - big) / 2
        }
        val startX = p.x; val startY = p.y
        // drag + tap on the orb once it is small
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        orb.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = p.x; oy = p.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > 12) moved = true
                    if (moved) { p.x = (ox + dx).coerceIn(0, dm.widthPixels - dp(60)); p.y = (oy + dy).coerceIn(0, dm.heightPixels - dp(100)); runCatching { wm()?.updateViewLayout(root, p) } }
                }
                MotionEvent.ACTION_UP -> if (!moved) { cap.animate().cancel(); if (cap.visibility == View.VISIBLE) cap.animate().alpha(0f).setDuration(160).withEndAction { cap.visibility = View.GONE }.start() else { cap.visibility = View.VISIBLE; cap.animate().alpha(1f).setDuration(200).start() } }
            }; true
        }
        runCatching { wm()?.addView(root, p); liveView = root; liveText = tv; liveOrb = orb; liveCap = cap } .onFailure { return@post }

        // 1) fade in (orb grows slightly), 2) hold, 3) shrink + glide to the corner, 4) caption fades in
        val calm = Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        root.animate().alpha(1f).setDuration(if (calm) 0 else 750).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        orb.scaleX = 0.7f; orb.scaleY = 0.7f
        orb.animate().scaleX(1f).scaleY(1f).setDuration(if (calm) 0 else 750).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        main.postDelayed({
            if (liveView !== root) return@postDelayed
            p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            val va = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = if (calm) 0 else 520; interpolator = android.view.animation.AccelerateDecelerateInterpolator()
                addUpdateListener { a ->
                    val f = a.animatedValue as Float
                    val sz = (big + (small - big) * f).toInt()
                    orb.layoutParams = (orb.layoutParams as LinearLayout.LayoutParams).apply { width = sz; height = sz }
                    p.x = (startX + (endX - startX) * f).toInt(); p.y = (startY + (endY - startY) * f).toInt()
                    if (liveView === root) runCatching { wm()?.updateViewLayout(root, p) }
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(an: android.animation.Animator) {
                        if (liveView !== root) return
                        cap.visibility = View.VISIBLE; cap.animate().alpha(1f).setDuration(260).start()
                    }
                })
            }
            va.start()
        }, if (calm) 0L else 1250L)
    }
    fun updateLive(text: String) = main.post {
        val tv = liveText ?: return@post
        val you = text.startsWith("You:"); val vani = text.startsWith("Vani:")
        if (you || vani) {
            val n = if (you) 4 else 5
            val sp = android.text.SpannableString(text)
            sp.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor(if (you) "#FFB020" else "#EC3B46")), 0, n, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, n, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            tv.text = sp
        } else tv.text = text
    }
    /** 0 connecting / idle, 1 listening, 2 speaking, 3 working. */
    fun setLiveMode(m: Int) { liveOrb?.mode = m }
    /** Audio level 0..1 from the microphone or Vani's voice, any thread. */
    fun pushLiveLevel(l: Float) { liveOrb?.push(l) }
    private fun removeLiveNow() { liveView?.let { v -> v.animate().cancel(); runCatching { wm()?.removeView(v) } }; liveView = null; liveText = null; liveOrb = null; liveCap = null }
    fun hideLive() = main.post {
        val v = liveView ?: return@post
        v.animate().alpha(0f).setDuration(220).withEndAction { if (liveView === v) removeLiveNow() else runCatching { wm()?.removeView(v) } }.start()
    }

        /** Persistent floating mic button trigger. */
    fun showFloatingButton(on: Boolean) = main.post {
        floatBtn?.let { runCatching { wm()?.removeView(it) } }; floatBtn = null
        if (!on || !canDraw()) return@post
        val v = chip("🎙")
        val p = lp(Gravity.CENTER_VERTICAL or Gravity.END, 0)
        v.setOnClickListener { VaniApp.get(ctx).live.trigger("Floating button") }
        runCatching { wm()?.addView(v, p); floatBtn = v }
    }
    fun hideAll() { removeLiveNow(); pill?.let { runCatching { wm()?.removeView(it) } }; bubble?.let { runCatching { wm()?.removeView(it) } }; floatBtn?.let { runCatching { wm()?.removeView(it) } }; pill = null; bubble = null; floatBtn = null }
}
