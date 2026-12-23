package app.riegel

import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.SystemClock

/** Bildschirm, der Schlüssel per NFC liest, solange er offen ist. */
abstract class NfcScreen : Screen(), NfcAdapter.ReaderCallback {
    protected val nfc: NfcAdapter? by lazy { NfcAdapter.getDefaultAdapter(this) }
    private var last = 0L

    abstract fun onKey(key: Key)

    override fun onResume() {
        super.onResume()
        try {
            nfc?.takeIf { it.isEnabled }?.enableReaderMode(this, this,
                NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or
                    NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, null)
        } catch (e: Exception) { }
    }

    override fun onPause() {
        super.onPause()
        try { nfc?.disableReaderMode(this) } catch (e: Exception) { }
    }

    override fun onTagDiscovered(tag: Tag) {
        val k = NfcKeys.read(tag)
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            // Aneinanderliegende Handys melden sich mehrmals: nur einmal zählen
            val t = SystemClock.elapsedRealtime()
            if (t - lastAny < 3000) return@runOnUiThread
            if (k == null) {
                if (t - last > 3000) toast("Kein Schlüssel erkannt. Auf dem anderen Handy muss Riegel als Schlüssel offen sein.")
                last = t
            } else {
                lastAny = t
                onKey(k)
            }
        }
    }

    protected fun nfcHint(): String? = when {
        nfc == null -> "Dieses Handy hat kein NFC."
        nfc?.isEnabled == false -> "NFC ist aus."
        else -> null
    }

    protected fun openNfcSwitch() {
        try {
            startActivity(android.content.Intent(
                if (android.os.Build.VERSION.SDK_INT >= 29) android.provider.Settings.Panel.ACTION_NFC else android.provider.Settings.ACTION_NFC_SETTINGS))
        } catch (e: Exception) {
            toast("NFC lässt sich in den Schnelleinstellungen einschalten.")
        }
    }

    companion object { private var lastAny = 0L }
}
