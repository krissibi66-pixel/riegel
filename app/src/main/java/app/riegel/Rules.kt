package app.riegel

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek

/** Reine Regeln ohne Android, damit sie sich testen lassen. */
enum class Cat(val label: String) {
    SOCIAL("Social"), VIDEO("Videos"), NEWS("News"), SHOP("Shopping"),
    GAME("Spiele"), BROWSER("Browser"), OTHER("Sonstiges");

    companion object {
        fun of(s: String): Cat? = entries.firstOrNull { it.name == s }
    }
}

/**
 * Einstellungen als flache Schlüssel-Wert-Liste. So lässt sich jede Änderung
 * einzeln vergleichen, bestätigen und verschieben.
 * Uhrzeiten sind Minuten seit Mitternacht. «latest» darf negativ sein (vor Mitternacht).
 */
class Cfg(val m: Map<String, String> = emptyMap()) {
    fun s(k: String): String = m[k] ?: DEF[k] ?: if (k.startsWith("cat.")) "1" else ""
    fun i(k: String): Int = s(k).toIntOrNull() ?: DEF.getValue(k).toInt()
    fun with(k: String, v: String) = Cfg(m + (k to v))
    fun withAll(o: Map<String, String>) = Cfg(m + o)

    companion object {
        val DEF = mapOf(
            "latest" to "0", "sleep" to "510", "alarmFrom" to "240", "alarmTo" to "780",
            "end" to "420", "unlock" to "20", "jokers" to "2", "jokerUntil" to "1320",
            "jokerLock" to "90", "free" to "480", "wait" to "20", "cap" to "780", "strict" to "1", "home" to "", "radius" to "300", "note" to "", "assist" to "1",
        )
    }
}

object Rules {
    /** Diese Werte sind nach dem Einrichten fest und brauchen eine Anfrage mit Wartezeit. */
    val TIME_KEYS = setOf("latest", "sleep", "end", "alarmFrom", "alarmTo", "jokers", "jokerUntil", "jokerLock")

    /**
     * Schonfrist am ersten Abend: nur wenn die Sperrzeit beim Einrichten schon vorbei war.
     * Wer um 23:25 einrichtet, wird trotzdem um 00:00 gesperrt, auch wenn der Wecker früher sperren würde.
     */
    fun firstNight(start: LocalDateTime, grace: LocalDateTime?, latest: LocalDateTime): LocalDateTime {
        if (grace == null) return start
        val setup = grace.minusHours(1)
        if (!start.isBefore(setup)) return start
        return if (latest.isAfter(setup) && latest.isBefore(grace)) latest else grace
    }

    /** Früher Wecker: an diesem Morgen ist kein freier Tag. */
    fun early(alarm: LocalDateTime?, c: Cfg): Boolean =
        alarm != null && minute(alarm) >= c.i("alarmFrom") && minute(alarm) <= c.i("free")

    /** Was mit dem gemerkten frühen Wecker passiert, wenn Android den nächsten meldet. */
    data class Seen(val keep: LocalDateTime?, val rang: LocalDate?)

    fun seen(kept: LocalDateTime?, next: LocalDateTime?, now: LocalDateTime, c: Cfg): Seen {
        // Ab 04:00 am selben Morgen gilt ein verschwundener Wecker als geklingelt (auch vorzeitig ausgeschaltet)
        val counted = kept != null && !now.isBefore(kept.toLocalDate().atStartOfDay().plusMinutes(c.i("alarmFrom").toLong()))
        if (early(next, c)) return Seen(next, if (kept != null && kept.toLocalDate() != next!!.toLocalDate() && counted) kept.toLocalDate() else null)
        if (kept == null) return Seen(null, null)
        if (!now.isBefore(kept)) return Seen(null, kept.toLocalDate())
        if (next != null && next.isBefore(kept)) return Seen(kept, null)
        return Seen(null, if (counted) kept.toLocalDate() else null)
    }

    /** Gerundete Minuten, aber nie «0 Minuten», solange noch etwas übrig ist. */
    fun mins(ms: Long): Int = if (ms <= 0) 0 else ((ms + 30_000) / 60_000).toInt().coerceAtLeast(1)
    fun minutes(ms: Long): String = mins(ms).let { if (it == 1) "1 Minute" else "$it Minuten" }

    /** Zu welcher Nacht gehört dieser Moment? Vor dem Morgen zählt der Vortag. */
    fun nightOf(now: LocalDateTime, c: Cfg): LocalDate =
        if (minute(now) < c.i("end")) now.toLocalDate().minusDays(1) else now.toLocalDate()

    fun minute(t: LocalDateTime) = t.hour * 60 + t.minute

    fun endOf(night: LocalDate, c: Cfg): LocalDateTime =
        night.plusDays(1).atStartOfDay().plusMinutes(c.i("end").toLong())

