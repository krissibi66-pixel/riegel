package app.riegel

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/**
 * Eine eigene Uhr für die Timer. Sie läuft weiter bei ausgeschaltetem Bildschirm,
 * beendeter App und nach einem Neustart, und kümmert sich nicht um eine verstellte Uhrzeit.
 *
 * Solange das Handy läuft, zählt die Laufzeit seit dem Einschalten. Nach einem Neustart
 * hilft die Uhrzeit, korrigiert um den Betrag, um den sie verstellt wurde.
 */
object Mono {
    /** Nur für Tests: verstellt nur die Uhrzeit, nicht die Laufzeit. */
    @Volatile var wallShift = 0L
    /** Nur für Tests: tut so, als wäre neu gestartet worden. */
    @Volatile var bootShift = 0L

    fun wall() = System.currentTimeMillis() + Engine.offsetMs + wallShift
    private fun up() = SystemClock.elapsedRealtime() + Engine.offsetMs - bootShift * 1000
    private fun boot(c: Context) = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0) + bootShift

    /**
     * Nach einem Neustart: Stimmt die Uhr noch wie zuletzt verstellt, oder wurde sie
     * inzwischen richtiggestellt? Es gilt der frühere Zeitpunkt, der nicht in der Vergangenheit liegt.
     */
    fun resolve(last: Long, wall: Long, skews: List<Long>): Long =
        skews.map { wall - it }.filter { it >= last }.minOrNull() ?: last

    @Synchronized
    fun now(c: Context): Long {
        val s = Store(c)
        val w = wall()
        val b = boot(c)
        if (s.long("monoBoot") != b + 1) {
            val t = if (!s.bool("monoInit")) w else resolve(s.long("monoLast"), w, listOf(s.long("monoSkew"), s.long("monoRef")))
            s.put("monoBase", t - up())
            s.put("monoBoot", b + 1)
            if (!s.bool("monoInit")) { s.put("monoInit", true); s.put("monoRef", 0L) }
            s.put("monoSkew", w - t)
            s.put("monoLast", t)
            return t
        }
        val t = up() + s.long("monoBase")
        if (kotlin.math.abs(w - t - s.long("monoSkew")) > 1500) { s.put("monoSkew", w - t); s.put("monoLast", t) }
        if (t - s.long("monoLast") > 30_000) s.put("monoLast", t)
        return t
    }
}

/** Nach jedem angenommenen Tipp 3 Sekunden Pause. Dauerkontakt zählt nicht als neuer Tipp. */
class Gate {
    private var accepted = -10_000L
    private var seen = -10_000L

    @Synchronized
    fun pass(t: Long): Boolean {
        val ok = t - accepted >= 3000 && t - seen >= 1000
        seen = t
        if (ok) accepted = t
        return ok
    }
}
