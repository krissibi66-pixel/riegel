package app.riegel

import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

data class St(
    val now: LocalDateTime, val night: LocalDate, val start: LocalDateTime, val end: LocalDateTime,
    val auto: Boolean, val manual: Boolean, val temp: LocalDateTime?, val tempUsed: Boolean,
    val joker: Boolean, val travel: Boolean, val emergency: Boolean, val byAlarm: Boolean,
) {
    /** Sind die gesperrten Apps gerade zu? */
    val locked get() = (auto || manual) && temp == null
    /** Dürfen Regeln geändert werden? Während der 20 Minuten nicht. */
    val editable get() = emergency || !(auto || manual)
}

enum class Tap { LOCKED, UNLOCKED, TEMP, USED, OPEN_ALREADY, UNKNOWN, NOT_READY }

object Engine {
    /** Nur für Tests: verschiebt die Uhr der App. */
    @Volatile var offsetMs = 0L

    fun ms(): Long = System.currentTimeMillis() + offsetMs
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

        val rec = s.night(key)
        val joker = rec.has("joker")
        val al = alarm(c, night, cfg)
        var start = Rules.startOf(night, al, joker, cfg)
        val grace = s.long("grace")
        if (grace > 0 && Rules.nightOf(ldt(grace), cfg) == night) start = Rules.firstNight(start, ldt(grace))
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
        if ((auto || manual) && !emergency && draft(c).isNotEmpty()) s.put("draft", emptyMap())
        if (auto && !serviceOn(c) && !rec.optBoolean("breach") && !emergency) s.night(key) { put("breach", true) }
        if (active && travel && !now.isBefore(start) && !rec.optBoolean("travel")) s.night(key) { put("travel", true) }

        val tempMs = rec.optLong("temp", 0L)
        val temp = if (t < tempMs) ldt(tempMs) else null
        return St(now, night, start, end, auto, manual, temp, tempMs > 0, joker, travel, emergency,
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

    fun buzz(c: Context) {
        try {
            @Suppress("DEPRECATION")
            (c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
                .vibrate(VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) {
        }
    }

    // --- Aktionen ------------------------------------------------------------

    fun lockProblem(c: Context): String? = when {
        !serviceOn(c) -> "Der Sperrdienst ist aus."
        Store(c).keys().isEmpty() -> "Es ist noch kein Schlüssel gekoppelt."
        else -> null
    }

    fun lockNow(c: Context): Boolean {
        if (lockProblem(c) != null) return false
        Store(c).put("manualAt", ms())
        state(c)
        buzz(c)
        changed(c)
        return true
    }

    fun tap(c: Context, k: Key): Tap {
        val s = Store(c)
        if (!s.ready || s.role != "lock") return Tap.NOT_READY
        if (!s.knows(k)) return Tap.UNKNOWN
        val st = state(c)
        val r = when {
            st.auto && st.temp != null -> Tap.OPEN_ALREADY
            st.auto && st.tempUsed -> Tap.USED
            st.auto -> {
                val until = minOf(ms() + active(c).i("unlock") * 60_000L, epoch(st.end))
                s.night(st.night.toString()) { put("temp", until) }
                s.put("manualAt", 0L)
                Tap.TEMP
            }
            st.manual -> { s.put("manualAt", 0L); Tap.UNLOCKED }
            else -> if (lockNow(c)) Tap.LOCKED else Tap.NOT_READY
        }
        buzz(c)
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
        return Rules.jokerProblem(st.now, active(c), jokersUsed(c, st.night), st.joker, st.auto || st.manual)
    }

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
        Sched.next(c)
        BlockerService.poke()
    }
}
