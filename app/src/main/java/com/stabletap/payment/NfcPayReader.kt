package com.stabletap.payment

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep

/** O celular que PAGA lê o outro celular em Reader Mode (isso desliga o HCE dele temporariamente). */
class NfcPayReader(private val activity: Activity) {
    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)

    val isAvailable get() = adapter != null
    val isEnabled get() = adapter?.isEnabled == true

    /**
     * Ativa o modo leitor. [onTag] recebe uma função de transceive já com o AID selecionado;
     * é executado numa thread de binder (pode bloquear).
     */
    fun enable(onTag: (transceive: (ByteArray) -> ByteArray) -> Unit, onError: (String) -> Unit) {
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
        adapter?.enableReaderMode(activity, { tag: Tag ->
            val iso = IsoDep.get(tag)
            if (iso == null) { onError("Isso não é um celular AlteraPay"); return@enableReaderMode }
            try {
                iso.connect()
                iso.timeout = 3000
                val sel = iso.transceive(ApduProtocol.selectAid())
                if (!ApduProtocol.isOk(sel)) {
                    onError("O outro celular não está no modo Cobrar"); return@enableReaderMode
                }
                onTag { iso.transceive(it) }
            } catch (e: Exception) {
                onError("Aproximação interrompida, tente de novo")
            } finally {
                runCatching { iso.close() }
            }
        }, flags, null)
    }

    fun disable() { adapter?.disableReaderMode(activity) }
}
