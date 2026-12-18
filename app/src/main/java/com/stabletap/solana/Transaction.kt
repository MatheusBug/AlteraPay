package com.stabletap.solana

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AccountMeta(val pubkey: PublicKey, val isSigner: Boolean, val isWritable: Boolean)

class Instruction(val programId: PublicKey, val keys: List<AccountMeta>, val data: ByteArray)

internal fun shortVec(out: ByteArrayOutputStream, value: Int) {
    var v = value
    while (true) {
        var b = v and 0x7f
        v = v ushr 7
        if (v == 0) { out.write(b); return }
        b = b or 0x80
        out.write(b)
    }
}

internal fun readShortVec(buf: ByteBuffer): Int {
    var result = 0
    var shift = 0
    while (true) {
        val b = buf.get().toInt() and 0xff
        result = result or ((b and 0x7f) shl shift)
        if (b and 0x80 == 0) return result
        shift += 7
    }
}

/** Mensagem "legacy" da Solana. */
class Message(val feePayer: PublicKey, val recentBlockhash: String, val instructions: List<Instruction>) {
    val accountKeys: List<PublicKey>
    val numRequiredSignatures: Int
    private val numReadonlySigned: Int
    private val numReadonlyUnsigned: Int

    init {
        val metas = LinkedHashMap<PublicKey, AccountMeta>()
        fun add(m: AccountMeta) {
            val e = metas[m.pubkey]
            metas[m.pubkey] = if (e == null) m else AccountMeta(m.pubkey, e.isSigner || m.isSigner, e.isWritable || m.isWritable)
        }
        add(AccountMeta(feePayer, isSigner = true, isWritable = true))
        instructions.forEach { ix ->
            ix.keys.forEach(::add)
            add(AccountMeta(ix.programId, isSigner = false, isWritable = false))
        }
        val all = metas.values.toList()
        val payer = all.first()
        val rest = all.drop(1)
        val ordered = listOf(payer) +
            rest.filter { it.isSigner && it.isWritable } +
            rest.filter { it.isSigner && !it.isWritable } +
            rest.filter { !it.isSigner && it.isWritable } +
            rest.filter { !it.isSigner && !it.isWritable }
        accountKeys = ordered.map { it.pubkey }
        numRequiredSignatures = ordered.count { it.isSigner }
        numReadonlySigned = ordered.count { it.isSigner && !it.isWritable }
        numReadonlyUnsigned = ordered.count { !it.isSigner && !it.isWritable }
    }

    fun serialize(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(numRequiredSignatures); out.write(numReadonlySigned); out.write(numReadonlyUnsigned)
        shortVec(out, accountKeys.size)
        accountKeys.forEach { out.write(it.bytes) }
        out.write(Base58.decode(recentBlockhash))
        shortVec(out, instructions.size)
        instructions.forEach { ix ->
            out.write(accountKeys.indexOf(ix.programId))
            shortVec(out, ix.keys.size)
            ix.keys.forEach { out.write(accountKeys.indexOf(it.pubkey)) }
            shortVec(out, ix.data.size)
            out.write(ix.data)
        }
        return out.toByteArray()
    }
}

class Transaction(val message: Message) {
    private val signatures = arrayOfNulls<ByteArray>(message.numRequiredSignatures)
    private val messageBytes = message.serialize()

    fun sign(vararg signers: Keypair): Transaction {
        signers.forEach { kp ->
            val idx = message.accountKeys.indexOf(kp.publicKey)
            require(idx in 0 until message.numRequiredSignatures) { "Signatário não exigido: ${kp.publicKey}" }
            signatures[idx] = kp.sign(messageBytes)
        }
        return this
    }

    /** Assinatura principal (ID da transação), em base58. */
    val signature: String get() = Base58.encode(signatures[0] ?: error("Transação não assinada"))

    fun serialize(): ByteArray {
        val out = ByteArrayOutputStream()
        shortVec(out, signatures.size)
        signatures.forEach { out.write(it ?: error("Falta assinatura")) }
        out.write(messageBytes)
        return out.toByteArray()
    }

