package com.stabletap.wallet

import android.content.Context
import com.stabletap.solana.Instructions
import com.stabletap.solana.Keypair
import com.stabletap.solana.Message
import com.stabletap.solana.PublicKey
import com.stabletap.solana.SolanaRpc
import com.stabletap.solana.Transaction

/**
 * Gerencia a durable nonce account usada nos pagamentos offline.
 * O valor do nonce fica em cache para poder assinar sem internet; após cada uso ele muda e
 * precisa ser atualizado quando houver conexão.
 */
class NonceManager(context: Context, private val rpc: SolanaRpc) {
    private val prefs = context.getSharedPreferences("stabletap_nonce", Context.MODE_PRIVATE)

    val nonceAccount: PublicKey? get() = prefs.getString(KEY_ACCOUNT, null)?.let { PublicKey(it) }
    val cachedNonce: String? get() = prefs.getString(KEY_VALUE, null)

    /** Pronto para um pagamento offline? */
    val isReady: Boolean get() = nonceAccount != null && cachedNonce != null

    /** Cria a nonce account (online, ~0,0015 SOL de aluguel recuperável). */
    fun create(authority: Keypair): String {
        val nonceKp = Keypair.generate()
        val rent = rpc.getMinimumBalanceForRentExemption(Instructions.NONCE_ACCOUNT_SIZE)
        val msg = Message(
            authority.publicKey, rpc.getLatestBlockhash(),
            listOf(
                Instructions.createAccount(authority.publicKey, nonceKp.publicKey, rent, Instructions.NONCE_ACCOUNT_SIZE, PublicKey.SYSTEM_PROGRAM),
                Instructions.initializeNonce(nonceKp.publicKey, authority.publicKey),
            ),
        )
        val sig = rpc.sendTransaction(Transaction(msg).sign(authority, nonceKp).serialize())
        prefs.edit().putString(KEY_ACCOUNT, nonceKp.publicKey.toBase58()).remove(KEY_VALUE).apply()
        return sig
    }

    /** Busca o valor atual do nonce na rede (online). */
    fun refresh(): Boolean {
        val acc = nonceAccount ?: return false
        val v = rpc.getNonceValue(acc) ?: return false
        prefs.edit().putString(KEY_VALUE, v).apply()
        return true
    }

    /** Marca o nonce em cache como consumido (após assinar uma tx offline). */
    fun markUsed() { prefs.edit().remove(KEY_VALUE).apply() }

    fun clear() { prefs.edit().clear().apply() }

    companion object {
        private const val KEY_ACCOUNT = "account"
        private const val KEY_VALUE = "value"
    }
}
