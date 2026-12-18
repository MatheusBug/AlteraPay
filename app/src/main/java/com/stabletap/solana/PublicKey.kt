package com.stabletap.solana

import org.bouncycastle.math.ec.rfc8032.Ed25519
import java.security.MessageDigest

class PublicKey(val bytes: ByteArray) {
    init { require(bytes.size == 32) { "Chave pública deve ter 32 bytes" } }
    constructor(base58: String) : this(Base58.decode(base58))

    fun toBase58(): String = Base58.encode(bytes)
    override fun toString() = toBase58()
    override fun equals(other: Any?) = other is PublicKey && other.bytes.contentEquals(bytes)
    override fun hashCode() = bytes.contentHashCode()

    companion object {
        val SYSTEM_PROGRAM = PublicKey("11111111111111111111111111111111")
        val TOKEN_PROGRAM = PublicKey("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")
        val ASSOCIATED_TOKEN_PROGRAM = PublicKey("ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL")
        val SYSVAR_RECENT_BLOCKHASHES = PublicKey("SysvarRecentB1ockHashes11111111111111111111")
        val SYSVAR_RENT = PublicKey("SysvarRent111111111111111111111111111111111")

        /** USDC de teste da Circle na devnet (6 casas decimais). */
        val USDC_DEVNET_MINT = PublicKey("4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU")
        const val USDC_DECIMALS = 6

        fun isOnCurve(bytes: ByteArray): Boolean = try {
            Ed25519.validatePublicKeyPartial(bytes, 0)
        } catch (e: Exception) { false }

        fun createProgramAddress(seeds: List<ByteArray>, programId: PublicKey): PublicKey? {
            val md = MessageDigest.getInstance("SHA-256")
            seeds.forEach { md.update(it) }
            md.update(programId.bytes)
            md.update("ProgramDerivedAddress".toByteArray())
            val hash = md.digest()
            return if (isOnCurve(hash)) null else PublicKey(hash)
        }

        fun findProgramAddress(seeds: List<ByteArray>, programId: PublicKey): Pair<PublicKey, Int> {
            for (bump in 255 downTo 0) {
                createProgramAddress(seeds + listOf(byteArrayOf(bump.toByte())), programId)?.let { return it to bump }
            }
            error("Não foi possível encontrar PDA")
        }

        fun associatedTokenAddress(owner: PublicKey, mint: PublicKey): PublicKey =
            findProgramAddress(listOf(owner.bytes, TOKEN_PROGRAM.bytes, mint.bytes), ASSOCIATED_TOKEN_PROGRAM).first
    }
}
