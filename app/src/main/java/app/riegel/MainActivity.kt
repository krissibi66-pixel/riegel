package app.riegel

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout

class MainActivity : NfcScreen() {
    private var tab = 0
    private var bolt: BoltView? = null
    private var sig = ""
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { if (tab == 0) refreshHome(); h.postDelayed(this, 2000) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        tab = b?.getInt("tab") ?: intent.getIntExtra("tab", 0)
    }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("tab", tab) }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); if (i.hasExtra("tab")) tab = i.getIntExtra("tab", 0) }

    override fun onResume() {
        super.onResume()
        val s = Store(this)
        if (s.role == "key") { startActivity(Intent(this, KeyModeActivity::class.java)); finish(); return }
        if (!s.ready) { startActivity(Intent(this, SetupActivity::class.java)); finish(); return }
        Engine.changed(this)
        render()
        h.removeCallbacks(tick)
        h.postDelayed(tick, 5000)
        if (s.bool("travel")) Where.check(this) { if (it != Where.Place.AWAY) { Engine.setTravel(this, false); render() } }
    }
    override fun onPause() { super.onPause(); h.removeCallbacks(tick) }

    public override fun onKey(key: Key) {
        if (Engine.draft(this).isNotEmpty() && Engine.state(this).editable) { AuthActivity.start(this, AuthActivity.REVIEW); return }
        val r = Engine.tap(this, key)
        val b = bolt
        toast(Engine.say(this, r))
        when {
            b == null || r in setOf(Tap.USED, Tap.TIMER, Tap.EARLY, Tap.UNKNOWN, Tap.NOT_READY) -> render()
            else -> b.slideTo(if (r == Tap.LOCKED || r == Tap.CLOSED) 1f else 0.06f) { render() }
        }
    }

    fun render() {
        if (isDestroyed) return
        bolt = null
        val body = when (tab) { 1 -> stats(); 2 -> times(); 3 -> settings(); else -> home() }
        show(body, bottom = nav())
    }

    private fun nav(): View = row().apply {
        setBackgroundColor(P.nav)
        listOf("Riegel" to R.drawable.ic_riegel, "Statistik" to R.drawable.ic_stats, "Zeiten" to R.drawable.ic_times, "Einstellungen" to R.drawable.ic_settings)
            .forEachIndexed { i, (n, ic) ->
                val on = i == tab
                addView(col().apply {
                    gravity = Gravity.CENTER
                    addView(icon(ic, if (on) P.brass else P.dim))
                    addView(txt(n, 11.5f, if (on) P.brass else P.dim).apply { gravity = Gravity.CENTER; setPadding(0, dp(5), 0, 0) }, lp(WRAP, WRAP))
                    isClickable = true; isFocusable = true; contentDescription = n; isSelected = on
                    setOnClickListener { tab = i; render() }
                }, lp(0, dp(72), 1f))
            }
    }

    // --- Riegel --------------------------------------------------------------

    private fun homeSig(st: St) = "${st.locked}${st.openLeft > 0}${Rules.mins(st.openLeft)}${Rules.mins(st.left)}${st.hold}${st.waitLeft?.let { Rules.mins(it) }}${st.freeNext}${st.auto}${st.manual}${st.start}${st.joker}${st.travel}${st.emergency}${Engine.serviceOn(this)}${Engine.draft(this).size}"

    private fun refreshHome() {
        val st = Engine.state(this)
        if (homeSig(st) != sig) {
            val b = bolt
            if (st.locked && b != null && b.progress < 1f) b.slideTo(1f) { render() } else render()
        } else bolt?.progress = progress(st)
    }

    private fun progress(st: St) =
        if (!st.locked && (st.travel || st.openLeft > 0)) 0.06f else Rules.boltProgress(st.now, st.start, st.locked)

    private fun home(): View {
        val s = Store(this)
        val st = Engine.state(this)
        sig = homeSig(st)
        val cfg = Engine.active(this)
        val p = col().apply { setPadding(dp(28), dp(56), dp(28), dp(16)) }
        val (over, time) = when {
            st.hold && st.waitLeft == null -> "Freier Tag" to "Noch zu"
            st.hold && st.waitLeft == 0L -> "Timer fertig" to "Bereit"
            st.hold -> "Timer läuft, noch" to "${Rules.mins(st.waitLeft!!)} min"
            st.openLeft > 0 -> "Offen, noch" to "${Rules.mins(st.openLeft)} min"
            st.locked -> "Zu bis" to Rules.hm(Rules.minute(st.end))
            st.travel -> "Unterwegs" to "Offen"
            else -> "Sperrt um" to Rules.hm(Rules.minute(st.start))
        }
        p.put(txt(over, 15f, P.soft))
        p.put(big(time, 112f), 2)
        val mode = when {
            st.joker && !st.locked -> "Heute Nacht frei"
            st.hold -> "Offen von selbst ab ${Rules.hm(cfg.i("cap"))}"
            st.auto && st.freeNext -> "Danach freier Tag"
            st.manual && !st.auto -> "Von Hand"
            s.long("grace") > 0 && st.start == Engine.ldt(s.long("grace")) -> "Erster Abend"
            st.byAlarm -> "Abend, nach dem Wecker"
            else -> "Abend"
        }
        val sub = row().apply {
            minimumHeight = dp(48)
            addView(txt("$mode · ${Apps.countBlocked(context, cfg)} Apps gesperrt", 15f, P.soft))
            addView(icon(R.drawable.ic_next, P.dim, 16).apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(6) })
            isClickable = true; isFocusable = true
            setOnClickListener { startActivity(Intent(context, AppsActivity::class.java)) }
        }
        p.put(sub)

        val b = BoltView(this).apply {
            progress = progress(st)
            contentDescription = if (st.locked) "Riegel ist zu" else "Riegel. Antippen oder halten zum Sperren"
        }
        bolt = b
        if (!st.locked && !st.auto && !st.hold) {
            b.onTap = { askLock() }
            b.onHold = { lockNow() }
        }
        p.put(b, 36)
        val legend = FrameLayout(this)
        fun leg(t: String, g: Int) = legend.addView(txt(t, 12.5f, P.dim), FrameLayout.LayoutParams(WRAP, WRAP, g))
        when {
            st.hold && st.waitLeft == null -> leg("Einmal antippen startet den Timer", Gravity.CENTER)
            st.hold && st.waitLeft != 0L -> leg("Danach nochmals antippen", Gravity.CENTER)
            st.hold -> leg(Engine.hint(this), Gravity.CENTER)
            st.locked && st.auto -> leg(if (st.left > 0) "${Rules.minutes(st.left)} Guthaben" else "Guthaben leer", Gravity.CENTER)
            st.locked -> leg(Engine.hint(this), Gravity.CENTER)
            st.openLeft > 0 -> leg("Nochmals antippen sperrt, der Rest bleibt", Gravity.CENTER)
            st.travel -> leg("Zuhause geht der Modus von selbst aus", Gravity.CENTER)
            else -> {
                leg(Rules.hm(Rules.minute(st.start.minusHours(3))), Gravity.START)
                leg("Tippen oder halten", Gravity.CENTER)
                leg(Rules.hm(Rules.minute(st.start)), Gravity.END)
            }
        }
        p.put(legend, 6)

        // Joker und Streak
        val used = Engine.jokersUsed(this, st.night)
        val total = cfg.i("jokers")
        val tiles = row().apply { gravity = Gravity.TOP }
        val j = tile("Joker").apply {
            val dots = row()
            repeat(total) { i ->
                dots.addView(View(context).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        if (i < total - used) setColor(P.brass) else setStroke(dp(1) + 1, 0xFF55534D.toInt())
                    }
                }, LinearLayout.LayoutParams(dp(11), dp(11)).apply { marginEnd = dp(7) })
            }
            put(dots, 14)
            contentDescription = "Noch ${(total - used).coerceAtLeast(0)} von $total Jokern. Heute Nacht frei einlösen"
            tappable(box(P.card, 12)) { askJoker() }
        }
        val streak = s.long("streak")
        val f = tile("In Folge").apply {
            put(big(if (streak == 1L) "1 Nacht" else "$streak Nächte", 27f), 6)
            tappable(box(P.card, 12)) { tab = 1; render() }
        }
        tiles.addView(j, LinearLayout.LayoutParams(0, dp(82), 1f).apply { marginEnd = dp(12) })
        tiles.addView(f, LinearLayout.LayoutParams(0, dp(82), 1f))
        p.put(tiles, 36)

        // Höchstens ein Hinweis
        val d = Engine.draft(this).size
        when {
            !Engine.serviceOn(this) -> p.put(note("Der Sperrdienst ist aus") { Perm.openAccessibility(this) }, 12)
            st.emergency -> p.put(note("Einstellungen offen bis ${Rules.hm(Rules.minute(Engine.ldt(s.long("emergencyUntil"))))}") { tab = 3; render() }, 12)
            d > 0 -> p.put(note(if (d == 1) "1 Änderung wartet auf den Schlüssel" else "$d Änderungen warten auf den Schlüssel") { AuthActivity.start(this, AuthActivity.REVIEW) }, 12)
            nfcHint() == "NFC ist aus." -> p.put(note("NFC ist aus") { openNfcSwitch() }, 12)
            !st.locked && !Perm.battery(this) -> p.put(note("Akku-Ausnahme erlauben") { Perm.askBattery(this) }, 12)
        }
        p.gap()
        p.put(link(if (st.travel) "Unterwegs ausschalten" else "Unterwegs") { travel(st) }.apply { gravity = Gravity.CENTER }, 12)
        return p
    }

    private fun tile(name: String): LinearLayout = col(16).apply { background = box(P.card, 12); addView(txt(name, 13f, P.dim)) }

    private fun note(t: String, go: () -> Unit): View = row().apply {
        minimumHeight = dp(52)
        setPadding(dp(16), dp(10), dp(12), dp(10))
        addView(txt(t, 15f), lp(0, WRAP, 1f))
        addView(icon(R.drawable.ic_next, P.brass, 18))
        tappable(box(P.bg, 12, P.brass), go)
    }

    private fun askLock() {
        Engine.lockProblem(this)?.let { toast(it); return }
        dialog().setTitle("Jetzt sperren?")
            .setMessage("${Apps.countBlocked(this, Engine.active(this))} Apps gehen zu. Öffnen kannst du sie mit deinem Schlüssel.")
            .setPositiveButton("Sperren") { _, _ -> lockNow() }.setNegativeButton("Abbrechen", null).show()
    }

    private fun lockNow() {
        Engine.lockProblem(this)?.let { toast(it); return }
        bolt?.slideTo(1f) { Engine.lockNow(this); render() }
    }

    private fun askJoker() {
        Engine.jokerProblem(this)?.let { toast(it); return }
        val f = field("Wofür?", "")
        val d = dialog().setTitle("Heute Nacht frei").setMessage("Riegel geht dann erst um ${Rules.hm(Engine.active(this).i("jokerLock"))} zu.")
            .setView(wrap(f)).setPositiveButton("Einlösen", null).setNegativeButton("Abbrechen", null).create()
        d.setOnShowListener {
            d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (f.text.isBlank()) f.error = "Kurz aufschreiben" else {
                    if (!Engine.useJoker(this, f.text.toString())) toast("Das geht gerade nicht.")
                    d.dismiss(); render()
                }
            }
        }
        d.show()
    }

    private fun travel(st: St) {
        if (st.travel) { Engine.setTravel(this, false); render(); return }
        if (Engine.active(this).s("home").isEmpty()) { toast("Lege zuerst in den Einstellungen dein Zuhause fest."); return }
        if (!Where.allowedAlways(this)) { Perm.askLocation(this); return }
        toast("Standort wird geprüft.")
        Where.check(this) {
            if (isDestroyed) return@check
            when (it) {
                Where.Place.AWAY -> { Engine.setTravel(this, true); render() }
                Where.Place.HOME -> toast("Du bist zuhause. Hier geht der Modus nicht.")
                Where.Place.UNCLEAR -> toast("Der Standort ist unklar. Das zählt als zuhause.")
            }
        }
    }

    // --- Statistik -------------------------------------------------------------

    private fun stats(): View {
        val s = Store(this)
        val st = Engine.state(this)
        val p = tabPage("Statistik")
        val t = row()
        t.addView(tile("In Folge").apply { put(big("${s.long("streak")}", 44f), 4) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(12) })
        t.addView(tile("Rekord").apply { put(big("${s.long("best")}", 44f), 4) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        p.put(t, 24)
        if (!Usage.allowed(this)) {
            p.put(txt("Für die Handyzeit braucht Riegel Zugriff auf die Nutzungsdaten.", 16f, P.soft), 28)
            p.put(button("Erlauben", false) { Perm.openUsage(this) }, 14)
        } else {
            val monday = Rules.weekStart(st.night)
            val days = (0L..6L).map { monday.plusDays(it) }
            val use = days.map { if (it.isAfter(st.night)) null else Usage.get(this, it) }
            p.put(section("Handyzeit nach 22:00, diese Woche"), 32)
            p.put(BarsView(this, use.map { u -> u?.values?.sum()?.div(60_000)?.toInt() }, days.indexOf(st.night)), 14, lp(MATCH, dp(170)))
            val sum = HashMap<String, Long>()
            use.filterNotNull().forEach { m -> m.forEach { (k, v) -> sum[k] = (sum[k] ?: 0) + v } }
            val top = sum.entries.sortedByDescending { it.value }.filter { it.value >= 60_000 }.take(3)
            p.put(section("Grösste Zeitfresser"), 32)
            if (top.isEmpty()) p.put(txt("Noch nichts gemessen.", 16f, P.soft), 12)
            else p.put(group(*top.map { (k, v) ->
                row().apply {
                    minimumHeight = dp(60); setPadding(dp(16), dp(10), dp(16), dp(10))
                    addView(android.widget.ImageView(context).apply { try { setImageDrawable(packageManager.getApplicationIcon(k)) } catch (e: Exception) { } }, LinearLayout.LayoutParams(dp(32), dp(32)))
                    addView(txt(Apps.label(context, k), 16f).apply { setPadding(dp(14), 0, 0, 0) }, lp(0, WRAP, 1f))
                    addView(txt(mins((v / 60_000).toInt()), 15f, P.soft))
                }
            }.toTypedArray()), 12)
        }
        p.put(section("Joker diese Woche"), 32)
        val monday = Rules.weekStart(st.night)
        val js = (0L..6L).mapNotNull { d -> monday.plusDays(d).let { x -> s.night(x.toString()).optString("joker").takeIf { it.isNotEmpty() }?.let { x to it } } }
        if (js.isEmpty()) p.put(txt("Keiner benutzt.", 16f, P.soft), 12)
        else js.forEach { (d, why) -> p.put(txt("${DAYS[d.dayOfWeek.value - 1]}: $why", 16f), 12) }
        return p
    }

    // --- Zeiten ------------------------------------------------------------------

    private val can get() = Engine.state(this).editable

    private fun tabPage(t: String) = col().apply { setPadding(dp(24), dp(40), dp(24), dp(32)); addView(big(t, 44f)) }

    private fun times(): View {
        val st = Engine.state(this)
        val ok = st.editable
        val open = st.emergency || (ok && Engine.timesOpen(this))
        val p = tabPage("Zeiten")
        readOnly(p, ok)
        if (ok && !st.emergency) hurdle(p)
        TimesForm.add(this, p, open, ok) { m ->
            if (!Engine.edit(this, m)) toast("Das geht gerade nicht.")
            render()
        }
        val s = Store(this)
        p.put(section("Erinnerung"), 28)
        p.put(group(
            item("Vor der Sperre", Sched.remindMin(s).let { if (it == 0) "Aus" else "$it Minuten" }, enabled = ok) {
                val o = listOf(0, 15, 30, 45, 60, 90, 120)
                pick("Erinnerung", o.map { if (it == 0) "Aus" else "$it Minuten" }, o.indexOf(Sched.remindMin(s))) { s.put("remindMin", "${o[it]}"); Engine.changed(this); render() }
            },
            item("Text", Sched.remindText(s), enabled = ok) { ask("Text der Erinnerung", Sched.remindText(s)) { s.put("remindText", it.ifBlank { "Bald ist zu" }); render() } },
        ), 10)
        pendingNote(p)
        return p
    }

    private fun stamp(ms: Long): String = Engine.ldt(ms).let { "${DAYS[it.dayOfWeek.value - 1]} ${Rules.hm(Rules.minute(it))}" }

    private fun hurdle(p: LinearLayout) {
        val at = Engine.timesAt(this)
        when {
            at == null -> {
                p.put(txt("Die Zeiten sind fest. Zum Ändern brauchst du den Schlüssel und 24 Stunden Geduld.", 15f, P.soft), 12)
                p.put(button("Änderung anfragen", false) { AuthActivity.start(this, AuthActivity.TIMES) }, 16)
            }
            !Engine.timesOpen(this) -> {
                p.put(txt("Angefragt. Änderbar ab ${stamp(at)}.", 15f, P.soft), 12)
                p.put(link("Anfrage zurückziehen") { Engine.cancelTimes(this); render() }, 4)
            }
            else -> p.put(txt("Änderbar bis ${stamp(at + 24 * 3600_000L)}. Danach mit dem Schlüssel bestätigen.", 15f, P.soft), 12)
        }
    }

    private fun readOnly(p: LinearLayout, ok: Boolean) {
        val n = Engine.draft(this).size
        if (!ok) p.put(txt("Während der Sperre nur lesbar.", 15f, P.soft), 12)
        else if (n > 0) p.put(note(if (n == 1) "1 Änderung wartet auf den Schlüssel" else "$n Änderungen warten auf den Schlüssel") { AuthActivity.start(this, AuthActivity.REVIEW) }, 20)
    }

    private fun pendingNote(p: LinearLayout) {
        val n = Engine.pending(this)
        if (n.isEmpty()) return
        val a = Engine.active(this)
        val at = Engine.ldt(Store(this).long("pendingAt"))
        p.put(section("Bestätigt, gilt ab ${DAYS[at.dayOfWeek.value - 1]} ${Rules.hm(Rules.minute(at))}"), 28)
        n.forEach { (k, v) -> p.put(txt(Apps.describe(this, a, k, v), 15f, P.soft), 8) }
    }

    private fun edit(k: String, v: String) {
        if (!Engine.edit(this, mapOf(k to v))) toast("Während der Sperre geht das nicht.")
        render()
    }

    // --- Einstellungen ------------------------------------------------------------

    private fun settings(): View {
        val s = Store(this)
        val t = Engine.target(this)
        val b = Engine.active(this)
        val ok = can
        val p = tabPage("Einstellungen")
        readOnly(p, ok)
        p.put(section("Sperre"), 28)
        p.put(group(
            item("Apps", "${Apps.countBlocked(this, t)} gesperrt") { startActivity(Intent(this, AppsActivity::class.java)) },
            item("Schlüssel", "${s.keys().size}") { startActivity(Intent(this, KeysActivity::class.java)) },
            item("Android-Einstellungen mitsperren", if (t.s("strict") == "1") "Ja" else "Nein", t.s("strict") != b.s("strict"), ok) { edit("strict", if (t.s("strict") == "1") "0" else "1") },
            item("Sprachassistent erlauben", if (t.s("assist") == "1") "Ja" else "Nein", t.s("assist") != b.s("assist"), ok) { edit("assist", if (t.s("assist") == "1") "0" else "1") },
        ), 10)
        p.put(section("Sperrbildschirm"), 28)
        p.put(group(
            item("«Frage parken» öffnet", t.s("note").let { if (it.isEmpty()) "Nichts" else Apps.label(this, it) }, t.s("note") != b.s("note"), ok) { pickNote() },
            item("Hinweis", s.str("hint").ifEmpty { "Entsperren mit deinem Schlüssel" }, enabled = ok) { ask("Hinweis zum Entsperren", s.str("hint")) { s.put("hint", it.trim()); render() } },
        ), 10)
        p.put(section("Unterwegs"), 28)
        p.put(group(
            item("Zuhause", if (t.s("home").isEmpty()) "Nicht festgelegt" else "Festgelegt", t.s("home") != b.s("home"), ok) { setHome() },
            item("Umkreis", "${t.i("radius")} m", t.s("radius") != b.s("radius"), ok) {
                val o = listOf(150, 300, 500, 1000); pick("Umkreis", o.map { "$it m" }, o.indexOf(t.i("radius"))) { edit("radius", "${o[it]}") }
            },
        ), 10)
        p.put(section("Berechtigungen"), 28)
        p.put(group(*Perm.all(this).map { r -> item(r.name, if (r.ok) "Erlaubt" else "Fehlt", !r.ok) { r.open() } }.toTypedArray()), 10)
        p.put(section("Hilfe"), 28)
        p.put(group(
            item("Etwas stimmt nicht") { startActivity(Intent(this, EmergencyActivity::class.java)) },
            item("Systemdienste", s.map("reported").size.let { if (it == 0) "" else "$it gemeldet" }) { startActivity(Intent(this, ServicesActivity::class.java)) },
            item("Neuer Notfallschlüssel", enabled = ok) { AuthActivity.start(this, AuthActivity.SECRET) },
            item("Letzter Ausweg") { startActivity(Intent(this, RemoveActivity::class.java)) },
            item("Dieses Handy als Schlüssel", enabled = ok) { AuthActivity.start(this, AuthActivity.ROLE) },
        ), 10)
        pendingNote(p)
        p.put(txt("Riegel ${packageManager.getPackageInfo(packageName, 0).versionName}", 13f, P.dim), 28)
        return p
    }

    private fun pickNote() {
        val l = Apps.list(this).filter { it.pkg != Web.OTHER }
        pick("«Frage parken» öffnet", listOf("Nichts") + l.map { it.label }, l.indexOfFirst { it.pkg == Engine.target(this).s("note") } + 1) {
            edit("note", if (it == 0) "" else l[it - 1].pkg)
        }
    }

    private fun setHome() {
        if (!Where.allowed(this)) { Perm.askLocation(this); return }
        dialog().setTitle("Bist du gerade zuhause?").setMessage("Riegel merkt sich diesen Ort nur auf diesem Handy.")
            .setPositiveButton("Ja, hier") { _, _ ->
                toast("Standort wird gesucht.")
                Where.fix(this) { l ->
                    if (isDestroyed) return@fix
                    if (l == null || l.accuracy > 200) toast("Der Standort ist zu ungenau. Versuch es am Fenster nochmals.")
                    else edit("home", "%.5f,%.5f".format(java.util.Locale.ROOT, l.latitude, l.longitude))
                }
            }.setNegativeButton("Nein", null).show()
    }

    // --- Dialoge -------------------------------------------------------------------

    private fun pick(title: String, names: List<String>, sel: Int, done: (Int) -> Unit) = TimesForm.pick(this, title, names, sel, done)

    private fun field(hintText: String, v: String) = EditText(this).apply {
        hint = hintText; setText(v); setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setTextColor(P.text); setHintTextColor(P.dim); typeface = font(R.font.plex_regular)
        setSelection(text.length)
    }
    private fun wrap(v: View) = FrameLayout(this).apply { setPadding(dp(24), dp(12), dp(24), 0); addView(v) }

    private fun ask(title: String, v: String, done: (String) -> Unit) {
        val f = field("", v)
        dialog().setTitle(title).setView(wrap(f)).setPositiveButton("Fertig") { _, _ -> done(f.text.toString()) }.setNegativeButton("Abbrechen", null).show()
    }

    companion object {
        val DAYS = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")
        fun mins(m: Int) = if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
    }
}
