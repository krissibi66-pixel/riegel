package app.riegel

/** Gemeldete Einträge vom Sperrbildschirm und Dienste, die ältere Versionen mitgesperrt haben. */
class ServicesActivity : Screen() {
    /** Dienste mit Name und Paket. Null, solange noch gesucht wird. */
    private var old: List<Pair<String, String>>? = null

    override fun onResume() {
        super.onResume()
        render()
        // Alle installierten Pakete durchsehen dauert: nicht im Vordergrund
        Thread {
            val found = Apps.wronglyBlocked(this).map { Apps.label(this, it) to it }
            runOnUiThread { if (!isDestroyed) { old = found; render() } }
        }.start()
    }

    private fun render() {
        val s = Store(this)
        val rep = s.map("reported")
        val can = Engine.state(this).editable
        val t = Engine.target(this)
        val a = Engine.active(this)
        val p = page("Systemdienste")

        p.put(section("Gemeldet"), 24)
        if (rep.isEmpty()) p.put(txt("Noch nichts. Melden kannst du auf dem Sperrbildschirm mit «Das ist keine App».", 16f, P.soft), 10)
        else p.put(group(*rep.entries.sortedBy { it.value.lowercase() }.map { (pkg, name) ->
            val now = blocked(a, pkg)
            val then = blocked(t, pkg)
            item(name, when {
                pkg in Apps.guarded -> "Schützt die Sperre"
                !now -> "Offen"
                !then -> "Wartet auf Freigabe"
                else -> "Gesperrt"
            }, now && !then) { ask(pkg, name, now && then && pkg !in Apps.guarded && can) }
        }.toTypedArray()), 10)
        if (Engine.draft(this).isNotEmpty()) p.put(button("Mit dem Schlüssel bestätigen") { AuthActivity.start(this, AuthActivity.REVIEW) }, 14)
        if (!can) p.put(txt("Während der Sperre nur lesbar.", 14f, P.dim), 12)

        val old = old
        p.put(section("Bisher fälschlich gesperrt"), 32)
        if (old == null) p.put(txt("Suche läuft.", 16f, P.soft), 10)
        else if (old.isEmpty()) p.put(txt("Keine gefunden.", 16f, P.soft), 10)
        else {
            p.put(txt("Ohne eigenes App-Symbol. Seit Version 3.3 immer offen.", 15f, P.soft), 10)
            p.put(group(*old.map { (name, pkg) -> item(name, "Offen") { info(pkg) } }.toTypedArray()), 12)
        }

        val seen = Seen.list(this)
        p.put(section("Fenster von Browser und Assistent"), 32)
        if (seen.isEmpty()) p.put(txt("Noch keine. Öffne eine Web-App oder den Assistenten und komm hierher zurück.", 15f, P.soft), 10)
        else {
            p.put(txt("So behandelt Riegel sie während der Sperre. Gemerkt werden nur die Namen.", 15f, P.soft), 10)
            p.put(group(*seen.map { (k, v) -> item(k.substringAfterLast('.'), v) { info(k.substringBefore('/'), k.substringAfter('/')) } }.toTypedArray()), 12)
            p.put(link("Namen kopieren") {
                (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Riegel", seen.joinToString("\n") { "${it.first} ${it.second}" }))
            }, 8)
        }

        p.put(section("Bleibt während der Sperre zu"), 32)
        p.put(txt("Android-Einstellungen, Paket-Installer, Berechtigungen und Play Store. Sonst liesse sich Riegel abschalten oder löschen.", 15f, P.soft), 10)
        show(p)
    }

    private fun blocked(c: Cfg, pkg: String) =
        if (pkg in Apps.guarded) c.s("strict") == "1"
        else !Apps.fixedOpen(this, pkg) && Apps.hasIcon(this, pkg) && Rules.isBlocked(c, pkg, Apps.autoCat(this, pkg))

    private fun info(pkg: String, more: String = pkg) { dialog().setTitle(Apps.label(this, pkg)).setMessage(more).setPositiveButton("OK", null).show() }

    private fun ask(pkg: String, name: String, release: Boolean) {
        val d = dialog().setTitle(name).setMessage(pkg)
            .setNegativeButton("Schliessen", null)
            .setNeutralButton("Aus Liste entfernen") { _, _ -> Store(this).let { it.put("reported", it.map("reported") - pkg) }; render() }
        if (release) d.setPositiveButton("Freigeben") { _, _ ->
            if (!Engine.edit(this, mapOf("app.$pkg" to "open"))) toast("Während der Sperre geht das nicht.")
            render()
        }
        d.show()
    }
}
