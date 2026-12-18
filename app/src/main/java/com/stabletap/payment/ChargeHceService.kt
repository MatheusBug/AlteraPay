package com.stabletap.payment

import android.nfc.cardemulation.HostApduService
import android.os.Bundle

/** O celular que COBRA se comporta como um "cartão" NFC enquanto a tela Cobrar está aberta. */
class ChargeHceService : HostApduService() {
    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray =
        try { ChargeSession.process(commandApdu) } catch (e: Exception) { ApduProtocol.SW_UNKNOWN }

    override fun onDeactivated(reason: Int) {
        ChargeSession.resetIncoming()
    }
}
