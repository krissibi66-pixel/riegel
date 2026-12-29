package app.riegel

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.Settings
import android.telecom.TelecomManager

data class AppInfo(val pkg: String, val label: String, val auto: Cat)

/** Welche Apps es gibt, in welche Kategorie sie gehören und was gesperrt wird. */
object Apps {
    private val known = mapOf(
        Cat.SOCIAL to listOf("instagram", "facebook", "snapchat", "whatsapp", "telegram", "threads", "twitter", "reddit",
            "discord", "pinterest", "linkedin", "tumblr", "bereal", "securesms", "threema", "mastodon", "bluesky", "xyz.blueskyweb", "jodel"),
        Cat.VIDEO to listOf("youtube", "netflix", "musically", "tiktok", "twitch", "disney", "zattoo", "amazon.avod", "dazn",
            "sky.", "skysport", "playsuisse", "srgssr", "wilmaa", "teleboy", "crunchyroll", "vimeo", "joyn", "paramount"),
        Cat.NEWS to listOf("20min", "blick", "tagesanzeiger", "nzz", "watson", "srf.news", "srfnews", "news", "flipboard", "feedly", "guardian", "bbc.mobile"),
        Cat.SHOP to listOf("amazon.mshop", "amazon.windowshop", "zalando", "digitec", "galaxus", "ricardo", "tutti", "temu", "aliexpress",
            "shein", "zzkko", "ebay", "etsy", "ikea", "vinted", "wish"),
    )

    /** Beim Einrichten als offen vorgeschlagen: Stichworte in Paketname oder App-Name. */
    private val openHints = listOf("com.whatsapp", "spotify", "youtube.music", "apple.android.music", "deezer", "tidal",
        "deskclock", "clockpackage", ".clock", "com.google.android.apps.tasks", "authenticator", "ch.sbb", "apps.maps", "twint",
        "tagebuch", "journal", "diary", "daylio")

    private val cache = HashMap<String, Cat>()
    private var browsers: Set<String>? = null

    fun clearCache() { synchronized(cache) { cache.clear(); browsers = null } }

    fun autoCat(c: Context, pkg: String): Cat = synchronized(cache) {
        cache.getOrPut(pkg) {
            val p = pkg.lowercase()
            val isMusic = p.contains("youtube.music")
            val b = browsers ?: findBrowsers(c).also { browsers = it }
            val byName = known.entries.firstOrNull { (_, l) -> l.any { p.contains(it) } }?.key
            val sys = try { c.packageManager.getApplicationInfo(pkg, 0) } catch (e: Exception) { null }
            when {
                isMusic -> Cat.OTHER
                pkg in b -> Cat.BROWSER
                sys != null && (sys.category == ApplicationInfo.CATEGORY_GAME || sys.flags and FLAG_GAME != 0) -> Cat.GAME
                byName != null -> byName
                sys == null -> Cat.OTHER
                sys.category == ApplicationInfo.CATEGORY_SOCIAL -> Cat.SOCIAL
                sys.category == ApplicationInfo.CATEGORY_VIDEO -> Cat.VIDEO
                sys.category == ApplicationInfo.CATEGORY_NEWS -> Cat.NEWS
                else -> Cat.OTHER
            }
        }
    }

    @Suppress("DEPRECATION")
    private const val FLAG_GAME = ApplicationInfo.FLAG_IS_GAME

    private fun findBrowsers(c: Context): Set<String> {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")).addCategory(Intent.CATEGORY_BROWSABLE)
        return c.packageManager.queryIntentActivities(i, android.content.pm.PackageManager.MATCH_ALL or android.content.pm.PackageManager.GET_RESOLVED_FILTER)
            // Browser nehmen jede Adresse an, andere Apps nur ihre eigenen
            .filter { it.filter != null && it.filter.countDataAuthorities() == 0 }
            .map { it.activityInfo.packageName }.toSet()
    }

