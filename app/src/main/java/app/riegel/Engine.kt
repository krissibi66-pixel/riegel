package app.riegel

import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

data class St(
    val now: LocalDateTime, val night: LocalDate, val start: LocalDateTime, val end: LocalDateTime,
    val auto: Boolean, val manual: Boolean,
    /** Guthaben: läuft gerade noch so lange (0 = zu) und so viel ist übrig. */
    val openLeft: Long, val left: Long,
    /** Freier Morgen. waitLeft: null = Timer nicht gestartet, 0 = bereit. */
    val hold: Boolean, val waitLeft: Long?, val freeNext: Boolean,
    val joker: Boolean, val travel: Boolean, val emergency: Boolean, val byAlarm: Boolean,
) {
    /** Sind die gesperrten Apps gerade zu? */
    val locked get() = hold || ((auto || manual) && openLeft == 0L)
    /** Dürfen Regeln geändert werden? Auch mit laufendem Guthaben nicht. */
    val editable get() = emergency || !(auto || manual || hold)
}

enum class Tap { LOCKED, UNLOCKED, OPEN, CLOSED, USED, TIMER, EARLY, FREE, UNKNOWN, NOT_READY }

object Engine {
    /** Nur für Tests: verschiebt die Uhr der App. */
    @Volatile var offsetMs = 0L

    fun ms(): Long = Mono.wall()
    fun ldt(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
    fun epoch(t: LocalDateTime): Long = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    fun now(): LocalDateTime = ldt(ms())

    // --- Einstellungen: aktiv, vorgemerkt (ab morgen), Entwurf ---------------

    fun active(c: Context): Cfg = Cfg(Store(c).map("cfg"))
    fun pending(c: Context): Map<String, String> = Store(c).map("pending")
    fun draft(c: Context): Map<String, String> = Store(c).map("draft")
    fun base(c: Context): Cfg = active(c).withAll(pending(c))
    /** Was die Oberfläche beim Bearbeiten zeigt. */
    fun target(c: Context): Cfg = base(c).withAll(draft(c))

    /** Gibt false zurück, wenn gerade nichts geändert werden darf. */
    @Synchronized
    fun edit(c: Context, change: Map<String, String>): Boolean {
        val s = Store(c)
        if (s.ready) {
            val st = state(c)
            if (!st.editable) return false
            if (!st.emergency) {
                if (change.keys.any { it in Rules.TIME_KEYS } && !timesOpen(c)) return false
                val b = base(c)
                val d = draft(c).toMutableMap()
                change.forEach { (k, v) -> if (b.s(k) == v) d.remove(k) else d[k] = v }
                s.put("draft", d)
                return true
            }
        }
        s.put("cfg", active(c).withAll(change).m)
        s.put("pending", pending(c) - change.keys)
        s.put("draft", draft(c) - change.keys)
        Sched.next(c)
        return true
    }

    fun discard(c: Context) = Store(c).put("draft", emptyMap())

    /** Bestätigt alle Entwürfe. Lockerungen gelten erst ab dem nächsten Morgen. */
    @Synchronized
    fun confirm(c: Context): Boolean {
        val s = Store(c)
        if (!state(c).editable) return false
        val a = active(c)
        val now = a.m.toMutableMap()
        val later = pending(c).toMutableMap()
        if (draft(c).keys.any { it in Rules.TIME_KEYS }) s.put("timesAt", 0L)
        draft(c).forEach { (k, v) ->
            later.remove(k)
            if (Rules.loosens(a, k, v) { Apps.autoCat(c, it) }) later[k] = v else now[k] = v
        }
        if (later.isNotEmpty()) s.put("pendingAt", epoch(Rules.nextMorning(now(), a)))
        s.put("cfg", now)
        s.put("pending", later)
        s.put("draft", emptyMap())
        state(c)
        Sched.next(c)
        return true
    }

    // --- Hürde für die Zeiten: anfragen, 24 Stunden warten, 24 Stunden offen -----

    private const val DAY = 24 * 3600_000L

    private fun boot(c: Context) = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0).toLong()
    private fun elapsed() = android.os.SystemClock.elapsedRealtime() + offsetMs

    fun requestTimes(c: Context) {
        val s = Store(c)
        s.put("timesAt", ms() + DAY)
        s.put("timesElapsed", elapsed() + DAY)
        s.put("timesBoot", boot(c))
    }

    fun cancelTimes(c: Context) = Store(c).put("timesAt", 0L)