    companion object {
        /** Verifica assinaturas e extrai a assinatura principal de uma transação serializada. */
        fun signatureOf(raw: ByteArray): String {
            val buf = ByteBuffer.wrap(raw)
            val n = readShortVec(buf)
            require(n >= 1)
            val sig = ByteArray(64).also { buf.get(it) }
            return Base58.encode(sig)
        }

        /** Valida todas as assinaturas Ed25519 de uma transação legacy serializada. */
        fun verify(raw: ByteArray): Boolean = try {
            val buf = ByteBuffer.wrap(raw)
            val n = readShortVec(buf)
            if (n < 1 || buf.remaining() < n * 64 + 4) {
                false
            } else {
                val sigs = Array(n) { ByteArray(64).also { buf.get(it) } }
                val messageBytes = ByteArray(buf.remaining()).also { buf.get(it) }
                val msgBuf = ByteBuffer.wrap(messageBytes)
                val numRequiredSignatures = msgBuf.get().toInt() and 0xff
                msgBuf.get() // numReadonlySigned
                msgBuf.get() // numReadonlyUnsigned
                val k = readShortVec(msgBuf)
                if (numRequiredSignatures != n || k < n || msgBuf.remaining() < k * 32) {
                    false
                } else {
                    val keys = Array(k) { ByteArray(32).also { msgBuf.get(it) } }
                    (0 until n).all { i -> Keypair.verify(PublicKey(keys[i]), messageBytes, sigs[i]) }
                }
            }
        } catch (_: Exception) {
            false
        }
    }
}

private fun le64(v: Long) = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()
private fun le32(v: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

object Instructions {
    fun transferCheckedData(amount: Long, decimals: Int): ByteArray =
        byteArrayOf(12) + le64(amount) + byteArrayOf(decimals.toByte())

    /** SPL Token TransferChecked (12). Contas extras (ex.: reference do Solana Pay) entram como readonly. */
    fun transferChecked(
        source: PublicKey, mint: PublicKey, dest: PublicKey, owner: PublicKey,
        amount: Long, decimals: Int, references: List<PublicKey> = emptyList(),
    ) = Instruction(
        PublicKey.TOKEN_PROGRAM,
        listOf(
            AccountMeta(source, false, true),
            AccountMeta(mint, false, false),
            AccountMeta(dest, false, true),
            AccountMeta(owner, true, false),
        ) + references.map { AccountMeta(it, false, false) },
        transferCheckedData(amount, decimals),
    )

    /** Cria a conta de token associada do destinatário se ainda não existir. */
    fun createAssociatedTokenAccountIdempotent(payer: PublicKey, owner: PublicKey, mint: PublicKey) = Instruction(
        PublicKey.ASSOCIATED_TOKEN_PROGRAM,
        listOf(
            AccountMeta(payer, true, true),
            AccountMeta(PublicKey.associatedTokenAddress(owner, mint), false, true),
            AccountMeta(owner, false, false),
            AccountMeta(mint, false, false),
            AccountMeta(PublicKey.SYSTEM_PROGRAM, false, false),
            AccountMeta(PublicKey.TOKEN_PROGRAM, false, false),
        ),
        byteArrayOf(1),
    )

    fun createAccount(from: PublicKey, newAccount: PublicKey, lamports: Long, space: Long, owner: PublicKey) = Instruction(
        PublicKey.SYSTEM_PROGRAM,
        listOf(AccountMeta(from, true, true), AccountMeta(newAccount, true, true)),
        le32(0) + le64(lamports) + le64(space) + owner.bytes,
    )

    fun initializeNonce(nonce: PublicKey, authority: PublicKey) = Instruction(
        PublicKey.SYSTEM_PROGRAM,
        listOf(
            AccountMeta(nonce, false, true),
            AccountMeta(PublicKey.SYSVAR_RECENT_BLOCKHASHES, false, false),
            AccountMeta(PublicKey.SYSVAR_RENT, false, false),
        ),
        le32(6) + authority.bytes,
    )

    /** Deve ser a PRIMEIRA instrução de uma transação com durable nonce. */
    fun advanceNonce(nonce: PublicKey, authority: PublicKey) = Instruction(
        PublicKey.SYSTEM_PROGRAM,
        listOf(
            AccountMeta(nonce, false, true),
            AccountMeta(PublicKey.SYSVAR_RECENT_BLOCKHASHES, false, false),
            AccountMeta(authority, true, false),
        ),
        le32(4),
    )

    const val NONCE_ACCOUNT_SIZE = 80L
}
