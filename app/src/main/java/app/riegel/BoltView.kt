package app.riegel

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator

/** Der Türriegel: eine Metallstange, die in den Anschlag rechts fährt. */
class BoltView(c: Context, private val small: Boolean = false) : View(c) {
    var progress = 0.06f
        set(v) { field = v; invalidate() }
    var onTap: (() -> Unit)? = null
    var onHold: (() -> Unit)? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val r = RectF()
    private var anim: ValueAnimator? = null
    private var held = false
    private val hold = Runnable { held = true; onHold?.invoke() }

    fun slideTo(p: Float, ms: Long = 420, done: () -> Unit = {}) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(progress, p).apply {
            duration = ms
            interpolator = if (p > progress) AccelerateInterpolator() else DecelerateInterpolator()
            addUpdateListener { progress = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) = done()
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.removeAllListeners()
        anim?.cancel()
        removeCallbacks(hold)
        super.onDetachedFromWindow()
    }

    override fun onMeasure(w: Int, h: Int) {
        val hh = context.dp(if (small) 30 else 88)
        setMeasuredDimension(if (small) context.dp(72) else MeasureSpec.getSize(w), hh)
    }

    override fun onDraw(g: Canvas) {
        val u = height / (if (small) 60f else 88f)
        val w = width.toFloat()
        val mid = height / 2f
        val catchW = 30 * u
        val rad = 4 * u
        // Führung
        fill.shader = null
        fill.color = P.card
        r.set(0f, mid - 14 * u, w - catchW / 2, mid + 14 * u)
        g.drawRoundRect(r, rad, rad, fill)
        edge.color = P.line
        edge.strokeWidth = context.dp(1).toFloat()
        g.drawRoundRect(r, rad, rad, edge)
        // Anschlag hinten
        fill.color = 0xFF262522.toInt()
        r.set(w - catchW, mid - 27 * u, w, mid + 27 * u)
        g.drawRoundRect(r, rad, rad, fill)
        // Stange
        val minW = 46 * u
        val x = minW + (w - catchW * 0.4f - minW) * progress.coerceIn(0f, 1f)
        fill.shader = LinearGradient(0f, mid - 14 * u, 0f, mid + 14 * u,
            intArrayOf(0xFFCFCBC2.toInt(), 0xFF8D8981.toInt(), 0xFF6E6A62.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        r.set(0f, mid - 14 * u, x, mid + 14 * u)
        g.drawRoundRect(r, rad, rad, fill)
        // Bügel des Anschlags liegt über der Stange
        fill.shader = null
        fill.color = 0xFF302E2A.toInt()
        r.set(w - catchW, mid - 27 * u, w - catchW * 0.55f, mid + 27 * u)
        g.drawRoundRect(r, rad / 2, rad / 2, fill)
        edge.color = 0xFF45423C.toInt()
        r.set(w - catchW, mid - 27 * u, w, mid + 27 * u)
        g.drawRoundRect(r, rad, rad, edge)
        // Griff
        val k = (x - 40 * u).coerceAtMost(w - catchW - 24 * u)
        fill.shader = LinearGradient(0f, mid - 34 * u, 0f, mid + 8 * u, 0xFFD4B07A.toInt(), 0xFF9C7A45.toInt(), Shader.TileMode.CLAMP)
        r.set(k, mid - 34 * u, k + 18 * u, mid + 8 * u)
        g.drawRoundRect(r, 3 * u, 3 * u, fill)
        fill.shader = null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (onTap == null) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { held = false; postDelayed(hold, 650) }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold)
                if (!held && e.eventTime - e.downTime < 650) performClick()
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onTap?.invoke()
        return true
    }
}