    /** Ab wann die Zeiten änderbar sind. null = keine Anfrage. */
    fun timesAt(c: Context): Long? {
        val s = Store(c)
        val at = s.long("timesAt")
        if (at == 0L) return null
        if (ms() >= at + DAY) { s.put("timesAt", 0L); return null }
        return at
    }

    fun timesOpen(c: Context): Boolean {
        val at = timesAt(c) ?: return false
        val s = Store(c)
        // Die Uhr vorstellen verkürzt die Wartezeit nicht
        if (s.long("timesBoot") == boot(c) && elapsed() < s.long("timesElapsed")) return false
        return ms() >= at
    }

    // --- Zustand -------------------------------------------------------------

    private fun alarm(c: Context, night: LocalDate, cfg: Cfg): LocalDateTime? {
        val s = Store(c)
        val next = (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).nextAlarmClock?.let { ldt(it.triggerTime) }
        noteEarly(s, next, cfg)
        if (Rules.alarmCounts(night, next, cfg)) {
            s.put("alarm", next.toString())
            return next
        }
        // Ein früherer Wecker (z. B. ein Timer am Abend) verdeckt den vom Morgen: letzten Stand behalten
        val morning = night.plusDays(1).atStartOfDay().plusMinutes(cfg.i("alarmFrom").toLong())
        val kept = try { LocalDateTime.parse(s.str("alarm")) } catch (e: Exception) { null }
        if (next != null && next.isBefore(morning) && Rules.alarmCounts(night, kept, cfg)) return kept
        s.put("alarm", "")
        return null
    }

    private fun date(x: String): LocalDateTime? = try { LocalDateTime.parse(x) } catch (e: Exception) { null }

    /** Merkt sich frühe Wecker, denn nach dem Klingeln zeigt Android nur noch den nächsten. */
    private fun noteEarly(s: Store, next: LocalDateTime?, cfg: Cfg) {
        val kept = date(s.str("early"))
        val r = Rules.seen(kept, next, now(), cfg)
        r.rang?.let { d -> s.night(d.minusDays(1).toString()) { put("rang", true) } }
        if (r.keep != kept) s.put("early", r.keep?.toString() ?: "")
    }

    private fun hasEarly(s: Store, night: LocalDate) =
        s.night(night.toString()).optBoolean("rang") || date(s.str("early"))?.toLocalDate() == night.plusDays(1)

    /** Entscheidet am Morgen genau einmal, ob der Tag frei ist. */
    private fun morning(c: Context, s: Store, cfg: Cfg, now: LocalDateTime, t: Long) {
        val night = Rules.nightOf(now, cfg).minusDays(1)
        val rec = s.night(night.toString())
        if (rec.has("free")) return
        val end = Rules.endOf(night, cfg)
        if (s.long("since") == 0L) s.put("since", ms())
        val cap = night.plusDays(1).atStartOfDay().plusMinutes(cfg.i("cap").toLong())
        val free = s.long("since") < epoch(end) && !s.bool("travel") && !hasEarly(s, night)
        s.night(night.toString()) { put("free", free) }
        if (free && now.isBefore(cap)) s.put("hold", JSONObject()
            .put("cap", t + epoch(cap) - epoch(now)).put("len", cfg.i("wait") * 60_000L).put("wait", 0L).toString())
    }

