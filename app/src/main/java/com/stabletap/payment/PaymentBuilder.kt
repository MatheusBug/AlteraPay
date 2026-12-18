package com.stabletap.payment

import com.stabletap.solana.Instructions
import com.stabletap.solana.Keypair
import com.stabletap.solana.Message
import com.stabletap.solana.PublicKey
import com.stabletap.solana.Transaction

/** Monta a transação de pagamento USDC para uma cobrança. */
object PaymentBuilder {

    fun transferInstructions(payer: PublicKey, req: PaymentRequest) = listOf(
        Instructions.createAssociatedTokenAccountIdempotent(payer, req.recipient, req.splToken),
        Instructions.transferChecked(
            source = PublicKey.associatedTokenAddress(payer, req.splToken),
            mint = req.splToken,
            dest = PublicKey.associatedTokenAddress(req.recipient, req.splToken),
            owner = payer,
            amount = req.amountBaseUnits(),
            decimals = PublicKey.USDC_DECIMALS,
            references = listOf(req.reference),
        ),
    )

    /** Online: usa um blockhash recente (válido ~60 s). */
    fun build(payer: Keypair, req: PaymentRequest, recentBlockhash: String): Transaction =
        Transaction(Message(payer.publicKey, recentBlockhash, transferInstructions(payer.publicKey, req))).sign(payer)

    /** Offline: usa durable nonce — a transação não expira até ser enviada. */
    fun buildWithNonce(payer: Keypair, req: PaymentRequest, nonceAccount: PublicKey, nonceValue: String): Transaction {
        val ixs = listOf(Instructions.advanceNonce(nonceAccount, payer.publicKey)) + transferInstructions(payer.publicKey, req)
        return Transaction(Message(payer.publicKey, nonceValue, ixs)).sign(payer)
    }
}
