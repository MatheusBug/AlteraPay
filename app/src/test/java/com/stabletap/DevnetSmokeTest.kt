package com.stabletap

import com.stabletap.payment.PaymentBuilder
import com.stabletap.payment.PaymentRequest
import com.stabletap.solana.Base58
import com.stabletap.solana.Instructions
import com.stabletap.solana.Keypair
import com.stabletap.solana.PublicKey
import com.stabletap.solana.SolanaRpc
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.Base64

class DevnetSmokeTest {
    private val rpc = SolanaRpc(SolanaRpc.DEVNET)

    @Test fun devnet_rpc_and_simulate_transaction() {
        assumeTrue(System.getProperty("runDevnet") == "true")

        val blockhash = rpc.getLatestBlockhash()
        assertEquals(32, Base58.decode(blockhash).size)

        assertTrue(rpc.accountExists(PublicKey.USDC_DEVNET_MINT))

        val bal = rpc.getTokenBalance(PublicKey("Cf9abfrZbkkcKthpkKqwmA8H3LiGtGZ2ZL8NsfQzYLQP"))
        assertTrue(bal >= BigDecimal.ZERO)

        val rent = rpc.getMinimumBalanceForRentExemption(Instructions.NONCE_ACCOUNT_SIZE)
        assertTrue(rent > 0L)

        val payer = Keypair.generate()
        val req = PaymentRequest(Keypair.generate().publicKey, BigDecimal("1.50"), Keypair.generate().publicKey)
        val raw = PaymentBuilder.build(payer, req, blockhash).serialize()

        val opts = JSONObject()
            .put("encoding", "base64")
            .put("sigVerify", true)
            .put("commitment", "confirmed")
        val res = rpc.call(
            "simulateTransaction",
            JSONArray().put(Base64.getEncoder().encodeToString(raw)).put(opts),
        ) as JSONObject
        val err = res.getJSONObject("value").opt("err")
        assertTrue("Erro inesperado na simulação: $err", err == "AccountNotFound" || err == "InvalidAccountForFee")
    }
}
