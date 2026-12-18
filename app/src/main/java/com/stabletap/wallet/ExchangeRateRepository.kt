package com.stabletap.wallet

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class DisplayCurrency { USDC, BRL }

object CurrencyMath {
    private val ptBr = Locale("pt", "BR")
    private val usLocale = Locale.US

    fun usdcToBrl(usdc: BigDecimal, rate: BigDecimal): BigDecimal =
        usdc.multiply(rate).setScale(2, RoundingMode.HALF_UP)

    fun brlToUsdc(brl: BigDecimal, rate: BigDecimal): BigDecimal {
        require(rate > BigDecimal.ZERO) { "Cotação inválida" }
        val raw = brl.divide(rate, 6, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (raw.scale() < 0) raw.setScale(0) else raw
    }

    fun formatBrl(amount: BigDecimal): String {
        val df = DecimalFormat("#,##0.00", DecimalFormatSymbols(ptBr))
        return "R$ ${df.format(amount)}"
    }

    fun formatUsdc(amount: BigDecimal): String {
        val stripped = amount.stripTrailingZeros()
        val scale = maxOf(2, minOf(6, stripped.scale()))
        val df = DecimalFormat("#,##0.${"0".repeat(scale)}", DecimalFormatSymbols(usLocale))
        return "$${df.format(amount)}"
    }

    fun formatRate(rate: BigDecimal): String = formatBrl(rate.setScale(2, RoundingMode.HALF_UP))
}

class ExchangeRateRepository(context: Context) {
    private val prefs = context.getSharedPreferences("alterapay_fx", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()

    private val _currency = MutableStateFlow(
        runCatching { DisplayCurrency.valueOf(prefs.getString(KEY_CURRENCY, "BRL") ?: "BRL") }
            .getOrDefault(DisplayCurrency.BRL)
    )
    val currency: StateFlow<DisplayCurrency> = _currency.asStateFlow()

    private val _usdToBrl = MutableStateFlow(
        runCatching { BigDecimal(prefs.getString(KEY_RATE, DEFAULT_RATE) ?: DEFAULT_RATE) }
            .getOrDefault(BigDecimal(DEFAULT_RATE))
    )
    val usdToBrl: StateFlow<BigDecimal> = _usdToBrl.asStateFlow()

    fun setCurrency(c: DisplayCurrency) {
        _currency.value = c
        prefs.edit().putString(KEY_CURRENCY, c.name).apply()
    }

    fun toggleCurrency() = setCurrency(if (_currency.value == DisplayCurrency.BRL) DisplayCurrency.USDC else DisplayCurrency.BRL)

    suspend fun refreshRate(): Boolean = withContext(Dispatchers.IO) {
        val rate = fetchAwesomeApi() ?: fetchOpenErApi() ?: return@withContext false
        if (rate <= BigDecimal.ZERO) return@withContext false
        _usdToBrl.value = rate
        prefs.edit()
            .putString(KEY_RATE, rate.toPlainString())
            .putLong(KEY_UPDATED, System.currentTimeMillis())
            .apply()
        true
    }

    private fun fetchAwesomeApi(): BigDecimal? = runCatching {
        val req = Request.Builder().url("https://economia.awesomeapi.com.br/json/last/USD-BRL").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            BigDecimal(JSONObject(body).getJSONObject("USDBRL").getString("bid"))
        }
    }.getOrNull()

    private fun fetchOpenErApi(): BigDecimal? = runCatching {
        val req = Request.Builder().url("https://open.er-api.com/v6/latest/USD").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val d = JSONObject(body).getJSONObject("rates").getDouble("BRL")
            BigDecimal.valueOf(d)
        }
    }.getOrNull()

    companion object {
        private const val KEY_CURRENCY = "currency"
        private const val KEY_RATE = "rate"
        private const val KEY_UPDATED = "updated_at"
        private const val DEFAULT_RATE = "5.80"
    }
}
