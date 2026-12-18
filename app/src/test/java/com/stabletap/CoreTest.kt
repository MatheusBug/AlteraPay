package com.stabletap

import com.stabletap.payment.ApduProtocol
import com.stabletap.payment.ChargeSession
import com.stabletap.payment.PaymentBuilder
import com.stabletap.payment.PaymentRequest
import com.stabletap.solana.Base58
import com.stabletap.solana.Keypair
import com.stabletap.solana.Mnemonic
import com.stabletap.solana.PublicKey
import com.stabletap.solana.Transaction
import com.stabletap.wallet.CurrencyMath
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigDecimal

class CoreTest {
    private val wordlist = File("src/main/assets/bip39_english.txt").readLines().map { it.trim() }.filter { it.isNotEmpty() }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun base58_roundtrip() {
        val pk = PublicKey.TOKEN_PROGRAM
        assertEquals("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA", Base58.encode(pk.bytes))
        assertArrayEquals(ByteArray(32), Base58.decode("11111111111111111111111111111111"))
        assertEquals("11111111111111111111111111111111", Base58.encode(ByteArray(32)))
    }

    @Test fun bip39_vector() {
        val words = Mnemonic.fromEntropy(ByteArray(16), wordlist)
        assertEquals("abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about", words.joinToString(" "))
        assertTrue(Mnemonic.isValid(words, wordlist))
        assertFalse(Mnemonic.isValid(words.dropLast(1) + "abandon", wordlist))
        assertEquals(
            "c55257c360c07c72029aebc1b53c05ed0362ada38ead3e3e9efa3708e53495531f09a6987599d18264c1e1c92f2cf141630c7a3c4ab7c81b2f001698e7463b04",
            hex(Mnemonic.toSeed(words, "TREZOR")),
        )
    }

    @Test fun slip10_vector() {
        val seed = ApduProtocol.hex("000102030405060708090a0b0c0d0e0f")
        val k = Mnemonic.deriveEd25519(seed, "m/0'")
        assertEquals("68e0fe46dfb67e368c75379acec591dad19df3cde26e63b93a8e704f1dade7a3", hex(k))
        assertEquals("8c8a13df77a28f3445213a0f432fde644acaa215fc72dcdf300d5efaa85d350c", hex(Keypair(k).publicKey.bytes))
    }

    @Test fun generated_mnemonic_is_valid() {
        repeat(20) { assertTrue(Mnemonic.isValid(Mnemonic.generate(wordlist), wordlist)) }
    }

    @Test fun ata_is_off_curve_and_deterministic() {
        val owner = Keypair.generate().publicKey
        val a = PublicKey.associatedTokenAddress(owner, PublicKey.USDC_DEVNET_MINT)
        assertFalse(PublicKey.isOnCurve(a.bytes))
        assertEquals(a, PublicKey.associatedTokenAddress(owner, PublicKey.USDC_DEVNET_MINT))
        assertTrue(PublicKey.isOnCurve(owner.bytes))
    }

    @Test fun ata_matches_real_devnet_vector() {
        val owner = PublicKey("Cf9abfrZbkkcKthpkKqwmA8H3LiGtGZ2ZL8NsfQzYLQP")
        val ata = PublicKey.associatedTokenAddress(owner, PublicKey.USDC_DEVNET_MINT)
        assertEquals("5iv62nJJJHsV7pgJcA3sf9kp98uWaQcjyKtxFZ5dEbcW", ata.toBase58())
    }

    @Test fun payment_request_roundtrip() {
        val req = PaymentRequest(Keypair.generate().publicKey, BigDecimal("12.50"), Keypair.generate().publicKey, label = "Café da Ana")
        val uri = req.toUri()
        assertTrue(uri.contains("amount=12.5&"))
        val p = PaymentRequest.parse(uri)
        assertEquals(req.recipient, p.recipient)
        assertEquals(0, req.amount.compareTo(p.amount))
        assertEquals("Café da Ana", p.label)
        assertEquals(12_500_000L, p.amountBaseUnits())
    }

    @Test(expected = IllegalArgumentException::class)
    fun payment_request_rejects_too_many_decimals() {
        PaymentRequest.parse("solana:${Keypair.generate().publicKey}?amount=1.0000001&reference=${Keypair.generate().publicKey}")
    }

    @Test fun transaction_signs_and_contains_reference() {
        val payer = Keypair.generate()
        val req = PaymentRequest(Keypair.generate().publicKey, BigDecimal("3"), Keypair.generate().publicKey)
        val tx = PaymentBuilder.build(payer, req, Base58.encode(ByteArray(32) { 7 }))
        val raw = tx.serialize()
        assertEquals(tx.signature, Transaction.signatureOf(raw))
        val msg = raw.copyOfRange(65, raw.size)
        assertTrue(Keypair.verify(payer.publicKey, msg, Base58.decode(tx.signature)))
        assertTrue(raw.size < 1232) // limite de pacote da Solana
        val n = PaymentBuilder.buildWithNonce(payer, req, Keypair.generate().publicKey, Base58.encode(ByteArray(32) { 9 })).serialize()
        assertTrue(n.size < 1232)
    }

