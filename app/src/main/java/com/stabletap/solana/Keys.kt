package com.stabletap.solana

import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.math.ec.rfc8032.Ed25519
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Par de chaves Ed25519 (Solana). */
class Keypair(val secretSeed: ByteArray) {
    init { require(secretSeed.size == 32) }
    val publicKey: PublicKey = PublicKey(ByteArray(32).also { Ed25519.generatePublicKey(secretSeed, 0, it, 0) })

    fun sign(message: ByteArray): ByteArray =
        ByteArray(64).also { Ed25519.sign(secretSeed, 0, message, 0, message.size, it, 0) }

    companion object {
        fun generate(): Keypair = Keypair(ByteArray(32).also { SecureRandom().nextBytes(it) })

        fun verify(publicKey: PublicKey, message: ByteArray, signature: ByteArray): Boolean =
            Ed25519.verify(signature, 0, publicKey.bytes, 0, message, 0, message.size)
    }
}

/** BIP39 (mnemônico) + SLIP-0010 (derivação ed25519) — compatível com Phantom/Solflare. */
object Mnemonic {
    const val SOLANA_PATH = "m/44'/501'/0'/0'"

    fun generate(wordlist: List<String>, strengthBits: Int = 128): List<String> {
        val entropy = ByteArray(strengthBits / 8).also { SecureRandom().nextBytes(it) }
        return fromEntropy(entropy, wordlist)
    }

    fun fromEntropy(entropy: ByteArray, wordlist: List<String>): List<String> {
        require(wordlist.size == 2048)
        val hash = MessageDigest.getInstance("SHA-256").digest(entropy)
        val bits = StringBuilder()
        entropy.forEach { bits.append(String.format("%8s", Integer.toBinaryString(it.toInt() and 0xff)).replace(' ', '0')) }
        val csLen = entropy.size * 8 / 32
        bits.append(String.format("%8s", Integer.toBinaryString(hash[0].toInt() and 0xff)).replace(' ', '0').substring(0, csLen))
        return bits.chunked(11).map { wordlist[Integer.parseInt(it, 2)] }
    }

    fun isValid(words: List<String>, wordlist: List<String>): Boolean {
        if (words.size !in listOf(12, 15, 18, 21, 24)) return false
        val idx = words.map { wordlist.indexOf(it) }
        if (idx.any { it < 0 }) return false
        val bits = idx.joinToString("") { String.format("%11s", Integer.toBinaryString(it)).replace(' ', '0') }
        val csLen = bits.length / 33
        val entBits = bits.substring(0, bits.length - csLen)
        val entropy = entBits.chunked(8).map { Integer.parseInt(it, 2).toByte() }.toByteArray()
        return fromEntropy(entropy, wordlist) == words
    }

    fun toSeed(words: List<String>, passphrase: String = ""): ByteArray {
        val gen = PKCS5S2ParametersGenerator(SHA512Digest())
        gen.init(words.joinToString(" ").toByteArray(Charsets.UTF_8), ("mnemonic$passphrase").toByteArray(Charsets.UTF_8), 2048)
        return (gen.generateDerivedParameters(512) as KeyParameter).key
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA512").apply { init(SecretKeySpec(key, "HmacSHA512")) }.doFinal(data)

    /** SLIP-0010 para ed25519 (somente índices hardened). */
    fun deriveEd25519(seed: ByteArray, path: String = SOLANA_PATH): ByteArray {
        var i = hmac("ed25519 seed".toByteArray(), seed)
        var key = i.copyOfRange(0, 32)
        var chain = i.copyOfRange(32, 64)
        path.removePrefix("m/").split("/").filter { it.isNotEmpty() }.forEach { seg ->
            val index = (seg.removeSuffix("'").toLong() or 0x80000000L).toInt()
            val data = byteArrayOf(0) + key + ByteBuffer.allocate(4).putInt(index).array()
            i = hmac(chain, data)
            key = i.copyOfRange(0, 32)
            chain = i.copyOfRange(32, 64)
        }
        return key
    }

    fun toKeypair(words: List<String>): Keypair = Keypair(deriveEd25519(toSeed(words)))
}
