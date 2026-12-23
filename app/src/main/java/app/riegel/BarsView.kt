package app.riegel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Handyzeit pro Nacht als Balken. null = noch nicht gewesen. */
class BarsView(c: Context, private val v: List<Int?>, private val today: Int) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = c.font(R.font.plex_regular); textSize = c.dp(12).toFloat() }
    private val r = RectF()

    init {
        contentDescription = v.mapIndexedNotNull { i, x -> x?.let { "${MainActivity.DAYS[i]} ${MainActivity.mins(it)}" } }.joinToString(", ")
    }

    override fun onDraw(g: Canvas) {
        val max = maxOf(v.filterNotNull().maxOrNull() ?: 0, 30)
        val w = width / 7f
        val base = height - context.dp(26).toFloat()
        val top = context.dp(24).toFloat()
        p.color = P.line
        g.drawRect(0f, base, width.toFloat(), base + context.dp(1), p)
        v.forEachIndexed { i, x ->
            val cx = w * i + w / 2
            t.color = if (i == today) P.text else P.dim
            g.drawText(MainActivity.DAYS[i], cx, height - context.dp(4).toFloat(), t)
            if (x == null) return@forEachIndexed
            val hh = (base - top) * x / max
            p.color = if (i == today) P.brass else 0xFF6E6A62.toInt()
            r.set(cx - w * 0.24f, base - maxOf(hh, context.dp(2).toFloat()), cx + w * 0.24f, base)
            g.drawRoundRect(r, context.dp(3).toFloat(), context.dp(3).toFloat(), p)
            t.color = P.soft
            g.drawText(if (x >= 60) "%d:%02d".format(x / 60, x % 60) else "$x", cx, r.top - context.dp(7), t)
        }
    }
}
