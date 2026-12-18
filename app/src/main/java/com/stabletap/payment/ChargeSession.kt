package com.stabletap.payment

import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Estado compartilhado entre a tela "Cobrar" e o HostApduService.
 * Lógica pura (sem Android) para poder ser testada como um "cartão" simulado.
 */
object ChargeSession {
    private val active = AtomicReference<ByteArray?>(null)
    private val incoming = ByteArrayOutputStream()

    /** Chamado quando uma tx offline completa chega por NFC. */
    @Volatile var onOfflineTx: ((ByteArray) -> Unit)? = null
    /** Chamado quando o pagador avisa que enviou online (assinatura em base58). */
    @Volatile var onAck: ((String) -> Unit)? = null
    /** Chamado quando o pagador leu a cobrança. */
    @Volatile var onRead: (() -> Unit)? = null

    fun resetIncoming() { synchronized(incoming) { incoming.reset() } }

    fun start(req: PaymentRequest) { active.set(req.toUri().toByteArray()); resetIncoming() }
    fun stop() { active.set(null); resetIncoming() }
    val isActive get() = active.get() != null

    /** Processa um APDU recebido e devolve a resposta. */
    fun process(apdu: ByteArray): ByteArray {
        val req = active.get()
        if (ApduProtocol.isSelect(apdu)) {
            if (!ApduProtocol.selectedAid(apdu).contentEquals(ApduProtocol.AID)) return ApduProtocol.SW_BAD_AID
            resetIncoming()
            return if (req != null) ApduProtocol.SW_OK else ApduProtocol.SW_NOT_READY
        }
        if (req == null) return ApduProtocol.SW_NOT_READY
        return when (ApduProtocol.ins(apdu)) {
            ApduProtocol.INS_GET_REQUEST -> {
                val p = ApduProtocol.p1(apdu)
                ApduProtocol.page(req, p).also { if (ApduProtocol.isOk(it)) onRead?.invoke() }
            }
            ApduProtocol.INS_PUT_TX -> {
                val complete = synchronized(incoming) {
                    incoming.write(ApduProtocol.data(apdu))
                    if (ApduProtocol.p1(apdu) and 1 == 1) incoming.toByteArray().also { incoming.reset() } else null
                }
                complete?.let { onOfflineTx?.invoke(it) }
                ApduProtocol.SW_OK
            }
            ApduProtocol.INS_ACK -> {
                onAck?.invoke(String(ApduProtocol.data(apdu)))
                ApduProtocol.SW_OK
            }
            else -> ApduProtocol.SW_UNKNOWN
        }
    }
}
