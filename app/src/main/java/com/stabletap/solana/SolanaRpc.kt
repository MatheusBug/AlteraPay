package com.stabletap.solana

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.util.Base64
import java.util.concurrent.TimeUnit

class RpcException(msg: String) : Exception(msg)

data class SignatureInfo(val signature: String, val err: Boolean, val blockTime: Long?)

/** Cliente JSON-RPC mínimo da Solana. Chamadas bloqueantes — use em Dispatchers.IO. */
class SolanaRpc(private val url: String = DEVNET) {
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private var id = 0

    fun call(method: String, params: JSONArray = JSONArray()): Any? {
        val body = JSONObject().put("jsonrpc", "2.0").put("id", ++id).put("method", method).put("params", params)
        val req = Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { resp ->
            val json = JSONObject(resp.body?.string() ?: throw RpcException("Resposta vazia"))
            json.optJSONObject("error")?.let { throw RpcException(it.optString("message")) }
            return json.opt("result")
        }
    }

    private val commitment = JSONObject().put("commitment", "confirmed")

    fun getLatestBlockhash(): String =
        (call("getLatestBlockhash", JSONArray().put(commitment)) as JSONObject).getJSONObject("value").getString("blockhash")

    fun getBalanceLamports(pk: PublicKey): Long =
        (call("getBalance", JSONArray().put(pk.toBase58()).put(commitment)) as JSONObject).getLong("value")

    /** Saldo em unidades de token (ex.: USDC). Retorna 0 se a conta de token ainda não existe. */
    fun getTokenBalance(owner: PublicKey, mint: PublicKey = PublicKey.USDC_DEVNET_MINT): BigDecimal {
        val ata = PublicKey.associatedTokenAddress(owner, mint)
        return try {
            val r = call("getTokenAccountBalance", JSONArray().put(ata.toBase58()).put(commitment)) as JSONObject
            BigDecimal(r.getJSONObject("value").getString("uiAmountString"))
        } catch (e: RpcException) { BigDecimal.ZERO }
    }

    fun accountExists(pk: PublicKey): Boolean {
        val r = call("getAccountInfo", JSONArray().put(pk.toBase58()).put(JSONObject(commitment.toString()).put("encoding", "base64"))) as JSONObject
        return !r.isNull("value")
    }

    fun getMinimumBalanceForRentExemption(size: Long): Long =
        (call("getMinimumBalanceForRentExemption", JSONArray().put(size)) as Number).toLong()

    fun sendTransaction(raw: ByteArray): String {
        val opts = JSONObject().put("encoding", "base64").put("preflightCommitment", "confirmed")
        return call("sendTransaction", JSONArray().put(Base64.getEncoder().encodeToString(raw)).put(opts)) as String
    }

    /** null = ainda não visto; true = confirmado com sucesso; false = falhou. */
    fun getSignatureStatus(signature: String): Boolean? {
        val r = call("getSignatureStatuses", JSONArray().put(JSONArray().put(signature)).put(JSONObject().put("searchTransactionHistory", true))) as JSONObject
        val v = r.getJSONArray("value")
        if (v.isNull(0)) return null
        val s = v.getJSONObject(0)
        if (!s.isNull("err")) return false
        val c = s.optString("confirmationStatus")
        return if (c == "confirmed" || c == "finalized") true else null
    }

    fun getSignaturesForAddress(pk: PublicKey, limit: Int = 20): List<SignatureInfo> {
        val arr = call("getSignaturesForAddress", JSONArray().put(pk.toBase58()).put(JSONObject(commitment.toString()).put("limit", limit))) as JSONArray
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            SignatureInfo(o.getString("signature"), !o.isNull("err"), if (o.isNull("blockTime")) null else o.getLong("blockTime"))
        }
    }

    fun requestAirdrop(pk: PublicKey, lamports: Long = 1_000_000_000L): String =
        call("requestAirdrop", JSONArray().put(pk.toBase58()).put(lamports)) as String

    /** Lê o blockhash armazenado em uma nonce account (offset 40..72). */
    fun getNonceValue(nonce: PublicKey): String? {
        val r = call("getAccountInfo", JSONArray().put(nonce.toBase58()).put(JSONObject(commitment.toString()).put("encoding", "base64"))) as JSONObject
        if (r.isNull("value")) return null
        val data = Base64.getDecoder().decode(r.getJSONObject("value").getJSONArray("data").getString(0))
        if (data.size < 72) return null
        return Base58.encode(data.copyOfRange(40, 72))
    }

    companion object {
        const val DEVNET = "https://api.devnet.solana.com"
    }
}
