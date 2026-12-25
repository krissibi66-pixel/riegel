package app.riegel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/** Restzeit als stille Benachrichtigung. Android zählt sie selbst herunter, auch ohne Riegel. */
object TimerNote {
    private const val RUN = 2
    private const val DONE = 3

    fun update(c: Context, st: St) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("timer", "Restzeit", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel("fertig", "Timer fertig", NotificationManager.IMPORTANCE_HIGH))
        val s = Store(c)
        val wait = st.waitLeft ?: 0L
        when {
            st.openLeft > 0 -> run(c, nm, "Offen, Guthaben läuft", "Nochmals antippen sperrt. Der Rest bleibt.", st.openLeft)
            wait > 0 -> run(c, nm, "Timer läuft", "Danach mit dem Schlüssel entsperren.", wait)
            else -> nm.cancel(RUN)
        }
        // Eine Minute vor Schluss, einmal pro Öffnen
        val openEnd = s.night(st.night.toString()).optLong("openEnd", 0L)
        if (st.openLeft in 1..60_500 && s.long("warned") != openEnd) {
            s.put("warned", openEnd)
            done(c, nm, "Noch 1 Minute", "Danach geht Riegel zu.", st.openLeft)
        }
        if (st.hold && st.waitLeft == 0L) {
            val w = s.json("hold").optLong("wait")
            if (s.long("readyFor") != w) {
                s.put("readyFor", w)
                done(c, nm, "Bereit", Engine.hint(c), 0)
            }
        } else if (st.openLeft == 0L) nm.cancel(DONE)
    }

    private fun base(c: Context, ch: String, title: String, text: String) = NotificationCompat.Builder(c, ch)
        .setSmallIcon(R.drawable.ic_riegel).setContentTitle(title).setContentText(text)
        .setContentIntent(PendingIntent.getActivity(c, 2, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

    private fun run(c: Context, nm: NotificationManager, title: String, text: String, left: Long) = post(nm, RUN,
        base(c, "timer", title, text).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setWhen(System.currentTimeMillis() + left).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            .setTimeoutAfter(left).build())

    private fun done(c: Context, nm: NotificationManager, title: String, text: String, life: Long) = post(nm, DONE,
        base(c, "fertig", title, text).setAutoCancel(true).apply { if (life > 0) setTimeoutAfter(life) }.build())

    private fun post(nm: NotificationManager, id: Int, n: Notification) {
        try { nm.notify(id, n) } catch (e: SecurityException) { }
    }
}
