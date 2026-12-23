package app.riegel

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Ein gespeicherter Schlüssel. type: "nfc" oder "phone". */
data class Key(val type: String, val value: String, val name: String = "")

/** Alles, was dauerhaft gespeichert wird. */
class Store(c: Context) {
    private val sp: SharedPreferences =
        c.applicationContext.getSharedPreferences("riegel3", Context.MODE_PRIVATE)

    fun str(k: String, d: String = ""): String = sp.getString(k, d) ?: d
    fun put(k: String, v: String) { sp.edit().putString(k, v).commit() }
    fun long(k: String): Long = sp.getLong(k, 0L)
    fun put(k: String, v: Long) { sp.edit().putLong(k, v).commit() }
    fun bool(k: String): Boolean = sp.getBoolean(k, false)
    fun put(k: String, v: Boolean) { sp.edit().putBoolean(k, v).commit() }
    fun clear() { sp.edit().clear().commit() }

    fun map(k: String): Map<String, String> {
        val o = json(k)
        return o.keys().asSequence().associateWith { o.getString(it) }
    }

    fun put(k: String, m: Map<String, String>) = put(k, JSONObject(m).toString())

    fun json(k: String): JSONObject = try { JSONObject(str(k, "{}")) } catch (e: Exception) { JSONObject() }

    val role get() = str("role")
    val ready get() = bool("ready")

    fun keys(): List<Key> {
        val a = try { JSONArray(str("keys", "[]")) } catch (e: Exception) { JSONArray() }
        return (0 until a.length()).map { a.getJSONObject(it) }
            .map { Key(it.getString("type"), it.getString("value"), it.optString("name")) }
    }

    private fun saveKeys(l: List<Key>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("type", it.type).put("value", it.value).put("name", it.name)) }
        put("keys", a.toString())
    }

    fun knows(k: Key) = keys().any { it.type == k.type && it.value == k.value }
    fun addKey(k: Key): Boolean {
        if (knows(k)) return false
        val n = keys().count { it.type == k.type } + 1
        saveKeys(keys() + k.copy(name = (if (k.type == "phone") "Schlüssel-Handy " else "NFC-Tag ") + n))
        return true
    }
    fun removeKey(k: Key) = saveKeys(keys().filterNot { it.type == k.type && it.value == k.value })

    /** Geheimnis dieses Handys, wenn es selbst als Schlüssel dient. */
    fun ownSecret(): String = str("ownSecret").ifEmpty {
        UUID.randomUUID().toString().also { put("ownSecret", it) }
    }

    /** Angaben zu einer Nacht (Joker, Entsperren, Unterbruch, Statistik). */
    fun night(d: String): JSONObject = json("nights").optJSONObject(d) ?: JSONObject()
    fun night(d: String, change: JSONObject.() -> Unit) {
        val all = json("nights")
        val n = all.optJSONObject(d) ?: JSONObject()
        n.change()
        all.put(d, n)
        // Nur die letzten 60 Nächte behalten
        val old = all.keys().asSequence().sorted().toList().dropLast(60)
        old.forEach { all.remove(it) }
        put("nights", all.toString())
    }
}
