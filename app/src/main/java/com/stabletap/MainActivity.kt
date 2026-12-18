package com.stabletap

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import com.stabletap.ui.StableTapNav
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF00FF66),
                    onPrimary = Color(0xFF0B0B0B),
                    secondary = Color(0xFF7CFF00),
                    onSecondary = Color(0xFF0B0B0B),
                    background = Color(0xFF0B0B0B),
                    onBackground = Color.White,
                    surface = Color(0xFF141414),
                    onSurface = Color.White,
                )
            ) {
                StableTapNav(this)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        StableTapApp.instance.payments.scheduleBroadcast()
    }

    /** Pede biometria/PIN. Retorna true se autenticado (ou se o aparelho não tem bloqueio de tela). */
    suspend fun authenticate(title: String, subtitle: String? = null): Boolean {
        if (!StableTapApp.instance.wallet.isAuthProtected && StableTapApp.instance.wallet.hasWallet) return true
        val authenticators = if (android.os.Build.VERSION.SDK_INT >= 30) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
        if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) return true
        return suspendCancellableCoroutine { cont ->
            val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { if (cont.isActive) cont.resume(true) }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { if (cont.isActive) cont.resume(false) }
            })
            try {
                prompt.authenticate(
                    BiometricPrompt.PromptInfo.Builder()
                        .setTitle(title)
                        .apply { subtitle?.let { setSubtitle(it) } }
                        .setAllowedAuthenticators(authenticators)
                        .build()
                )
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(!StableTapApp.instance.wallet.isAuthProtected)
            }
        }
    }
}
