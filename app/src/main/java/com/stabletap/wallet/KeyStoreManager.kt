package com.stabletap.wallet

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifra a seed com uma chave AES-GCM que nunca sai do Android Keystore.
 * A chave exige autenticação do usuário (biometria ou PIN) nos últimos 30 s.
 */
class KeyStoreManager(context: Context) {
    private val prefs = context.getSharedPreferences("stabletap_secure", Context.MODE_PRIVATE)
    private val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(): SecretKey {
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        fun spec(requireAuth: Boolean) = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .apply {
                if (requireAuth) {
                    setUserAuthenticationRequired(true)
                    if (Build.VERSION.SDK_INT >= 30) {
                        setUserAuthenticationParameters(AUTH_SECONDS, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
                    } else {
                        @Suppress("DEPRECATION") setUserAuthenticationValidityDurationSeconds(AUTH_SECONDS)
                    }
                }
            }.build()
        return try {
            gen.init(spec(true)); gen.generateKey().also { prefs.edit().putBoolean(KEY_AUTH, true).apply() }
        } catch (e: Exception) {
            // Aparelho sem bloqueio de tela: cria sem exigir autenticação (avisado na UI).
            gen.init(spec(false)); gen.generateKey().also { prefs.edit().putBoolean(KEY_AUTH, false).apply() }
        }
    }

    val isAuthProtected: Boolean get() = prefs.getBoolean(KEY_AUTH, false)

    fun hasSecret(): Boolean = prefs.contains(KEY_DATA)

    fun storeSecret(plain: ByteArray) {
        val c = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val enc = c.doFinal(plain)
        prefs.edit()
            .putString(KEY_DATA, Base64.encodeToString(enc, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(c.iv, Base64.NO_WRAP))
            .apply()
    }

    /** Deve ser chamado logo após uma autenticação biométrica bem-sucedida. */
    fun loadSecret(): ByteArray {
        val data = Base64.decode(prefs.getString(KEY_DATA, null) ?: error("Sem carteira"), Base64.NO_WRAP)
        val iv = Base64.decode(prefs.getString(KEY_IV, null), Base64.NO_WRAP)
        val c = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        return c.doFinal(data)
    }

    fun wipe() {
        prefs.edit().clear().apply()
        if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
    }

    companion object {
        private const val ALIAS = "stabletap_seed_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_DATA = "seed_enc"
        private const val KEY_IV = "seed_iv"
        private const val KEY_AUTH = "auth_protected"
        private const val AUTH_SECONDS = 30
    }
}
