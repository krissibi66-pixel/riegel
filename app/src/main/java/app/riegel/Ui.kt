package app.riegel

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object P {
    val bg = Color.parseColor("#121211")
    val nav = Color.parseColor("#0C0C0B")
    val card = Color.parseColor("#1C1C1A")
    val line = Color.parseColor("#2C2B28")
    val text = Color.parseColor("#EDEAE3")
    val soft = Color.parseColor("#A9A59C")
    val dim = Color.parseColor("#8E8A82")
    val brass = Color.parseColor("#B8925A")
    val onBrass = Color.parseColor("#14120D")
}

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.font(id: Int): Typeface = ResourcesCompat.getFont(this, id) ?: Typeface.DEFAULT
fun Context.toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

fun Context.box(color: Int, radius: Int = 12, stroke: Int? = null): GradientDrawable = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
    if (stroke != null) setStroke(dp(1), stroke)
}

fun View.tappable(base: GradientDrawable, onClick: () -> Unit) {
    background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), base, context.box(Color.WHITE, 12))
    isClickable = true
    isFocusable = true
    setOnClickListener { onClick() }
}

fun Context.col(pad: Int = 0): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
}
fun Context.row(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    isBaselineAligned = false
    gravity = Gravity.CENTER_VERTICAL
}

fun lp(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

fun Context.txt(t: CharSequence, size: Float = 16f, color: Int = P.text, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        typeface = font(if (bold) R.font.plex_semibold else R.font.plex_regular)
        includeFontPadding = false
        setLineSpacing(0f, 1.25f)
    }

fun Context.big(t: CharSequence, size: Float): TextView = txt(t, size).apply {
    typeface = font(R.font.barlow_semibold)
    setLineSpacing(0f, 0.95f)
}

fun <T : View> LinearLayout.put(v: T, top: Int = 0, params: LinearLayout.LayoutParams = lp()): T {
    params.topMargin = context.dp(top)
    addView(v, params)
    return v
}

fun LinearLayout.gap() = addView(View(context), lp(MATCH, 0, 1f))

fun Context.button(t: String, main: Boolean = true, onClick: () -> Unit): TextView =
    txt(t, 17f, if (main) P.onBrass else P.text, true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(if (main) 60 else 52)
        setPadding(dp(20), dp(12), dp(20), dp(12))
        tappable(if (main) box(P.brass, 6) else box(P.bg, 6, P.line), onClick)
    }

fun Context.link(t: String, onClick: () -> Unit): TextView = txt(t, 13f, P.dim).apply {
    gravity = Gravity.CENTER_VERTICAL
    minHeight = dp(48)
    paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
    isClickable = true
    isFocusable = true
    setOnClickListener { onClick() }
}

/** Zeile mit Name links und Wert rechts. */
fun Context.item(name: String, value: String = "", changed: Boolean = false, enabled: Boolean = true, onClick: () -> Unit): View =
    row().apply {
        minimumHeight = dp(58)
        setPadding(dp(16), dp(12), dp(14), dp(12))
        addView(txt(name, 16f, if (enabled) P.text else P.dim), lp(0, WRAP, 1f))
        addView(txt(value, 15f, if (changed) P.brass else P.soft).apply {
            gravity = Gravity.END
            maxWidth = dp(170)
            setPadding(dp(12), 0, 0, 0)
        }, lp(WRAP, WRAP))
        if (enabled) tappable(box(P.card, 0), onClick) else background = box(P.card, 0)
    }

/** Gruppe von Zeilen in einer Karte. */
fun Context.group(vararg items: View): LinearLayout = col().apply {
    background = box(P.card, 12)
    clipToOutline = true
    items.forEachIndexed { i, v ->
        if (i > 0) addView(View(context).apply { setBackgroundColor(P.line) }, lp(MATCH, dp(1)).apply { marginStart = dp(16) })
        addView(v, lp())
    }
}

fun Context.section(t: String): TextView = txt(t, 13f, P.dim)

fun Context.icon(id: Int, color: Int, size: Int = 22): ImageView = ImageView(this).apply {
    setImageResource(id)
    imageTintList = ColorStateList.valueOf(color)
    layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
}

fun Context.dialog(): MaterialAlertDialogBuilder = MaterialAlertDialogBuilder(this, R.style.Dialog_Riegel)

/** Gemeinsame Basis: Inhalt mit Rand für Status- und Navigationsleiste. */
abstract class Screen : AppCompatActivity() {
    fun show(content: View, scroll: Boolean = true, bottom: View? = null) {
        val outer = col()
        outer.setBackgroundColor(P.bg)
        if (scroll) {
            val s = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(content, FrameLayout.LayoutParams(MATCH, WRAP)) }
            outer.addView(s, lp(MATCH, 0, 1f))
        } else outer.addView(content, lp(MATCH, 0, 1f))
        if (bottom != null) outer.addView(bottom, lp())
        ViewCompat.setOnApplyWindowInsetsListener(outer) { v, i ->
            val b = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(outer)
        ViewCompat.requestApplyInsets(outer)
    }

    /** Unterseite mit Zurück-Pfeil. */
    fun page(title: String): LinearLayout = col().apply {
        setPadding(dp(24), dp(8), dp(24), dp(32))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_back)
            imageTintList = ColorStateList.valueOf(P.soft)
            contentDescription = "Zurück"
            setPadding(0, dp(12), dp(24), dp(12))
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        put(big(title, 40f), 8)
    }
}
