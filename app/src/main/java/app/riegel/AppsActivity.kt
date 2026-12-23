package app.riegel

import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged

/** Apps und Kategorien: Häkchen = gesperrt. */
class AppsActivity : Screen() {
    private var all: List<AppInfo> = emptyList()
    private val icons = HashMap<String, Drawable>()
    private val open = HashSet<Cat>()
    private var q = ""
    private var onlyOpen = false
    private var rows: List<Any> = emptyList()
    private var cfg = Cfg()
    private var base = Cfg()
    private var can = true
    private lateinit var count: TextView
    private lateinit var foot: TextView
    private lateinit var filter: TextView

    private val ad = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (rows[i] is Cat) 0 else 1
        override fun getView(i: Int, old: View?, parent: ViewGroup?): View {
            val r = rows[i]
            val v = (old as? LinearLayout) ?: make(r is Cat)
            val check = v.getChildAt(0) as ImageView
            val pic = v.getChildAt(1) as ImageView
            val name = v.getChildAt(2) as TextView
            val more = v.getChildAt(3) as TextView
            val end = v.getChildAt(4) as ImageView
            if (r is Cat) {
                val apps = all.filter { Rules.catOf(cfg, it.pkg, it.auto) == r }
                val on = cfg.s("cat.${r.name}") == "1"
                mark(check, on, cfg.s("cat.${r.name}") != base.s("cat.${r.name}"))
                check.contentDescription = "${r.label} ${if (on) "gesperrt" else "offen"}"
                check.setOnClickListener { change(mapOf("cat.${r.name}" to if (on) "0" else "1")) }
                name.text = r.label
                more.text = "${apps.count { blocked(it) }} von ${apps.size}"
                end.rotation = if (r in open || q.isNotEmpty()) 270f else 90f
                v.setOnClickListener { if (!open.remove(r)) open += r; refresh() }
                v.setOnLongClickListener(null)
            } else {
                val a = r as AppInfo
                val on = blocked(a)
                mark(check, on, on != Rules.isBlocked(base, a.pkg, a.auto))
                check.contentDescription = "${a.label} ${if (on) "gesperrt" else "offen"}"
                check.setOnClickListener { toggle(a) }
                pic.setImageDrawable(icons[a.pkg])
                name.text = a.label
                more.text = ""
                end.rotation = 0f
                end.setOnClickListener { move(a) }
                v.setOnClickListener { toggle(a) }
            }
            return v
        }
    }

    private fun blocked(a: AppInfo) = Rules.isBlocked(cfg, a.pkg, a.auto)

    private fun mark(v: ImageView, on: Boolean, changed: Boolean) {
        v.setImageResource(if (on) R.drawable.ic_check_on else R.drawable.ic_check_off)
        v.imageTintList = ColorStateList.valueOf(if (on) P.brass else P.dim)
        v.background = if (changed) box(0, 8, P.brass) else null
    }

    private fun make(cat: Boolean): LinearLayout = row().apply {
        minimumHeight = dp(if (cat) 60 else 56)
        setPadding(dp(if (cat) 4 else 16), 0, 0, 0)
        addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER }, LinearLayout.LayoutParams(dp(44), dp(44)))
        addView(ImageView(context).apply { visibility = if (cat) View.GONE else View.VISIBLE }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(8) })
        addView(txt("", if (cat) 18f else 16f, P.text, cat).apply { setPadding(dp(if (cat) 8 else 14), dp(6), dp(8), dp(6)) }, lp(0, WRAP, 1f))
        addView(txt("", 13f, P.dim))
        addView(ImageView(context).apply {
            setImageResource(if (cat) R.drawable.ic_next else R.drawable.ic_move)
            imageTintList = ColorStateList.valueOf(P.dim)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = if (cat) null else "In andere Kategorie verschieben"
        }, LinearLayout.LayoutParams(dp(44), dp(48)))
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = page("Apps").apply { setPadding(dp(20), dp(8), dp(12), 0) }
        count = p.put(txt("", 15f, P.soft), 8)
        val bar = row()
        bar.addView(EditText(this).apply {
            hint = "Suchen"; setSingleLine(); textSize = 16f; typeface = font(R.font.plex_regular)
            setTextColor(P.text); setHintTextColor(P.dim); background = box(P.card, 6); setPadding(dp(16), dp(13), dp(16), dp(13))
            doAfterTextChanged { q = it.toString().trim().lowercase(); refresh() }
        }, lp(0, WRAP, 1f))
        filter = txt("Nur offene", 14f, P.soft).apply {
            gravity = Gravity.CENTER; minHeight = dp(48); setPadding(dp(14), 0, dp(14), 0)
        }
        filter.tappable(box(P.bg, 6, P.line)) { onlyOpen = !onlyOpen; refresh() }
        bar.addView(filter, lp(WRAP, WRAP).apply { marginStart = dp(8); marginEnd = dp(8) })
        p.put(bar, 16)
        p.addView(ListView(this).apply {
            divider = null; adapter = ad; isVerticalScrollBarEnabled = false; selector = android.graphics.drawable.ColorDrawable(0)
        }, lp(MATCH, 0, 1f).apply { topMargin = dp(10) })
        foot = button("") {
            if (Store(this).ready && !Engine.state(this).emergency) AuthActivity.start(this, AuthActivity.REVIEW) else finish()
        }
        p.addView(foot, lp().apply { setMargins(0, dp(8), dp(8), dp(12)) })
        show(p, scroll = false)
        Thread {
            val l = Apps.list(this)
            val ic = l.associate { it.pkg to try { packageManager.getApplicationIcon(it.pkg) } catch (e: Exception) { packageManager.defaultActivityIcon } }
            runOnUiThread { all = l; icons.putAll(ic); refresh() }
        }.start()
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        cfg = Engine.target(this)
        base = Engine.active(this)
        can = !Store(this).ready || Engine.state(this).editable
        val hits = all.filter { (q.isEmpty() || it.label.lowercase().contains(q)) && (!onlyOpen || !blocked(it)) }
        rows = Cat.entries.flatMap { c ->
            val l = hits.filter { Rules.catOf(cfg, it.pkg, it.auto) == c }
            if (l.isEmpty() && (q.isNotEmpty() || onlyOpen)) emptyList()
            else listOf<Any>(c) + if (c in open || q.isNotEmpty() || onlyOpen) l else emptyList()
        }
        val n = all.count { blocked(it) }
        count.text = if (all.isEmpty()) "Apps werden gelesen." else "$n gesperrt, ${all.size - n} offen" + if (can) "" else ". Während der Sperre nur lesbar."
        filter.setTextColor(if (onlyOpen) P.brass else P.soft)
        val d = Engine.draft(this).size
        foot.visibility = if (!Store(this).ready || d > 0) View.VISIBLE else View.GONE
        foot.text = if (!Store(this).ready) "Fertig" else if (d == 1) "1 Änderung bestätigen" else "$d Änderungen bestätigen"
        ad.notifyDataSetChanged()
    }

    private fun change(m: Map<String, String>) {
        if (!Engine.edit(this, m)) toast("Während der Sperre geht das nicht.")
        refresh()
    }

    private fun toggle(a: AppInfo) {
        val want = !blocked(a)
        val byCat = Rules.isBlocked(cfg.with("app.${a.pkg}", ""), a.pkg, a.auto)
        change(mapOf("app.${a.pkg}" to if (byCat == want) "" else if (want) "block" else "open"))
    }

    private fun move(a: AppInfo) {
        if (!can) { toast("Während der Sperre geht das nicht."); return }
        val now = Rules.catOf(cfg, a.pkg, a.auto)
        dialog().setTitle(a.label).setSingleChoiceItems(Cat.entries.map { it.label }.toTypedArray(), now.ordinal) { d, i ->
            d.dismiss()
            val c = Cat.entries[i]
            change(mapOf("appcat.${a.pkg}" to if (c == a.auto) "" else c.name))
        }.setNegativeButton("Abbrechen", null).show()
    }
}
