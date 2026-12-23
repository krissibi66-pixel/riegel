package app.riegel

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/** Berechtigungen an einem Ort. */
object Perm {
    class R(val name: String, val ok: Boolean, val open: () -> Unit)

    fun all(a: Activity): List<R> = listOf(
        R("Sperrdienst", Engine.serviceOn(a)) { openAccessibility(a) },
        R("Nutzungsdaten", Usage.allowed(a)) { openUsage(a) },
        R("Benachrichtigungen", notify(a)) { askNotify(a) },
        R("Standort immer", Where.allowedAlways(a)) { askLocation(a) },
        R("Akku ohne Einschränkung", battery(a)) { askBattery(a) },
    )

    fun openAccessibility(a: Activity) = go(a, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    fun openUsage(a: Activity) = go(a, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    fun openApp(a: Activity) = go(a, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.packageName}")))

    fun notify(a: Activity) = Build.VERSION.SDK_INT < 33 ||
        a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    fun askNotify(a: Activity) = request(a, if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null)

    fun askLocation(a: Activity) {
        when {
            !Where.allowed(a) -> request(a, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            Build.VERSION.SDK_INT >= 29 && !Where.allowedAlways(a) ->
                a.dialog().setTitle("Standort immer erlauben").setMessage("Wähle «Immer zulassen». Nur so merkt Riegel, wenn du nach Hause kommst.")
                    .setPositiveButton("Weiter") { _, _ -> request(a, Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
                    .setNegativeButton("Abbrechen", null).show()
            else -> openApp(a)
        }
    }

    fun battery(a: Activity) = (a.getSystemService(Activity.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(a.packageName)
    @android.annotation.SuppressLint("BatteryLife")
    fun askBattery(a: Activity) {
        if (battery(a)) openApp(a) else go(a, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${a.packageName}")))
    }

    private val asked = HashSet<String>()

    /** Fragt nach. Wurde schon abgelehnt, zeigt Android nichts mehr: dann die App-Seite öffnen. */
    private fun request(a: Activity, vararg p: String?) {
        val l = p.filterNotNull().toTypedArray()
        if (l.isEmpty()) return
        if (l[0] in asked && !a.shouldShowRequestPermissionRationale(l[0])) { openApp(a); return }
        asked += l[0]
        a.requestPermissions(l, 7)
    }

    private fun go(a: Activity, i: Intent) {
        if (Store(a).ready && Engine.state(a).let { it.locked && !it.emergency } && Engine.active(a).s("strict") == "1") {
            a.toast("Die Android-Einstellungen sind gerade mitgesperrt."); return
        }
        try { a.startActivity(i) } catch (e: Exception) { a.toast("Diese Seite gibt es auf diesem Handy nicht.") }
    }
}
