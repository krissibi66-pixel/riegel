package app.riegel

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/** Zuhause oder unterwegs? Im Zweifel immer zuhause. */
object Where {
    enum class Place { HOME, AWAY, UNCLEAR }

    fun allowed(c: Context) =
        c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun allowedAlways(c: Context) = allowed(c) && (Build.VERSION.SDK_INT < 29 ||
        c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED)

    /** Reine Rechnung: Genauigkeit zählt gegen «unterwegs». */
    fun judge(distance: Float, accuracy: Float, radius: Int): Place = when {
        accuracy > 1000f -> if (distance > radius + 2 * accuracy) Place.AWAY else Place.UNCLEAR
        distance - accuracy > radius + 200 -> Place.AWAY
        distance <= radius + accuracy -> Place.HOME
        else -> Place.UNCLEAR
    }

    fun check(c: Context, done: (Place) -> Unit) {
        val home = Engine.active(c).s("home").split(',').mapNotNull { it.toDoubleOrNull() }
        if (home.size != 2) { done(Place.UNCLEAR); return }
        fix(c) { l ->
            if (l == null || isMock(l)) { done(Place.UNCLEAR); return@fix }
            val r = FloatArray(1)
            Location.distanceBetween(l.latitude, l.longitude, home[0], home[1], r)
            done(judge(r[0], if (l.hasAccuracy()) l.accuracy else 5000f, Engine.active(c).i("radius")))
        }
    }

    @Suppress("DEPRECATION")
    private fun isMock(l: Location) = if (Build.VERSION.SDK_INT >= 31) l.isMock else l.isFromMockProvider

    @SuppressLint("MissingPermission")
    fun fix(c: Context, done: (Location?) -> Unit) {
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val on = if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled else lm.getProviders(true).any { it != "passive" }
        if (!allowed(c) || !on) { done(null); return }
        val providers = lm.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
        val h = Handler(Looper.getMainLooper())
        var finished = false
        var best: Location? = null
        val listeners = ArrayList<LocationListener>()
        fun finish() {
            if (finished) return
            finished = true
            h.removeCallbacksAndMessages(null)
            listeners.forEach { try { lm.removeUpdates(it) } catch (e: Exception) { } }
            done(best)
        }
        fun offer(l: Location) {
            val b = best
            if (b == null || l.accuracy < b.accuracy) best = l
            if (l.accuracy <= 60f) finish()
        }
        // Zuletzt bekannter Ort zählt, wenn er höchstens 10 Minuten alt ist
        providers.forEach { p ->
            try {
                lm.getLastKnownLocation(p)?.takeIf { System.currentTimeMillis() - it.time < 10 * 60_000L }?.let { if (!finished) offer(it) }
            } catch (e: Exception) { }
        }
        if (finished) return
        providers.forEach { p ->
            val l = object : LocationListener {
                override fun onLocationChanged(loc: Location) { offer(loc) }
                override fun onProviderDisabled(provider: String) {}
                override fun onProviderEnabled(provider: String) {}
                @Deprecated("alt") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
            }
            listeners += l
            try { lm.requestLocationUpdates(p, 1000L, 0f, l, Looper.getMainLooper()) } catch (e: Exception) { }
        }
        h.postDelayed({ finish() }, 8000)
    }
}
