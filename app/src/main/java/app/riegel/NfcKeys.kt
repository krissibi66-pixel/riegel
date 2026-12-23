package app.riegel

import android.nfc.Tag
import android.nfc.tech.IsoDep

/**
 * Liest NFC-Tags (feste Nummer) und Schlüssel-Handys. Ein Schlüssel-Handy
 * ahmt per Host Card Emulation eine Karte nach und gibt sein Geheimnis zurück.
 * Die Kennung ist seit Version 1 gleich, ältere Schlüssel-Handys bleiben gültig.
 */
object NfcKeys {
    val AID: ByteArray = byteArrayOf(0xF0.toByte(), 0x52, 0x49, 0x45, 0x47, 0x45, 0x4C, 0x31)
    val OK: ByteArray = byteArrayOf(0x90.toByte(), 0x00)
    val UNKNOWN: ByteArray = byteArrayOf(0x6F, 0x00)
    private val SELECT: ByteArray =
        byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, AID.size.toByte()) + AID + byteArrayOf(0x00)

    fun isSelectCommand(cmd: ByteArray): Boolean {
        if (cmd.size < 5 + AID.size) return false
        if (cmd[0] != 0x00.toByte() || cmd[1] != 0xA4.toByte() || cmd[2] != 0x04.toByte()) return false
        return AID.indices.all { cmd[5 + it] == AID[it] }
    }

    /** null = Handy ohne Riegel oder Bankkarte: die Nummer wechselt, darum unbrauchbar. */
    fun read(tag: Tag): Key? {
        val iso = IsoDep.get(tag) ?: return Key("nfc", tag.id.joinToString("") { "%02X".format(it) })
        return try {
            iso.connect()
            iso.timeout = 2000
            val r = iso.transceive(SELECT)
            if (r.size > 2 && r[r.size - 2] == OK[0] && r[r.size - 1] == OK[1]) {
                Key("phone", String(r, 0, r.size - 2, Charsets.UTF_8))
            } else null
        } catch (e: Exception) {
            null
        } finally {
            try { iso.close() } catch (e: Exception) { }
        }
    }
}
