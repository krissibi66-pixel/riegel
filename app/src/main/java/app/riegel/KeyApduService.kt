package app.riegel

import android.nfc.cardemulation.HostApduService
import android.os.Bundle

/** Lässt dieses Handy wie ein NFC-Tag wirken, damit es ein anderes Handy entsperren kann. */
class KeyApduService : HostApduService() {

    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray {
        if (NfcKeys.isSelectCommand(commandApdu)) {
            return Store(this).ownSecret().toByteArray(Charsets.UTF_8) + NfcKeys.OK
        }
        return NfcKeys.UNKNOWN
    }

    override fun onDeactivated(reason: Int) {}
}
