package com.stabletap.payment

import com.stabletap.solana.PublicKey
import java.math.BigDecimal
import java.net.URLDecoder
import java.net.URLEncoder

/** Cobrança no formato Solana Pay (transfer request). Mesmo payload para NFC e QR. */
data class PaymentRequest(
    val recipient: PublicKey,
    val amount: BigDecimal,
    val reference: PublicKey,
    val splToken: PublicKey = PublicKey.USDC_DEVNET_MINT,
    val label: String? = null,
    val message: String? = null,
) {
    init { require(amount.signum() > 0) { "Valor deve ser positivo" } }

    fun toUri(): String {
        val sb = StringBuilder("solana:").append(recipient.toBase58())
        sb.append("?amount=").append(amount.stripTrailingZeros().toPlainString())
        sb.append("&spl-token=").append(splToken.toBase58())
        sb.append("&reference=").append(reference.toBase58())
        label?.let { sb.append("&label=").append(enc(it)) }
        message?.let { sb.append("&message=").append(enc(it)) }
        return sb.toString()
    }

    /** Valor em unidades mínimas (USDC tem 6 casas). */
    fun amountBaseUnits(decimals: Int = PublicKey.USDC_DECIMALS): Long =
        amount.movePointRight(decimals).setScale(0).longValueExact()

    companion object {
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        private fun dec(s: String) = URLDecoder.decode(s, "UTF-8")

        fun parse(uri: String): PaymentRequest {
            require(uri.startsWith("solana:")) { "Não é uma cobrança Solana Pay" }
            val body = uri.removePrefix("solana:")
            val recipient = body.substringBefore("?")
            val params = body.substringAfter("?", "").split("&").filter { it.contains("=") }
                .associate { it.substringBefore("=") to dec(it.substringAfter("=")) }
            val amount = BigDecimal(params["amount"] ?: throw IllegalArgumentException("Cobrança sem valor"))
            require(amount.scale() <= PublicKey.USDC_DECIMALS) { "Valor com casas decimais demais" }
            return PaymentRequest(
                recipient = PublicKey(recipient),
                amount = amount,
                reference = PublicKey(params["reference"] ?: throw IllegalArgumentException("Cobrança sem reference")),
                splToken = params["spl-token"]?.let { PublicKey(it) } ?: PublicKey.USDC_DEVNET_MINT,
                label = params["label"],
                message = params["message"],
            )
        }
    }
}