    fun isPhone(c: Context, pkg: String): Boolean {
        if (pkg in setOf("com.android.phone", "com.android.server.telecom", "com.android.incallui", "com.samsung.android.incallui",
                "com.android.dialer", "com.google.android.dialer", "com.samsung.android.dialer", "com.android.emergency",
                "com.google.android.apps.safetyhub", "com.android.cellbroadcastreceiver", "com.google.android.cellbroadcastreceiver")) return true
        val tm = c.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        return pkg == tm?.defaultDialerPackage
    }

    /** Telefon, Notrufe, Startbildschirm, Tastatur: immer offen, nicht einstellbar. */
    fun fixedOpen(c: Context, pkg: String): Boolean {
        if (pkg == c.packageName || pkg == "android" || pkg == "com.android.systemui") return true
        if (isPhone(c, pkg)) return true
        if (isKeyboard(c, pkg)) return true
        return pkg == homePkg(c)
    }

    fun homePkg(c: Context): String? = c.packageManager
        .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName

    /** Hier läuft der Sprachassistent. Bei Gemini gehören Fenster und ganze App beide zur Google-App. */
    internal val assistants = mutableSetOf("com.google.android.googlequicksearchbox")

    /** Das kleine Fenster des Assistenten. Die ganze Gemini-App heisst «…robin.main.MainActivity» und gehört nicht dazu. */
    fun isAssistWindow(pkg: String, cls: String): Boolean = pkg in assistants &&
        (cls.contains(".floaty.") || cls.contains("VoiceInteraction") || cls.contains(".handsfree."))

    /** Hier könnte man Riegel abschalten oder löschen. */
    val guarded = setOf("com.android.settings", "com.android.packageinstaller", "com.google.android.packageinstaller",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller", "com.android.vending",
        "com.samsung.accessibility", "com.miui.securitycenter")

    /** Die gewählte Tastatur. Fenster anderer Tastaturen fängt isScreen ab. */
    fun isKeyboard(c: Context, pkg: String): Boolean = Settings.Secure
        .getString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$pkg/") == true

    private fun iconIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    /**
     * Nur was ein Symbol in der App-Übersicht hat, ist eine App. Genau diese stehen auch in der Liste.
     * getLaunchIntentForPackage taugt dafür nicht: Es findet auch Dienste, die nur eine Info-Seite haben.
     */
    fun hasIcon(c: Context, pkg: String): Boolean = pkg == Web.OTHER ||
        c.packageManager.queryIntentActivities(iconIntent().setPackage(pkg), 0).isNotEmpty()

    /** Gehört das Fenster zu einem richtigen Bildschirm der App? Overlays und Blasen tun das nicht. */
    fun isScreen(c: Context, pkg: String, cls: String): Boolean = try {
        c.packageManager.getActivityInfo(android.content.ComponentName(pkg, cls), 0)
        true
    } catch (e: Exception) { false }

    /** Dienste ohne Symbol, die Riegel bis Version 3.2 mitgesperrt hat. */
    fun wronglyBlocked(c: Context): List<String> {
        val cfg = Engine.active(c)
        return c.packageManager.getInstalledApplications(0).map { it.packageName }
            .filter { it !in guarded && !fixedOpen(c, it) && !hasIcon(c, it) }
            .filter { c.packageManager.getLaunchIntentForPackage(it) != null && Rules.isBlocked(cfg, it, autoCat(c, it)) }
            .sortedBy { label(c, it).lowercase() }
    }

    fun blocksNow(c: Context, pkg: String, cls: String, st: St): Boolean {
        if (!st.locked || fixedOpen(c, pkg)) return false
        val cfg = Engine.active(c)
        if (pkg in guarded) {
            if (st.emergency || cfg.s("strict") != "1") return false
            // Die kleinen Schalter-Fenster und Berechtigungsfragen offener Apps bleiben erlaubt
            return !cls.contains("Panel") && !cls.contains("GrantPermissions")
        }
        if (!hasIcon(c, pkg)) return false
        return Rules.isBlocked(cfg, pkg, autoCat(c, pkg))
    }

