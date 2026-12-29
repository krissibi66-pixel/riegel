package app.riegel

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Installierte Web-Apps. Jede hat eine kleine Hülle als eigenes Paket, ihr Fenster gehört aber dem Browser.
 * Das normale Browserfenster heisst ChromeTabbedActivity, das einer Web-App SameTaskWebApkActivity oder WebappActivity.
 */
object Web {
    /** Verknüpfungen ohne eigene Hülle und Web-Apps, die sich nicht zuordnen lassen. */
    const val OTHER = "riegel.webapp"
    private const val SHELL = "org.chromium.webapk."
    private const val AT = "org.chromium.chrome.browser.webapps."

    fun isShell(pkg: String) = pkg.startsWith(SHELL)
    fun isWindow(cls: String) = cls == AT + "SameTaskWebApkActivity" || cls.startsWith(AT + "WebappActivity") || cls.startsWith(AT + "WebApkActivity")
    /** Unsichtbare Zwischenstation beim Öffnen. */
    fun isLauncher(cls: String) = cls == AT + "WebappLauncherActivity"

    fun supported(c: Context) = try {
        c.packageManager.getActivityInfo(ComponentName("com.android.chrome", AT + "WebappActivity"), 0); true
    } catch (e: Exception) { false }

    /** Zu welcher Web-App gehört das Fenster? [last] ist die zuletzt gesehene Hülle, falls die Nutzungsdaten fehlen. */
    fun resolve(c: Context, cls: String, last: String?): String {
        val all = Apps.list(c).filter { isShell(it.pkg) }
        val id = Usage.web(c) ?: last
        if (id != null && all.any { it.pkg == id }) return id
        // Zurück über die App-Übersicht: eindeutig nur, wenn ohnehin alle Web-Apps offen sind
        val cfg = Engine.active(c)
        if (cls == AT + "SameTaskWebApkActivity" && all.isNotEmpty() && all.none { Rules.isBlocked(cfg, it.pkg, it.auto) }) return all.first().pkg
        return OTHER
    }

    private fun home(c: Context, pkg: String): String? = try {
        val m = c.packageManager.getApplicationInfo(pkg, PackageManager.GET_META_DATA).metaData
        Rules.host(m?.getString("org.chromium.webapk.shell_apk.startUrl") ?: "")
    } catch (e: Exception) { null }

    const val NORMAL = "org.chromium.chrome.browser.ChromeTabbedActivity"

    /** Das normale Browserfenster hat ein Adressfeld und die Tab-Übersicht, eine Web-App beides nicht. */
    fun isNormal(root: AccessibilityNodeInfo, browser: String) = listOf("location_bar", "tab_switcher_button")
        .any { id -> root.findAccessibilityNodeInfosByViewId("$browser:id/$id").any { it.isVisibleToUser } }

    enum class Place { INSIDE, OUTSIDE, UNSURE }

    /** Verlässt man die Adresse der Web-App, blendet der Browser oben eine Adressleiste ein. Nur sie wird gelesen. */
    fun place(c: Context, root: AccessibilityNodeInfo, browser: String, web: String): Place {
        fun find(id: String) = root.findAccessibilityNodeInfosByViewId("$browser:id/$id").firstOrNull { it.isVisibleToUser }
        val bar = find("url_bar") ?: return if (find("toolbar") != null) Place.UNSURE else Place.INSIDE
        val host = Rules.host(bar.text?.toString() ?: "") ?: return Place.UNSURE
        return if (host == home(c, web)) Place.INSIDE else Place.OUTSIDE
    }
}
