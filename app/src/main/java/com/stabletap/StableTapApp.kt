package com.stabletap

import android.app.Application
import com.stabletap.data.AppDatabase
import com.stabletap.payment.PaymentService
import com.stabletap.solana.SolanaRpc
import com.stabletap.wallet.ExchangeRateRepository
import com.stabletap.wallet.NonceManager
import com.stabletap.wallet.WalletRepository

class StableTapApp : Application() {
    lateinit var rpc: SolanaRpc
    lateinit var wallet: WalletRepository
    lateinit var nonce: NonceManager
    lateinit var db: AppDatabase
    lateinit var payments: PaymentService
    lateinit var fx: ExchangeRateRepository

    override fun onCreate() {
        super.onCreate()
        instance = this
        rpc = SolanaRpc()
        wallet = WalletRepository(this)
        nonce = NonceManager(this, rpc)
        db = AppDatabase.create(this)
        payments = PaymentService(this, rpc, wallet, nonce, db.txDao())
        fx = ExchangeRateRepository(this)
    }

    companion object {
        lateinit var instance: StableTapApp
            private set
    }
}
