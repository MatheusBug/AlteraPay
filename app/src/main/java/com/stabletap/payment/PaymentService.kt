package com.stabletap.payment

import android.content.Context
import android.util.Base64
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.stabletap.StableTapApp
import com.stabletap.data.Direction
import com.stabletap.data.TxDao
import com.stabletap.data.TxEntity
import com.stabletap.data.TxStatus
import com.stabletap.solana.Instructions
import com.stabletap.solana.Keypair
import com.stabletap.solana.PublicKey
import com.stabletap.solana.RpcException
import com.stabletap.solana.SolanaRpc
import com.stabletap.solana.Transaction
import com.stabletap.wallet.NonceManager
import com.stabletap.wallet.WalletRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.math.BigDecimal

sealed class PayResult {
    data class Online(val signature: String) : PayResult()
    /** Assinada offline: precisa ser entregue ao recebedor por NFC. */
    data class Offline(val rawTx: ByteArray, val signature: String) : PayResult()
}

class PaymentService(
    private val context: Context,
    private val rpc: SolanaRpc,
    private val wallet: WalletRepository,
    private val nonce: NonceManager,
    private val dao: TxDao,
) {
    // ---------- Recebedor ----------

    suspend fun newCharge(amount: BigDecimal, label: String? = "AlteraPay"): PaymentRequest {
        val me = wallet.address ?: error("Sem carteira")
        val req = PaymentRequest(me, amount, reference = Keypair.generate().publicKey, label = label)
        dao.upsert(TxEntity(req.reference.toBase58(), Direction.RECEIVED, amount.toPlainString(), null, null, TxStatus.PENDING, false, null))
        return req
    }

    /** Aguarda até a transação com essa reference aparecer confirmada na blockchain. */
    suspend fun waitForPayment(req: PaymentRequest, timeoutMs: Long = 10 * 60_000L): String? = withContext(Dispatchers.IO) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            try {
                val sig = rpc.getSignaturesForAddress(req.reference, 5).firstOrNull { !it.err }
                if (sig != null) {
                    dao.updateStatus(req.reference.toBase58(), TxStatus.CONFIRMED, sig.signature)
                    return@withContext sig.signature
                }
            } catch (_: Exception) { /* sem internet: continua tentando */ }
            delay(1500)
        }
        null
    }

    /** Recebedor recebeu uma tx assinada offline por NFC. Valida o básico e guarda para transmitir. */
    suspend fun acceptOfflineTx(req: PaymentRequest, raw: ByteArray): String {
        require(Transaction.verify(raw)) { "Assinatura da transação inválida" }
        val recipientAta = PublicKey.associatedTokenAddress(req.recipient, req.splToken)
        require(raw.containsSub(req.reference.bytes)) { "Transação não corresponde a esta cobrança" }
        require(raw.containsSub(recipientAta.bytes)) { "Transação não paga para esta carteira" }
        require(raw.containsSub(Instructions.transferCheckedData(req.amountBaseUnits(), PublicKey.USDC_DECIMALS))) {
            "Valor da transação não confere com a cobrança"
        }
        val sig = Transaction.signatureOf(raw)
        dao.upsert(TxEntity(req.reference.toBase58(), Direction.RECEIVED, req.amount.toPlainString(), null, sig, TxStatus.PENDING, true,
            Base64.encodeToString(raw, Base64.NO_WRAP)))
        scheduleBroadcast()
        return sig
    }

    // ---------- Pagador ----------

    /**
     * Tenta pagar online; se não houver internet e houver nonce em cache, assina offline.
     * Requer autenticação biométrica recente (para destravar a chave).
     */
    suspend fun pay(req: PaymentRequest): PayResult = withContext(Dispatchers.IO) {
        val kp = wallet.unlockKeypair()
        val ref = req.reference.toBase58()
        try {
            val tx = PaymentBuilder.build(kp, req, rpc.getLatestBlockhash())
            val sig = rpc.sendTransaction(tx.serialize())
            dao.upsert(TxEntity(ref, Direction.SENT, req.amount.toPlainString(), req.recipient.toBase58(), sig, TxStatus.PENDING, false, null))
            PayResult.Online(sig)
        } catch (e: IOException) {
            val nonceAcc = nonce.nonceAccount
            val nonceVal = nonce.cachedNonce
            if (nonceAcc == null || nonceVal == null) throw IllegalStateException("Sem internet e modo offline não está preparado")
            val tx = PaymentBuilder.buildWithNonce(kp, req, nonceAcc, nonceVal)
            val raw = tx.serialize()
            nonce.markUsed()
            dao.upsert(TxEntity(ref, Direction.SENT, req.amount.toPlainString(), req.recipient.toBase58(), tx.signature, TxStatus.PENDING, true,
                Base64.encodeToString(raw, Base64.NO_WRAP)))
            scheduleBroadcast()
            PayResult.Offline(raw, tx.signature)
        }
    }

    suspend fun waitForSignature(reference: String, signature: String, timeoutMs: Long = 60_000): Boolean? = withContext(Dispatchers.IO) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            when (runCatching { rpc.getSignatureStatus(signature) }.getOrNull()) {
                true -> { dao.updateStatus(reference, TxStatus.CONFIRMED, signature); return@withContext true }
                false -> { dao.updateStatus(reference, TxStatus.FAILED, signature); return@withContext false }
                null -> delay(1000)
            }
        }
        null
    }

    // ---------- Sincronização ----------

    /** Transmite as txs offline pendentes e atualiza status. Retorna true se tudo foi resolvido. */
    suspend fun broadcastPending(): Boolean = withContext(Dispatchers.IO) {
        var allDone = true
        for (tx in dao.pendingBroadcast()) {
            val raw = Base64.decode(tx.rawTx, Base64.NO_WRAP)
            val sig = tx.signature ?: Transaction.signatureOf(raw)
            try {
                var shouldWait = true
                runCatching { rpc.sendTransaction(raw) }.onFailure { e ->
                    if (e is IOException) throw e
                    val current = runCatching { rpc.getSignatureStatus(sig) }.getOrNull()
                    when (current) {
                        true -> { dao.updateStatus(tx.reference, TxStatus.CONFIRMED, sig); shouldWait = false }
                        false -> { dao.updateStatus(tx.reference, TxStatus.FAILED, sig); shouldWait = false }
                        null -> {
                            val already = e.message?.contains("already", ignoreCase = true) == true
                            if (!already) {
                                dao.updateStatus(tx.reference, TxStatus.FAILED, sig)
                                shouldWait = false
                            }
                        }
                    }
                }
                if (shouldWait && waitForSignature(tx.reference, sig, 30_000) == null) {
                    allDone = false
                }
            } catch (e: IOException) { allDone = false }
        }
        if (wallet.hasWallet && nonce.nonceAccount != null && nonce.cachedNonce == null) {
            runCatching { nonce.refresh() }
        }
        allDone
    }

    fun scheduleBroadcast() {
        val req = OneTimeWorkRequestBuilder<BroadcastWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("broadcast", ExistingWorkPolicy.REPLACE, req)
    }

    /** Prepara o modo offline (cria a nonce account se necessário e guarda o valor atual). */
    suspend fun prepareOffline() = withContext(Dispatchers.IO) {
        if (nonce.nonceAccount == null || !rpc.accountExists(nonce.nonceAccount!!)) {
            val kp = wallet.unlockKeypair()
            val sig = nonce.create(kp)
            for (i in 0 until 30) {
                if (runCatching { rpc.getSignatureStatus(sig) }.getOrNull() == true) break
                delay(1000)
            }
        }
        if (!nonce.refresh()) throw RpcException("Não foi possível ler o nonce, tente novamente")
    }
}

class BroadcastWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result =
        if (StableTapApp.instance.payments.broadcastPending()) Result.success() else Result.retry()
}

internal fun ByteArray.containsSub(sub: ByteArray): Boolean {
    outer@ for (i in 0..size - sub.size) {
        for (j in sub.indices) if (this[i + j] != sub[j]) continue@outer
        return true
    }
    return false
}
