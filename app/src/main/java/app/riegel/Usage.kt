package app.riegel

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import org.json.JSONObject
import java.time.LocalDate

/** Handyzeit ab 22:00 bis zum Morgen, aus den Nutzungsdaten von Android. */
object Usage {
    fun allowed(c: Context): Boolean {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
    }

    /** Minuten pro App in Millisekunden. null, wenn die Berechtigung fehlt. */
    fun night(c: Context, d: LocalDate): Map<String, Long>? {
        if (!allowed(c)) return null
        val from = Engine.epoch(d.atTime(22, 0))
        val to = minOf(Engine.epoch(Rules.endOf(d, Engine.active(c))), System.currentTimeMillis())
        if (to <= from) return emptyMap()
        val um = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        // Etwas früher beginnen, damit eine App zählt, die um 22:00 schon offen war
        val ev = um.queryEvents(from - 3 * 3600_000L, to) ?: return emptyMap()
        val sum = HashMap<String, Long>()
        var cur: String? = null
        var since = 0L
        fun close(at: Long) {
            val p = cur ?: return
            val len = minOf(at, to) - maxOf(since, from)
            if (len > 0) sum[p] = (sum[p] ?: 0L) + len
            cur = null
        }
        val e = UsageEvents.Event()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> { if (cur != e.packageName) { close(e.timeStamp); cur = e.packageName; since = e.timeStamp } }
                UsageEvents.Event.ACTIVITY_PAUSED -> if (cur == e.packageName) close(e.timeStamp)
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> close(e.timeStamp)
            }
        }
        close(to)
        return sum.filterKeys { it != c.packageName && c.packageManager.getLaunchIntentForPackage(it) != null && !isHome(c, it) }
    }

    /** Zuletzt geöffnete Web-App-Hülle. null, wenn danach der Startbildschirm oder die App-Übersicht kam. */
    fun web(c: Context): String? = try {
        if (!allowed(c)) null else {
            val t = System.currentTimeMillis()
            val ev = (c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager).queryEvents(t - 12 * 3600_000L, t + 1000L)
            val home = Apps.homePkg(c)
            val e = UsageEvents.Event()
            var last: String? = null
            while (ev != null && ev.hasNextEvent()) {
                ev.getNextEvent(e)
                if (e.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
                if (Web.isShell(e.packageName)) last = e.packageName else if (e.packageName == home) last = null
            }
            last
        }
    } catch (e: Exception) { null }

    /** Welche fremde App war zuletzt wirklich vorne? null, wenn unbekannt. */
    fun front(c: Context): String? = frontWindow(c)?.first

    /** Dasselbe mit dem Namen des Bildschirms. */
    fun frontWindow(c: Context): Pair<String, String>? = try {
        if (!allowed(c)) null else {
            val t = System.currentTimeMillis()
            val ev = (c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager).queryEvents(t - 60_000L, t + 1000L)
            val e = UsageEvents.Event()
            var last: Pair<String, String>? = null
            while (ev != null && ev.hasNextEvent()) {
                ev.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED && e.packageName != c.packageName) last = e.packageName to (e.className ?: "")
            }
            last
        }
    } catch (e: Exception) { null }

    /** Wird diese App gerade verlassen? Dann öffnet sich eben etwas anderes, vielleicht das Telefon. */
    fun leaving(c: Context, pkg: String): Boolean = try {
        if (!allowed(c)) false else {
            val t = System.currentTimeMillis()
            val ev = (c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager).queryEvents(t - 60_000L, t + 1000L)
            val e = UsageEvents.Event()
            var last = 0
            while (ev != null && ev.hasNextEvent()) {
                ev.getNextEvent(e)
                if (e.packageName == pkg && (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED || e.eventType == UsageEvents.Event.ACTIVITY_PAUSED)) last = e.eventType
            }
            last == UsageEvents.Event.ACTIVITY_PAUSED
        }
    } catch (e: Exception) { false }

    fun phoneInFront(c: Context): Boolean = front(c)?.let { Apps.isPhone(c, it) } == true

    private fun isHome(c: Context, p: String) = c.packageManager.resolveActivity(
        android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0,
    )?.activityInfo?.packageName == p

    /** Android löscht alte Daten nach einigen Tagen, darum am Morgen festhalten. */
    fun save(c: Context, d: LocalDate) {
        val u = try { night(c, d) } catch (e: Exception) { null } ?: return
        Store(c).night(d.toString()) { put("use", JSONObject(u)) }
    }

    fun get(c: Context, d: LocalDate): Map<String, Long>? {
        val o = Store(c).night(d.toString()).optJSONObject("use")
        if (o != null) return o.keys().asSequence().associateWith { o.getLong(it) }
        return try { night(c, d) } catch (e: Exception) { null }
    }
}
