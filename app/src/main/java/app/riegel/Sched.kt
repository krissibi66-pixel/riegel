package app.riegel

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.NotificationCompat

/** Weckt Riegel zum nächsten wichtigen Zeitpunkt. */
object Sched {
    fun next(c: Context) {
        val s = Store(c)
        if (!s.ready || s.role != "lock") return
        val st = Engine.state(c)
        val now = Engine.ms()
        val times = ArrayList<Long>()
        times += Engine.epoch(st.start)
        times += Engine.epoch(st.start) - remindMin(s) * 60_000L
        times += Engine.epoch(st.end)
        if (st.hold) times += now + (s.json("hold").optLong("cap") - Mono.now(c)).coerceAtLeast(1000)
        if (st.travel) times += now + 15 * 60_000L
        // Damit ein neuer Wecker am Abend rechtzeitig zählt
        times += now + 3 * 3600_000L
        val at = times.filter { it > now + 500 }.min() - Engine.offsetMs - Mono.wallShift
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(c, 1, Intent(c, TickReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
        timer(c, st, am)
        TimerNote.update(c, st)
    }

    /** Weckruf für laufende Timer, unabhängig von der Uhrzeit. */
    private fun timer(c: Context, st: St, am: AlarmManager) {
        val pi = PendingIntent.getBroadcast(c, 3, Intent(c, TickReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val left = when {
            st.openLeft > 61_000 -> st.openLeft - 60_000
            st.openLeft > 0 -> st.openLeft
            (st.waitLeft ?: 0) > 0 -> st.waitLeft!!
            else -> { am.cancel(pi); return }
        }
        val at = SystemClock.elapsedRealtime() + left + 100
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        }
    }

    fun remindMin(s: Store): Int = s.str("remindMin", "60").toIntOrNull() ?: 60
    fun remindText(s: Store): String = s.str("remindText", "Snack, Zähne, Riegel")

    fun remind(c: Context, st: St) {
        val s = Store(c)
        val min = remindMin(s)
        if (min <= 0 || st.travel || st.auto || st.manual || st.hold) return
        val from = st.start.minusMinutes(min.toLong())
        if (st.now.isBefore(from) || !st.now.isBefore(st.start)) return
        if (s.str("reminded") == st.night.toString()) return
        s.put("reminded", st.night.toString())
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("abend", "Erinnerung am Abend", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, 2, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        try {
            nm.notify(1, NotificationCompat.Builder(c, "abend")
                .setSmallIcon(R.drawable.ic_riegel)
                .setContentTitle(remindText(s))
                .setContentText("Sperrt um ${Rules.hm(Rules.minute(st.start))}.")
                .setContentIntent(open).setAutoCancel(true)
                .setTimeoutAfter(min * 60_000L)
                .build())
        } catch (e: SecurityException) {
        }
    }
}

class TickReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val st = Engine.state(c)
        Sched.remind(c, st)
        if (st.travel) {
            val r = goAsync()
            Where.check(c) {
                if (it != Where.Place.AWAY) Engine.setTravel(c, false) else Engine.changed(c)
                r.finish()
            }
        } else {
            Engine.changed(c)
        }
    }
}

/** Neustart, Update, Zeit- oder Weckeränderung. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Engine.changed(c)
    }
}
