package app.riegel

import android.content.Context

/** Namen der letzten Fenster von Browser, Web-Apps und Assistent. Nur Namen, keine Inhalte. Bleibt auf dem Handy. */
object Seen {
    private const val MAX = 15

    fun add(c: Context, pkg: String, cls: String, blocked: Boolean) {
        if (!(Web.isShell(pkg) || pkg in Apps.assistants || pkg == "com.google.android.apps.bard" || cls.startsWith("org.chromium.chrome."))) return
        val s = Store(c)
        val key = "$pkg/$cls"
        val old = s.map("windows")
        val state = if (blocked) "Gesperrt" else "Offen"
        if (old[key]?.substringAfter('|') == state) return
        val all = old + (key to "${System.currentTimeMillis()}|$state")
        s.put("windows", all.entries.sortedByDescending { it.value.substringBefore('|').toLongOrNull() ?: 0L }.take(MAX).associate { it.key to it.value })
    }

    /** Neueste zuerst: Paket/Fenster und ob es während der Sperre offen ist. */
    fun list(c: Context): List<Pair<String, String>> = Store(c).map("windows").entries
        .sortedByDescending { it.value.substringBefore('|').toLongOrNull() ?: 0L }.map { it.key to it.value.substringAfter('|') }
}