    /** Simula os dois celulares: o "leitor" conversa com a ChargeSession como faria via NFC. */
    @Test fun nfc_protocol_end_to_end() {
        val req = PaymentRequest(Keypair.generate().publicKey, BigDecimal("7.25"), Keypair.generate().publicKey, label = "Um rótulo bem comprido ".repeat(10))
        var received: ByteArray? = null
        ChargeSession.onOfflineTx = { received = it }

        // Sem cobrança ativa, o SELECT deve ser recusado
        assertFalse(ApduProtocol.isOk(ChargeSession.process(ApduProtocol.selectAid())))

        ChargeSession.start(req)
        val card: (ByteArray) -> ByteArray = { ChargeSession.process(it) }
        assertTrue(ApduProtocol.isOk(card(ApduProtocol.selectAid())))
        val uri = String(ApduProtocol.readAll(card, ApduProtocol.INS_GET_REQUEST))
        assertTrue(uri.toByteArray().size > ApduProtocol.CHUNK) // exercitou paginação
        assertEquals(req.toUri(), uri)

        val payer = Keypair.generate()
        val raw = PaymentBuilder.buildWithNonce(payer, PaymentRequest.parse(uri), Keypair.generate().publicKey, Base58.encode(ByteArray(32) { 1 })).serialize()
        ApduProtocol.writeAll(card, ApduProtocol.INS_PUT_TX, raw)
        assertArrayEquals(raw, received)
        ChargeSession.stop()
    }

    @Test fun transaction_verify_detects_tampering() {
        val payer = Keypair.generate()
        val req = PaymentRequest(Keypair.generate().publicKey, BigDecimal("2.50"), Keypair.generate().publicKey)
        val raw = PaymentBuilder.build(payer, req, Base58.encode(ByteArray(32) { 5 })).serialize()
        assertTrue(Transaction.verify(raw))

        val tamperedSig = raw.copyOf()
        tamperedSig[10] = (tamperedSig[10].toInt() xor 0x01).toByte()
        assertFalse(Transaction.verify(tamperedSig))

        val tamperedMsg = raw.copyOf()
        tamperedMsg[raw.size - 1] = (tamperedMsg[raw.size - 1].toInt() xor 0x01).toByte()
        assertFalse(Transaction.verify(tamperedMsg))

        assertFalse(Transaction.verify(ByteArray(10)))
    }

    @Test fun nfc_protocol_recovers_after_interrupted_put_tx() {
        val req = PaymentRequest(Keypair.generate().publicKey, BigDecimal("4.00"), Keypair.generate().publicKey)
        var received: ByteArray? = null
        ChargeSession.onOfflineTx = { received = it }
        ChargeSession.start(req)
        val card: (ByteArray) -> ByteArray = { ChargeSession.process(it) }

        assertTrue(ApduProtocol.isOk(card(ApduProtocol.selectAid())))
        val payer = Keypair.generate()
        val raw = PaymentBuilder.buildWithNonce(payer, req, Keypair.generate().publicKey, Base58.encode(ByteArray(32) { 3 })).serialize()
        val chunks = ApduProtocol.chunks(raw)
        assertTrue(chunks.size >= 2)

        // Envia só o primeiro pedaço e simula interrupção (novo SELECT AID sem enviar o último chunk)
        assertTrue(ApduProtocol.isOk(card(ApduProtocol.command(ApduProtocol.INS_PUT_TX, 0, chunks[0]))))
        assertNull(received)

        assertTrue(ApduProtocol.isOk(card(ApduProtocol.selectAid())))
        ApduProtocol.writeAll(card, ApduProtocol.INS_PUT_TX, raw)
        assertArrayEquals(raw, received)
        ChargeSession.stop()
    }

    @Test fun currency_math_conversions_and_formatting() {
        val rate = BigDecimal("5.80")
        val brl = CurrencyMath.usdcToBrl(BigDecimal("10.00"), rate)
        assertEquals(BigDecimal("58.00"), brl)
        assertEquals("R$ 58,00", CurrencyMath.formatBrl(brl))
        assertEquals("$10.00", CurrencyMath.formatUsdc(BigDecimal("10")))

        val usdcFromBrl = CurrencyMath.brlToUsdc(BigDecimal("50.00"), rate)
        assertTrue(usdcFromBrl.scale() <= 6)
        assertEquals(BigDecimal("8.62069"), usdcFromBrl)
        val req = PaymentRequest(Keypair.generate().publicKey, usdcFromBrl, Keypair.generate().publicKey)
        assertEquals(8_620_690L, req.amountBaseUnits())

        val exactUsdc = CurrencyMath.brlToUsdc(BigDecimal("58.00"), rate)
        assertEquals(0, exactUsdc.compareTo(BigDecimal("10")))
        assertEquals(0, exactUsdc.scale())
    }
}
