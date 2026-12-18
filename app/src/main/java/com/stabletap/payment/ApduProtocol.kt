package com.stabletap.payment

import java.io.ByteArrayOutputStream

/**
 * Protocolo APDU do StableTap (ISO 7816-4 sobre ISO-DEP).
 *
 * Pagador (leitor)                         Recebedor (HCE)
 *   SELECT AID F0535441424C45        ->     90 00
 *   GET_REQUEST  (INS 0x10, P1=pág.)  ->     pedaço da URI + 61 xx (mais) | 90 00 (fim)
 *   PUT_TX       (INS 0x20, P1=flags) ->     90 00   (tx assinada, em pedaços; P1 bit0 = último)
 *   ACK          (INS 0x30, dados=sig)->     90 00   (pagamento enviado online)
 */
object ApduProtocol {
    val AID: ByteArray = hex("F0535441424C45") // "\xF0STABLE"
    const val CLA: Byte = 0x80.toByte()
    const val INS_GET_REQUEST: Byte = 0x10
    const val INS_PUT_TX: Byte = 0x20
    const val INS_ACK: Byte = 0x30
    const val CHUNK = 240

    val SW_OK = byteArrayOf(0x90.toByte(), 0x00)
    val SW_MORE = byteArrayOf(0x61, 0x00)
    val SW_NOT_READY = byteArrayOf(0x69, 0x85.toByte())
    val SW_UNKNOWN = byteArrayOf(0x6D, 0x00)
    val SW_BAD_AID = byteArrayOf(0x6A, 0x82.toByte())

    fun selectAid(): ByteArray = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, AID.size.toByte()) + AID + byteArrayOf(0x00)

    fun command(ins: Byte, p1: Int = 0, data: ByteArray = ByteArray(0)): ByteArray {
        require(data.size <= 255)
        val header = byteArrayOf(CLA, ins, p1.toByte(), 0x00)
        return if (data.isEmpty()) header + byteArrayOf(0x00) else header + byteArrayOf(data.size.toByte()) + data + byteArrayOf(0x00)
    }

    fun isSelect(apdu: ByteArray) = apdu.size >= 5 && apdu[0] == 0x00.toByte() && apdu[1] == 0xA4.toByte()
    fun selectedAid(apdu: ByteArray): ByteArray {
        if (apdu.size < 5) return ByteArray(0)
        val lc = apdu[4].toInt() and 0xff
        if (apdu.size < 5 + lc) return ByteArray(0)
        return apdu.copyOfRange(5, 5 + lc)
    }

    fun ins(apdu: ByteArray) = apdu[1]
    fun p1(apdu: ByteArray) = apdu[2].toInt() and 0xff
    fun data(apdu: ByteArray): ByteArray {
        if (apdu.size <= 5) return ByteArray(0)
        val lc = apdu[4].toInt() and 0xff
        if (apdu.size < 5 + lc) return ByteArray(0)
        return apdu.copyOfRange(5, 5 + lc)
    }

    fun status(resp: ByteArray): ByteArray = resp.copyOfRange(resp.size - 2, resp.size)
    fun payload(resp: ByteArray): ByteArray = resp.copyOfRange(0, resp.size - 2)
    fun isOk(resp: ByteArray) = resp.size >= 2 && status(resp).contentEquals(SW_OK)
    fun isMore(resp: ByteArray) = resp.size >= 2 && resp[resp.size - 2] == 0x61.toByte()

    /** Resposta paginada do lado HCE. */
    fun page(data: ByteArray, page: Int): ByteArray {
        val start = page * CHUNK
        if (start > data.size) return SW_UNKNOWN
        val end = minOf(start + CHUNK, data.size)
        return data.copyOfRange(start, end) + if (end < data.size) SW_MORE else SW_OK
    }

    fun chunks(data: ByteArray): List<ByteArray> = data.toList().chunked(CHUNK).map { it.toByteArray() }

    /** Lado leitor: lê todas as páginas usando a função de transceive fornecida. */
    fun readAll(transceive: (ByteArray) -> ByteArray, ins: Byte): ByteArray {
        val out = ByteArrayOutputStream()
        var page = 0
        while (true) {
            val r = transceive(command(ins, page))
            if (r.size < 2) throw IllegalStateException("Resposta NFC inválida")
            if (!isOk(r) && !isMore(r)) throw IllegalStateException("Cobrança não disponível (SW=${toHex(status(r))})")
            out.write(payload(r))
            if (isOk(r)) return out.toByteArray()
            page++
        }
    }

    /** Lado leitor: envia dados em pedaços. */
    fun writeAll(transceive: (ByteArray) -> ByteArray, ins: Byte, data: ByteArray) {
        val parts = chunks(data)
        parts.forEachIndexed { i, part ->
            val r = transceive(command(ins, if (i == parts.lastIndex) 1 else 0, part))
            if (!isOk(r)) throw IllegalStateException("Recebedor recusou (SW=${toHex(status(r))})")
        }
    }

    fun hex(s: String): ByteArray = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    fun toHex(b: ByteArray) = b.joinToString("") { "%02X".format(it) }
}
