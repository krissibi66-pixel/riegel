package app.riegel

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Notfallcode: HMAC-SHA256 über «RIEGEL-NOTFALL:<Nummer>», davon die ersten
 * 8 Bytes als Zahl ohne Vorzeichen, die letzten 8 Dezimalstellen.
 * Das Python-Skript in notfall/ rechnet genau gleich.
 */
object EmergencyCode {
    fun newSecret(): String {
        val b = ByteArray(32)
        SecureRandom().nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    fun newRequest(): String = "%08d".format(SecureRandom().nextInt(100_000_000))

    fun code(secretHex: String, request: String): String {
        val key = ByteArray(secretHex.length / 2) { secretHex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        val h = mac.doFinal("RIEGEL-NOTFALL:$request".toByteArray(Charsets.US_ASCII))
        val n = ByteBuffer.wrap(h, 0, 8).long
        return java.lang.Long.remainderUnsigned(n, 100_000_000L).toString().padStart(8, '0')
    }

    fun matches(secretHex: String, request: String, input: String): Boolean =
        MessageDigest.isEqual(code(secretHex, request).toByteArray(), input.filter { it.isDigit() }.toByteArray())
}
