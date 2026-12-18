package com.stabletap.wallet

import android.content.Context
import com.stabletap.solana.Keypair
import com.stabletap.solana.Mnemonic
import com.stabletap.solana.PublicKey

/** Carteira não-custodial: o mnemônico fica cifrado no aparelho; o endereço público fica em claro. */
class WalletRepository(private val context: Context) {
    private val keystore = KeyStoreManager(context)
    private val prefs = context.getSharedPreferences("stabletap_wallet", Context.MODE_PRIVATE)

    val wordlist: List<String> by lazy {
        context.assets.open("bip39_english.txt").bufferedReader().readLines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    val hasWallet: Boolean get() = keystore.hasSecret() && prefs.contains(KEY_ADDRESS)
    val isAuthProtected: Boolean get() = keystore.isAuthProtected

    val address: PublicKey? get() = prefs.getString(KEY_ADDRESS, null)?.let { PublicKey(it) }

    fun newMnemonic(): List<String> = Mnemonic.generate(wordlist)

    fun isValidMnemonic(words: List<String>) = Mnemonic.isValid(words, wordlist)

    /** Salva (requer autenticação recente). */
    fun save(words: List<String>) {
        require(isValidMnemonic(words)) { "Frase de recuperação inválida" }
        val kp = Mnemonic.toKeypair(words)
        keystore.storeSecret(words.joinToString(" ").toByteArray())
        prefs.edit().putString(KEY_ADDRESS, kp.publicKey.toBase58()).apply()
    }

    /** Requer autenticação recente. */
    fun unlockKeypair(): Keypair = Mnemonic.toKeypair(String(keystore.loadSecret()).split(" "))

    fun revealMnemonic(): List<String> = String(keystore.loadSecret()).split(" ")

    fun wipe() {
        keystore.wipe()
        prefs.edit().clear().apply()
    }

    companion object { private const val KEY_ADDRESS = "address" }
}
