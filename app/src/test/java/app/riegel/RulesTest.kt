package app.riegel

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RulesTest {
    private val c = Cfg()
    private fun t(s: String) = LocalDateTime.parse(s)
    private val night = LocalDate.parse("2027-01-12")

    @Test fun nightCrossesMidnight() {
        assertEquals(night, Rules.nightOf(t("2027-01-12T23:59"), c))
        assertEquals(night, Rules.nightOf(t("2027-01-13T00:00"), c))
        assertEquals(night, Rules.nightOf(t("2027-01-13T06:59"), c))
        assertEquals(night.plusDays(1), Rules.nightOf(t("2027-01-13T07:00"), c))
        // Jahreswechsel
        assertEquals(LocalDate.parse("2026-12-31"), Rules.nightOf(t("2027-01-01T01:00"), c))
    }

    @Test fun startFollowsAlarm() {
        fun s(a: String?) = Rules.startOf(night, a?.let { t(it) }, false, c).toString()
        assertEquals("2027-01-13T00:00", s(null))
        assertEquals("2027-01-12T21:30", s("2027-01-13T06:00"))
        assertEquals("2027-01-12T23:30", s("2027-01-13T08:00"))
        assertEquals("2027-01-13T00:00", s("2027-01-13T08:30"))
        assertEquals("2027-01-13T00:00", s("2027-01-13T12:00"))
        assertEquals("2027-01-12T19:30", s("2027-01-13T04:00"))
        assertEquals("2027-01-13T00:00", s("2027-01-13T03:59"))
        assertEquals("2027-01-13T00:00", s("2027-01-13T13:01"))
        // Wecker erst übermorgen zählt nicht für heute
        assertEquals("2027-01-13T00:00", s("2027-01-14T06:00"))
        assertEquals("2027-01-13T01:30", Rules.startOf(night, t("2027-01-13T06:00"), true, c).toString())
    }

    @Test fun joker() {
        fun p(at: String, used: Int = 0, tonight: Boolean = false, locked: Boolean = false) = Rules.jokerProblem(t(at), c, used, tonight, locked)
        assertNull(p("2027-01-12T21:59"))
        assertNotNull(p("2027-01-12T22:00"))
        assertNotNull(p("2027-01-13T00:10"))
        assertNotNull(p("2027-01-12T20:00", used = 2))
        assertNotNull(p("2027-01-12T20:00", tonight = true))
        assertNotNull(p("2027-01-12T21:45", locked = true))
        assertEquals(LocalDate.parse("2027-01-11"), Rules.weekStart(LocalDate.parse("2027-01-17")))
        assertEquals(LocalDate.parse("2027-01-18"), Rules.weekStart(LocalDate.parse("2027-01-18")))
    }

    @Test fun nextMorning() {
        assertEquals("2027-01-13T07:00", Rules.nextMorning(t("2027-01-12T21:00"), c).toString())
        assertEquals("2027-01-13T07:00", Rules.nextMorning(t("2027-01-13T02:00"), c).toString())
        assertEquals("2027-01-14T07:00", Rules.nextMorning(t("2027-01-13T07:00"), c).toString())
    }

    @Test fun loosening() {
        val auto = { p: String -> if (p == "yt") Cat.VIDEO else Cat.OTHER }
        val b = Cfg(mapOf("cat.OTHER" to "0", "app.game" to "block"))
        fun l(k: String, v: String) = Rules.loosens(b, k, v, auto)
        assertTrue(l("app.yt", "open")); assertFalse(l("app.x", "block")); assertTrue(l("app.game", ""))
        assertTrue(l("cat.VIDEO", "0")); assertFalse(l("cat.OTHER", "1"))
        assertTrue(l("appcat.yt", "OTHER")); assertFalse(l("appcat.x", "VIDEO"))
        assertTrue(l("note", "yt")); assertFalse(l("note", "x"))
        assertTrue(l("latest", "60")); assertFalse(l("latest", "-30"))
        assertTrue(l("sleep", "480")); assertFalse(l("sleep", "540"))
        assertTrue(l("end", "390")); assertFalse(l("end", "450"))
        assertTrue(l("jokers", "3")); assertFalse(l("jokers", "1"))
        assertTrue(l("strict", "0")); assertFalse(l("home", "47.1,8.1"))
        assertTrue(Rules.loosens(Cfg(mapOf("home" to "47,8")), "home", "46,8", auto))
    }

    @Test fun newAppsFollowTheirCategory() {
        assertTrue(Rules.isBlocked(Cfg(mapOf("cat.GAME" to "1")), "neu.spiel", Cat.GAME))
        assertFalse(Rules.isBlocked(Cfg(mapOf("cat.GAME" to "0")), "neu.spiel", Cat.GAME))
        assertFalse(Rules.isBlocked(Cfg(mapOf("app.neu.spiel" to "open")), "neu.spiel", Cat.GAME))
    }

    @Test fun firstNight() {
        val s = t("2027-01-13T00:00")
        // Um 23:25 eingerichtet: es bleibt bei 00:00, nicht 00:25
        assertEquals(s, Rules.firstNight(s, t("2027-01-13T00:25")))
        // Um 00:30 eingerichtet: noch eine Stunde
        assertEquals(t("2027-01-13T01:30"), Rules.firstNight(s, t("2027-01-13T01:30")))
        assertEquals(s, Rules.firstNight(s, null))
    }

    @Test fun bolt() {
        val s = t("2027-01-13T00:00")
        assertEquals(0.06f, Rules.boltProgress(t("2027-01-12T20:59"), s, false), 0.001f)
        assertEquals(0.48f, Rules.boltProgress(t("2027-01-12T22:30"), s, false), 0.01f)
        assertTrue(Rules.boltProgress(s.minusSeconds(1), s, false) < 0.91f)
        assertEquals(1f, Rules.boltProgress(s, s, true), 0f)
    }

    @Test fun place() {
        assertEquals(Where.Place.HOME, Where.judge(50f, 20f, 300))
        assertEquals(Where.Place.AWAY, Where.judge(2000f, 50f, 300))
        assertEquals(Where.Place.UNCLEAR, Where.judge(450f, 30f, 300))
        assertEquals(Where.Place.UNCLEAR, Where.judge(3000f, 5000f, 300))
        assertEquals(Where.Place.HOME, Where.judge(600f, 800f, 300))
    }

    @Test fun codeMatchesPythonScript() {
        val l = javaClass.getResource("/codes.txt")!!.readText().trim().lines()
        assertEquals(300, l.size)
        l.forEach { val (s, r, c) = it.split(' '); assertEquals(c, EmergencyCode.code(s, r)) }
        val (s, r, k) = l[1].split(' ')
        assertTrue(EmergencyCode.matches(s, r, k.take(4) + " " + k.drop(4)))
        assertFalse(EmergencyCode.matches(s, "12345678", k))
        assertEquals(64, EmergencyCode.newSecret().length)
    }
}