    fun serviceOn(c: Context): Boolean {
        val e = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(c, BlockerService::class.java)
        return e.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    @Synchronized
    fun state(c: Context): St {
        val s = Store(c)
        val t = ms()
        val now = ldt(t)
        val active = s.ready && s.role == "lock"

        if (pending(c).isNotEmpty() && t >= s.long("pendingAt")) {
            s.put("cfg", base(c).m)
            s.put("pending", emptyMap())
        }
        val cfg = active(c)
        val night = Rules.nightOf(now, cfg)
        val key = night.toString()
        if (active) finishNights(c, s, night)

        val mono = Mono.now(c)
        val al = alarm(c, night, cfg)
        if (active) morning(c, s, cfg, now, mono)
        if (s.str("hold").isNotEmpty() && (!active || s.bool("travel") || mono >= s.json("hold").optLong("cap"))) s.put("hold", "")
        val hj = s.json("hold")
        val hold = active && hj.has("cap")
        val waitEnd = hj.optLong("wait", 0L)

        val rec = s.night(key)
        val joker = rec.has("joker")
        var start = Rules.startOf(night, al, joker, cfg)
        val grace = s.long("grace")
        if (grace > 0 && Rules.nightOf(ldt(grace), cfg) == night) {
            start = Rules.firstNight(start, ldt(grace), night.plusDays(1).atStartOfDay().plusMinutes(cfg.i("latest").toLong()))
        }
        val end = Rules.endOf(night, cfg)
        val travel = s.bool("travel")

        // Einmal zu heisst zu bis zum Morgen, auch wenn der Wecker gelöscht wird
        val auto = active && !travel && (rec.optBoolean("started") || !now.isBefore(start)) && now.isBefore(end)
        val manualAt = s.long("manualAt")
        var manual = active && manualAt > 0
        if (manual && !now.isBefore(Rules.nextMorning(ldt(manualAt), cfg))) {
            s.put("manualAt", 0L)
            manual = false
        }
        val emergency = active && t < s.long("emergencyUntil")

        if (auto && !rec.optBoolean("started")) {
            s.night(key) { put("started", true); put("start", start.toString()) }
            if (t - epoch(start) < 120_000) buzz(c)
        }
        if ((auto || manual || hold) && !emergency && draft(c).isNotEmpty()) s.put("draft", emptyMap())
        if (auto && !serviceOn(c) && !rec.optBoolean("breach") && !emergency) s.night(key) { put("breach", true) }
        if (active && travel && !now.isBefore(start) && !rec.optBoolean("travel")) s.night(key) { put("travel", true) }

        // Gespeichert ist der Zeitpunkt, an dem das Guthaben leer ist. Die Restzeit folgt daraus.
        val openEnd = rec.optLong("openEnd", 0L)
        val openLeft = if (auto && openEnd > 0) (openEnd - mono).coerceAtLeast(0) else 0L
        val left = if (openEnd > 0) openLeft else rec.optLong("left", cfg.i("unlock") * 60_000L)
        val waitLeft = if (hold && waitEnd > 0) (waitEnd - mono).coerceAtLeast(0) else null
        return St(now, night, start, end, auto, manual, openLeft, left, hold, waitLeft,
            !hasEarly(s, night) && !travel, joker, travel, emergency,
            !joker && Rules.alarmCounts(night, al, cfg))
    }

    private fun finishNights(c: Context, s: Store, current: LocalDate) {
        val last = try { LocalDate.parse(s.str("lastNight")) } catch (e: Exception) { null }
        if (last == null) { s.put("lastNight", current.minusDays(1).toString()); return }
        var d = last.plusDays(1)
        if (!d.isBefore(current)) return
        if (d.isBefore(current.minusDays(30))) d = current.minusDays(30)
        while (d.isBefore(current)) {
            val r = s.night(d.toString())
            when {
                r.optBoolean("travel") -> {}
                r.optBoolean("breach") -> s.put("streak", 0L)
                else -> {
                    s.put("streak", s.long("streak") + 1)
                    if (s.long("streak") > s.long("best")) s.put("best", s.long("streak"))
                }
            }
            Usage.save(c, d)
            d = d.plusDays(1)
        }
        s.put("lastNight", current.minusDays(1).toString())
    }

    /** Jede Bedeutung fühlt sich anders an. */
    fun buzz(c: Context, r: Tap = Tap.LOCKED) {
        val p = when (r) {
            Tap.OPEN, Tap.UNLOCKED, Tap.FREE -> longArrayOf(0, 45, 90, 45)
            Tap.LOCKED, Tap.CLOSED -> longArrayOf(0, 260)
            Tap.TIMER -> longArrayOf(0, 40, 100, 40, 100, 40, 100, 160)
            Tap.EARLY, Tap.USED -> longArrayOf(0, 25)
            else -> return
        }
        try {
            @Suppress("DEPRECATION")
            (c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).vibrate(VibrationEffect.createWaveform(p, -1))
        } catch (e: Exception) {
        }
    }

    // --- Aktionen ------------------------------------------------------------

    fun hint(c: Context): String = Store(c).str("hint").ifEmpty { "Entsperren mit deinem Schlüssel" }

    /** Kurze Rückmeldung nach einem Tipp. */
    fun say(c: Context, r: Tap): String {
        val st = state(c)
        return when (r) {
            Tap.OPEN -> "Offen, noch ${Rules.minutes(st.openLeft)}"
            Tap.CLOSED -> "Zu, ${Rules.minutes(st.left)} übrig"
            Tap.USED -> "Guthaben leer. Zu bis ${Rules.hm(Rules.minute(st.end))}"
            Tap.TIMER -> "Timer läuft, ${Rules.minutes(st.waitLeft ?: 0)}"
            Tap.EARLY -> "Noch ${Rules.minutes(st.waitLeft ?: 0)}"
            Tap.FREE, Tap.UNLOCKED -> "Offen bis heute Abend"
            Tap.LOCKED -> "Zu"
            Tap.UNKNOWN -> "Dieser Schlüssel ist nicht gekoppelt"
            Tap.NOT_READY -> lockProblem(c) ?: "Riegel ist noch nicht bereit"
        }
    }

    fun lockProblem(c: Context): String? = when {
        !serviceOn(c) -> "Der Sperrdienst ist aus."
        Store(c).keys().isEmpty() -> "Es ist noch kein Schlüssel gekoppelt."
        else -> null
    }

    fun lockNow(c: Context, feel: Boolean = true): Boolean {
        if (lockProblem(c) != null) return false
        Store(c).put("manualAt", ms())
        state(c)
        if (feel) buzz(c)
        changed(c)
        return true
    }

    @Synchronized
    fun tap(c: Context, k: Key): Tap {
        val s = Store(c)
        if (!s.ready || s.role != "lock") return Tap.NOT_READY
        if (!s.knows(k)) return Tap.UNKNOWN
        val st = state(c)
        val t = Mono.now(c)
        val key = st.night.toString()
        val r = when {
            st.hold -> when (st.waitLeft) {
                null -> {
                    val h = s.json("hold")
                    s.put("hold", h.put("wait", t + h.getLong("len")).toString())
                    Tap.TIMER
                }
                0L -> { s.put("hold", ""); s.put("manualAt", 0L); Tap.FREE }
                else -> Tap.EARLY
            }
            st.openLeft > 0 -> { s.night(key) { put("left", st.openLeft); put("openEnd", 0L) }; Tap.CLOSED }
            st.auto && st.left > 0 -> {
                s.night(key) { put("openEnd", t + st.left) }
                s.put("manualAt", 0L)
                Tap.OPEN
            }
            st.auto -> Tap.USED
            st.manual -> { s.put("manualAt", 0L); Tap.UNLOCKED }
            else -> if (lockNow(c, false)) Tap.LOCKED else Tap.NOT_READY
        }
        buzz(c, r)
        changed(c)
        return r
    }

    fun jokersUsed(c: Context, week: LocalDate): Int {
        val s = Store(c)
        val from = Rules.weekStart(week)
        return (0L..6L).count { s.night(from.plusDays(it).toString()).has("joker") }
    }

    fun jokerProblem(c: Context): String? {
        val st = state(c)
        return Rules.jokerProblem(st.now, active(c), jokersUsed(c, st.night), st.joker, st.auto || st.manual || st.hold)
    }

    @Synchronized
    fun useJoker(c: Context, why: String): Boolean {
        if (why.isBlank() || jokerProblem(c) != null) return false
        val st = state(c)
        Store(c).night(st.night.toString()) { put("joker", why.trim()) }
        changed(c)
        return true
    }

    fun setTravel(c: Context, on: Boolean) {
        Store(c).put("travel", on)
        changed(c)
    }

    // --- Notfall ---------------------------------------------------------------

    fun request(c: Context): String {
        val s = Store(c)
        if (s.str("req").isEmpty() || ms() - s.long("reqAt") >= 30 * 60_000L || ms() < s.long("reqAt")) newRequest(c)
        return s.str("req")
    }

    private fun newRequest(c: Context) {
        val s = Store(c)
        s.put("req", EmergencyCode.newRequest())
        s.put("reqAt", ms())
        s.put("reqTries", 0L)
    }

    /** null = Code stimmt, sonst die Meldung. */
    @Synchronized
    fun tryCode(c: Context, req: String, input: String): String? {
        val s = Store(c)
        if (s.str("secret").isEmpty()) return "Es ist kein Notfallschlüssel eingerichtet."
        if (req != s.str("req") || ms() - s.long("reqAt") >= 30 * 60_000L || ms() < s.long("reqAt")) {
            newRequest(c)
            return "Die Nummer ist abgelaufen. Hier ist eine neue."
        }
        if (!EmergencyCode.matches(s.str("secret"), req, input)) {
            s.put("reqTries", s.long("reqTries") + 1)
            if (s.long("reqTries") >= 5) {
                newRequest(c)
                return "Zu viele falsche Codes. Hier ist eine neue Nummer."
            }
            return "Der Code stimmt nicht."
        }
        s.put("req", "")
        s.put("emergencyUntil", ms() + 15 * 60_000L)
        changed(c)
        return null
    }

    fun changed(c: Context) {
        TapActivity.enable(c)
        Sched.next(c)
        BlockerService.poke()
    }
}