    fun list(c: Context): List<AppInfo> {
        val pm = c.packageManager
        return pm.queryIntentActivities(iconIntent(), 0)
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName !in guarded && !fixedOpen(c, it.activityInfo.packageName) }
            .map {
                val p = it.activityInfo.packageName
                AppInfo(p, it.loadLabel(pm).toString() + if (Web.isShell(p)) " (Web-App)" else "", autoCat(c, p))
            }
            .let { if (Web.supported(c)) it + AppInfo(Web.OTHER, label(c, Web.OTHER), Cat.OTHER) else it }
            .sortedBy { it.label.lowercase() }
    }

    fun label(c: Context, pkg: String): String = if (pkg == Web.OTHER) "Andere Web-Apps" else try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    fun suggestOpen(c: Context): Map<String, String> = list(c).filter { a ->
        val t = (a.pkg + " " + a.label).lowercase()
        openHints.any { t.contains(it) }
    }.associate { "app.${it.pkg}" to "open" }

    fun suggestNote(c: Context): String =
        if (c.packageManager.getLaunchIntentForPackage("com.google.android.apps.tasks") != null) "com.google.android.apps.tasks" else ""

    fun countBlocked(c: Context, cfg: Cfg): Int = list(c).count { Rules.isBlocked(cfg, it.pkg, it.auto) }

    /** Eine Änderung in einem kurzen Satz. */
    fun describe(c: Context, from: Cfg, k: String, v: String): String {
        val old = from.s(k)
        fun time(x: String) = Rules.hm(x.toIntOrNull() ?: 0)
        return when {
            k.startsWith("cat.") -> "${Cat.of(k.drop(4))?.label} wird ${if (v == "1") "gesperrt" else "freigegeben"}."
            k.startsWith("appcat.") -> "${label(c, k.drop(7))} kommt zu ${Cat.of(v)?.label ?: autoCat(c, k.drop(7)).label}."
            k.startsWith("app.") -> {
                val p = k.drop(4)
                "${label(c, p)} wird ${if (Rules.isBlocked(from.with(k, v), p, autoCat(c, p))) "gesperrt" else "freigegeben"}."
            }
            k == "latest" -> "Spätestens zu: ${time(old)} wird ${time(v)}."
            k == "sleep" -> "Vor dem Wecker: ${Rules.hours(old.toInt())} wird ${Rules.hours(v.toInt())}."
            k == "alarmFrom" -> "Wecker zählen ab ${time(v)}."
            k == "alarmTo" -> "Wecker zählen bis ${time(v)}."
            k == "end" -> "Offen ab: ${time(old)} wird ${time(v)}."
            k == "unlock" -> "Guthaben pro Nacht: $old wird $v Minuten."
            k == "free" -> "Freier Tag: kein Wecker bis ${time(v)}."
            k == "wait" -> "Timer am Morgen: $old wird $v Minuten."
            k == "cap" -> "An freien Tagen spätestens offen: ${time(v)}."
            k == "jokers" -> "Joker pro Woche: $old wird $v."
            k == "jokerUntil" -> "Joker einlösbar bis ${time(v)}."
            k == "jokerLock" -> "Mit Joker zu um ${time(v)}."
            k == "strict" -> if (v == "1") "Android-Einstellungen werden mitgesperrt." else "Android-Einstellungen bleiben offen."
            k == "assist" -> if (v == "1") "Der Sprachassistent bleibt erreichbar." else "Der Sprachassistent wird mitgesperrt."
            k == "home" -> "Neuer Standort für Zuhause."
            k == "radius" -> "Umkreis von Zuhause: $v m."
            k == "note" -> if (v.isEmpty()) "Keine App für «Frage parken»." else "«Frage parken» öffnet ${label(c, v)}."
            else -> k
        }
    }

}