    fun alarmCounts(night: LocalDate, alarm: LocalDateTime?, c: Cfg): Boolean =
        alarm != null && alarm.toLocalDate() == night.plusDays(1) &&
            minute(alarm) >= c.i("alarmFrom") && minute(alarm) <= c.i("alarmTo")

    fun startOf(night: LocalDate, alarm: LocalDateTime?, joker: Boolean, c: Cfg): LocalDateTime {
        val midnight = night.plusDays(1).atStartOfDay()
        if (joker) return midnight.plusMinutes(c.i("jokerLock").toLong())
        val latest = midnight.plusMinutes(c.i("latest").toLong())
        if (!alarmCounts(night, alarm, c)) return latest
        val byAlarm = alarm!!.minusMinutes(c.i("sleep").toLong())
        return if (byAlarm.isBefore(latest)) byAlarm else latest
    }

    /** Nächster Zeitpunkt, an dem die Sperre endet (Standard 07:00). */
    fun nextMorning(now: LocalDateTime, c: Cfg): LocalDateTime {
        val t = now.toLocalDate().atStartOfDay().plusMinutes(c.i("end").toLong())
        return if (t.isAfter(now)) t else t.plusDays(1)
    }

    fun weekStart(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** null = einlösbar, sonst der Grund. */
    fun jokerProblem(now: LocalDateTime, c: Cfg, usedThisWeek: Int, usedTonight: Boolean, locked: Boolean): String? = when {
        locked -> "Die Sperre läuft schon."
        usedTonight -> "Heute Nacht ist schon frei."
        usedThisWeek >= c.i("jokers") -> "Diese Woche ist kein Joker mehr übrig."
        minute(now) < c.i("end") || minute(now) >= c.i("jokerUntil") ->
            "Einlösen geht nur bis ${hm(c.i("jokerUntil"))}."
        else -> null
    }

    fun isBlocked(c: Cfg, pkg: String, auto: Cat): Boolean {
        if (pkg == c.s("note")) return false
        when (c.s("app.$pkg")) {
            "open" -> return false
            "block" -> return true
        }
        return c.s("cat." + catOf(c, pkg, auto).name) == "1"
    }

    fun catOf(c: Cfg, pkg: String, auto: Cat): Cat = Cat.of(c.s("appcat.$pkg")) ?: auto

    /** Lockert diese eine Änderung etwas? Dann gilt sie erst ab dem nächsten Morgen. */
    fun loosens(base: Cfg, key: String, value: String, auto: (String) -> Cat): Boolean {
        val old = base.s(key)
        if (old == value) return false
        fun n(x: String) = x.toIntOrNull() ?: 0
        return when {
            key.startsWith("cat.") -> old == "1"
            key.startsWith("app.") || key.startsWith("appcat.") || key == "note" -> {
                val pkg = if (key == "note") value else key.substringAfter('.')
                pkg.isNotEmpty() && isBlocked(base, pkg, auto(pkg)) && !isBlocked(base.with(key, value), pkg, auto(pkg))
            }
            key in setOf("latest", "free", "unlock", "jokers", "jokerUntil", "jokerLock", "alarmFrom") -> n(value) > n(old)
            key in setOf("sleep", "wait", "cap", "end", "alarmTo", "radius") -> n(value) < n(old)
            key == "strict" -> value == "0"
            key == "assist" -> value == "1"
            key == "home" -> old.isNotEmpty()
            else -> true
        }
    }

    fun diff(a: Cfg, b: Cfg): Map<String, String> =
        (a.m.keys + b.m.keys).filter { a.s(it) != b.s(it) }.associateWith { b.s(it) }

    /** Nur der Rechnername aus einer Adresse, ohne «www.». */
    fun host(url: String): String? = url.trim().lowercase().substringAfter("://").substringBefore('/').substringBefore('?')
        .removePrefix("www.").takeIf { it.isNotEmpty() && ' ' !in it }

    fun hm(min: Int): String {
        val m = Math.floorMod(min, 1440)
        return "%02d:%02d".format(m / 60, m % 60)
    }

    fun hours(min: Int): String =
        if (min % 60 == 0) "${min / 60} h" else if (min % 60 == 30) "${min / 60},5 h" else "${min / 60} h ${min % 60} min"

    /** Wie weit ist der Riegel zu? Ab 3 Stunden vorher langsam, erst beim Sperren ganz. */
    fun boltProgress(now: LocalDateTime, start: LocalDateTime, locked: Boolean): Float {
        if (locked) return 1f
        val left = java.time.Duration.between(now, start).seconds
        if (left >= 3 * 3600) return 0.06f
        return (0.06f + (1f - left.coerceAtLeast(0) / 10800f) * 0.84f)
    }
}
