package com.stabletap.solana

import java.math.BigInteger

object Base58 {
    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private val INDEXES = IntArray(128) { -1 }.also { arr -> ALPHABET.forEachIndexed { i, c -> arr[c.code] = i } }

    fun encode(input: ByteArray): String {
        if (input.isEmpty()) return ""
        val zeros = input.takeWhile { it.toInt() == 0 }.count()
        var n = BigInteger(1, input)
        val sb = StringBuilder()
        val base = BigInteger.valueOf(58)
        while (n > BigInteger.ZERO) {
            val (q, r) = n.divideAndRemainder(base)
            sb.append(ALPHABET[r.toInt()])
            n = q
        }
        repeat(zeros) { sb.append('1') }
        return sb.reverse().toString()
    }

    fun decode(input: String): ByteArray {
        if (input.isEmpty()) return ByteArray(0)
        var n = BigInteger.ZERO
        val base = BigInteger.valueOf(58)
        for (c in input) {
            val d = if (c.code < 128) INDEXES[c.code] else -1
            require(d >= 0) { "Caractere base58 inválido: $c" }
            n = n.multiply(base).add(BigInteger.valueOf(d.toLong()))
        }
        var bytes = n.toByteArray()
        if (bytes.size > 1 && bytes[0].toInt() == 0) bytes = bytes.copyOfRange(1, bytes.size)
        if (n == BigInteger.ZERO) bytes = ByteArray(0)
        val zeros = input.takeWhile { it == '1' }.count()
        return ByteArray(zeros) + bytes
    }
}
