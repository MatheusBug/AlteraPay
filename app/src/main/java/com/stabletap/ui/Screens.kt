package com.stabletap.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.stabletap.MainActivity
import com.stabletap.StableTapApp
import com.stabletap.data.Direction
import com.stabletap.data.TxEntity
import com.stabletap.data.TxStatus
import com.stabletap.payment.ApduProtocol
import com.stabletap.payment.ChargeHceService
import com.stabletap.payment.ChargeSession
import com.stabletap.payment.NfcPayReader
import com.stabletap.payment.PayResult
import com.stabletap.payment.PaymentRequest
import com.stabletap.wallet.CurrencyMath
import com.stabletap.wallet.DisplayCurrency
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

private val app get() = StableTapApp.instance

private val Bg = Color(0xFF0B0B0B)
private val SurfaceCard = Color(0xFF141414)
private val Elevated = Color(0xFF1C1C1C)
private val BorderSubtle = Color(0xFF242424)
private val DividerLine = Color(0xFF1E1E1E)
private val Neon = Color(0xFF00FF66)
private val NeonLime = Color(0xFF7CFF00)
private val NeonSoft = Color(0x1A00FF66)
private val OnNeon = Color(0xFF0B0B0B)
private val TextPrimary = Color.White
private val TextMuted = Color(0xFF9A9A9A)
private val Warn = Color(0xFFFFB020)
private val Danger = Color(0xFFFF5A5F)

@Composable
fun StableTapNav(activity: MainActivity) {
    val nav = rememberNavController()
    val start = if (app.wallet.hasWallet) "home" else "onboarding"
    NavHost(nav, startDestination = start, modifier = Modifier.fillMaxSize().background(Bg)) {
        composable("onboarding") { OnboardingScreen(activity) { nav.navigate("home") { popUpTo(0) } } }
        composable("home") {
            HomeScreen(
                activity,
                onCharge = { nav.navigate("charge") },
                onPay = { autoQr -> nav.navigate("pay?qr=$autoQr") },
                onHistory = { nav.navigate("history") },
                onResetWallet = { nav.navigate("onboarding") { popUpTo(0) } },
            )
        }
        composable("charge") { ChargeScreen(activity) { nav.popBackStack() } }
        composable("pay?qr={qr}") { back ->
            val autoQr = back.arguments?.getString("qr")?.toBoolean() ?: false
            PayScreen(activity, startWithQr = autoQr) { nav.popBackStack() }
        }
        composable("history") { HistoryScreen { nav.popBackStack() } }
    }
}

@Composable
fun AlteraPayMark(size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val rightArch = Path().apply {
            moveTo(w * 0.48f, h * 0.08f)
            cubicTo(w * 0.58f, h * 0.04f, w * 0.66f, h * 0.12f, w * 0.72f, h * 0.25f)
            lineTo(w * 0.94f, h * 0.84f)
            cubicTo(w * 0.98f, h * 0.94f, w * 0.82f, h * 0.98f, w * 0.76f, h * 0.88f)
            lineTo(w * 0.62f, h * 0.58f)
            cubicTo(w * 0.52f, h * 0.54f, w * 0.40f, h * 0.58f, w * 0.34f, h * 0.66f)
            cubicTo(w * 0.40f, h * 0.48f, w * 0.50f, h * 0.40f, w * 0.58f, h * 0.42f)
            lineTo(w * 0.50f, h * 0.24f)
            cubicTo(w * 0.46f, h * 0.16f, w * 0.42f, h * 0.11f, w * 0.48f, h * 0.08f)
            close()
        }
        drawPath(
            path = rightArch,
            brush = Brush.verticalGradient(listOf(Neon, Color(0xFF00A844))),
        )
        val leftRibbon = Path().apply {
            moveTo(w * 0.46f, h * 0.08f)
            cubicTo(w * 0.56f, h * 0.04f, w * 0.62f, h * 0.14f, w * 0.54f, h * 0.28f)
            lineTo(w * 0.28f, h * 0.86f)
            cubicTo(w * 0.22f, h * 0.96f, w * 0.06f, h * 0.90f, w * 0.12f, h * 0.78f)
            lineTo(w * 0.38f, h * 0.20f)
            cubicTo(w * 0.41f, h * 0.13f, w * 0.43f, h * 0.10f, w * 0.46f, h * 0.08f)
            close()
        }
        drawPath(
            path = leftRibbon,
            brush = Brush.linearGradient(listOf(NeonLime, Neon)),
        )
    }
}

@Composable
fun AlteraPayWordmark(markSize: Dp = 28.dp, fontSize: Int = 20) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AlteraPayMark(markSize)
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = TextPrimary, fontWeight = FontWeight.Bold)) { append("Altera") }
                withStyle(SpanStyle(color = Neon, fontWeight = FontWeight.Bold)) { append("Pay") }
            },
            fontSize = fontSize.sp,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Screen(
    title: String? = null,
    onBack: (() -> Unit)? = null,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        containerColor = Bg,
        topBar = {
            if (title != null || onBack != null) {
                TopAppBar(
                    title = { if (title != null) Text(title, fontWeight = FontWeight.Bold, color = TextPrimary) },
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = TextPrimary)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg),
                )
            }
        },
    ) { pad ->
        val mod = Modifier
            .padding(pad)
            .padding(horizontal = 20.dp)
            .fillMaxSize()
            .let { if (scrollable) it.verticalScroll(rememberScrollState()) else it }
        Column(mod, horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

private fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
private fun short(addr: String) = if (addr.length > 12) addr.take(4) + "…" + addr.takeLast(4) else addr

private fun copyAndOpen(ctx: Context, address: String, url: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("endereço", address))
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

@Composable
private fun CurrencyTogglePill(selected: DisplayCurrency, onSelect: (DisplayCurrency) -> Unit) {
    Surface(
        shape = RoundedCornerShape(99.dp),
        color = Elevated,
        border = BorderStroke(1.dp, BorderSubtle),
    ) {
        Row(Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((cur, label) in listOf(DisplayCurrency.BRL to "BRL", DisplayCurrency.USDC to "USDC")) {
                val active = selected == cur
                Box(
                    Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (active) Neon else Color.Transparent)
                        .clickable { onSelect(cur) }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (active) OnNeon else TextMuted,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Onboarding

@Composable
fun OnboardingScreen(activity: MainActivity, onDone: () -> Unit) {
    var mode by remember { mutableStateOf("menu") }
    var words by remember { mutableStateOf(emptyList<String>()) }
    var importText by remember { mutableStateOf("") }
    var backedUp by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun save(w: List<String>) = scope.launch {
        try {
            if (!activity.authenticate("Proteger carteira")) return@launch
            withContext(Dispatchers.Default) { app.wallet.save(w) }
            onDone()
        } catch (e: Exception) {
            toast(activity, e.message ?: "Erro")
        }
    }

    Screen(
        title = if (mode == "menu") null else if (mode == "create") "Nova carteira" else "Importar carteira",
        onBack = if (mode == "menu") null else { { mode = "menu"; backedUp = false } },
    ) {
        when (mode) {
            "menu" -> {
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .size(96.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(SurfaceCard)
                        .border(1.dp, Color(0x4D00FF66), RoundedCornerShape(28.dp)),
                    contentAlignment = Alignment.Center,
                ) { AlteraPayMark(54.dp) }
                Spacer(Modifier.height(20.dp))
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = TextPrimary, fontWeight = FontWeight.Bold)) { append("Altera") }
                        withStyle(SpanStyle(color = Neon, fontWeight = FontWeight.Bold)) { append("Pay") }
                    },
                    fontSize = 34.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Dinheiro sem fronteiras, com mais liberdade.",
                    color = TextMuted,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, BorderSubtle),
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(Neon))
                        Text("Solana Devnet · Não-custodial", color = TextMuted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { words = app.wallet.newMnemonic(); mode = "create" },
                    Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(27.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = OnNeon),
                ) { Text("Criar carteira", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { mode = "import" },
                    Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(25.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = SurfaceCard, contentColor = TextPrimary),
                ) { Text("Já tenho uma carteira", fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.height(24.dp))
            }
            "create" -> {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Anote estas 12 palavras em papel. Quem tiver esta frase controla o saldo.",
                    color = TextMuted,
                    textAlign = TextAlign.Center,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(16.dp))
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, BorderSubtle),
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        words.chunked(2).forEachIndexed { row, pair ->
                            Row {
                                pair.forEachIndexed { i, w ->
                                    Text(
                                        "${row * 2 + i + 1}. $w",
                                        Modifier.weight(1f),
                                        fontFamily = FontFamily.Monospace,
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().clickable { backedUp = !backedUp },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = backedUp,
                        onCheckedChange = { backedUp = it },
                        colors = CheckboxDefaults.colors(checkedColor = Neon, checkmarkColor = OnNeon),
                    )
                    Text("Anotei em lugar seguro", color = TextPrimary)
                }
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { save(words) },
                    Modifier.fillMaxWidth().height(54.dp),
                    enabled = backedUp,
                    shape = RoundedCornerShape(27.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = OnNeon),
                ) { Text("Continuar", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            }
            "import" -> {
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("12 ou 24 palavras") },
                    minLines = 3,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Neon,
                        unfocusedBorderColor = BorderSubtle,
                        focusedLabelColor = Neon,
                    ),
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = { save(importText.trim().lowercase().split(Regex("\\s+"))) },
                    Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(27.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = OnNeon),
                ) { Text("Importar", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            }
        }
    }
}

// ------------------------------------------------------------------ Home

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    activity: MainActivity,
    onCharge: () -> Unit,
    onPay: (Boolean) -> Unit,
    onHistory: () -> Unit,
    onResetWallet: () -> Unit,
) {
    val address = app.wallet.address!!.toBase58()
    var usdc by remember { mutableStateOf<String?>(null) }
    var sol by remember { mutableStateOf<String?>(null) }
    var hideBalance by remember { mutableStateOf(false) }
    var offlineReady by remember { mutableStateOf(app.nonce.isReady) }
    var busy by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var seedWords by remember { mutableStateOf<List<String>?>(null) }
    var confirmWipe by remember { mutableStateOf(false) }
    val currency by app.fx.currency.collectAsState()
    val rate by app.fx.usdToBrl.collectAsState()
    val txs by app.db.txDao().all().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val fmt = remember { SimpleDateFormat("HH:mm", Locale("pt", "BR")) }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        runCatching {
            val pk = app.wallet.address!!
            usdc = app.rpc.getTokenBalance(pk).toPlainString()
            sol = BigDecimal(app.rpc.getBalanceLamports(pk)).movePointLeft(9).stripTrailingZeros().toPlainString()
            if (app.nonce.nonceAccount != null && app.nonce.cachedNonce == null) app.nonce.refresh()
        }.onFailure { usdc = usdc ?: "—"; sol = sol ?: "—" }
        offlineReady = app.nonce.isReady
    }
    LaunchedEffect(Unit) {
        launch { app.fx.refreshRate() }
        while (true) { refresh(); delay(10_000) }
    }

    Screen {
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlteraPayWordmark(markSize = 28.dp, fontSize = 21)
            Surface(
                onClick = { showMoreSheet = true },
                shape = CircleShape,
                color = SurfaceCard,
                border = BorderStroke(1.dp, BorderSubtle),
            ) {
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.AccountBalanceWallet, "Carteira", tint = TextPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, BorderSubtle),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val usdcDec = usdc?.toBigDecimalOrNull()
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Saldo disponível", color = TextMuted, fontSize = 13.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CurrencyTogglePill(currency) { app.fx.setCurrency(it) }
                        IconButton({ hideBalance = !hideBalance }, Modifier.size(24.dp)) {
                            Icon(
                                if (hideBalance) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                "Ocultar saldo",
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                if (currency == DisplayCurrency.BRL) {
                    Text(
                        when {
                            hideBalance -> "R$ ••••"
                            usdcDec != null -> CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(usdcDec, rate))
                            else -> "R$ …"
                        },
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                    )
                    Text(
                        when {
                            hideBalance -> "•••• USDC"
                            usdcDec != null -> "≈ ${CurrencyMath.formatUsdc(usdcDec)} USDC · 1 USD = ${CurrencyMath.formatRate(rate)}"
                            else -> "1 USD = ${CurrencyMath.formatRate(rate)}"
                        },
                        color = TextMuted,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                } else {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (hideBalance) "••••" else (usdcDec?.let { CurrencyMath.formatUsdc(it) } ?: "$…"),
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                        )
                        Text("USDC", color = Neon, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    Text(
                        when {
                            hideBalance -> "≈ R$ ••••"
                            usdcDec != null -> "≈ ${CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(usdcDec, rate))}"
                            else -> "1 USD = ${CurrencyMath.formatRate(rate)}"
                        },
                        color = TextMuted,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.clickable {
                            (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                .setPrimaryClip(ClipData.newPlainText("endereço", address))
                            toast(activity, "Endereço copiado")
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(short(address), fontFamily = FontFamily.Monospace, color = TextMuted, fontSize = 12.sp)
                        Icon(Icons.Default.ContentCopy, "Copiar", tint = TextMuted, modifier = Modifier.size(13.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(if (offlineReady) Neon else TextMuted))
                        Text(
                            if (offlineReady) "Offline pronto" else "${sol ?: "…"} SOL",
                            color = if (offlineReady) Neon else TextMuted,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickActionButton("Pagar", Icons.Default.Contactless, primary = true, Modifier.weight(1f)) { onPay(false) }
            QuickActionButton("Receber", Icons.AutoMirrored.Filled.CallReceived, primary = false, Modifier.weight(1f), onCharge)
            QuickActionButton("QR", Icons.Default.QrCodeScanner, primary = false, Modifier.weight(1f)) { onPay(true) }
            QuickActionButton("Mais", Icons.Default.MoreHoriz, primary = false, Modifier.weight(1f)) { showMoreSheet = true }
        }

        Spacer(Modifier.height(22.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Movimentações", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text(
                "Ver tudo >",
                color = Neon,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onHistory),
            )
        }
        Spacer(Modifier.height(6.dp))

        val recent = txs.filter { it.direction == Direction.SENT || it.status != TxStatus.PENDING || it.signature != null }.take(3)
        if (recent.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                Text("Nenhuma movimentação ainda", color = TextMuted, fontSize = 13.sp)
            }
        } else {
            recent.forEach { tx ->
                TxRowItem(tx, fmt.format(Date(tx.createdAt)), currency, rate) {
                    tx.signature?.let { sig ->
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://explorer.solana.com/tx/$sig?cluster=devnet")))
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showMoreSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoreSheet = false },
            containerColor = SurfaceCard,
            contentColor = TextPrimary,
        ) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Carteira e Opções", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("1 USDC = ${CurrencyMath.formatRate(rate)} · ${sol ?: "…"} SOL", color = TextMuted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Text(
                        "Atualizar",
                        color = Neon,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            scope.launch {
                                val ok = app.fx.refreshRate()
                                toast(activity, if (ok) "Cotação atualizada" else "Sem internet — usando último cache")
                            }
                        },
                    )
                }

                HorizontalDivider(color = DividerLine)
                Text("Modo offline", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                if (offlineReady) {
                    Text("✅ Pronto: 1 pagamento reserva disponível sem internet.", color = Neon, fontSize = 13.sp)
                } else {
                    Text("Prepara 1 assinatura reserva sem internet (~0,0015 SOL recuperável).", color = TextMuted, fontSize = 12.sp)
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                if (!activity.authenticate("Preparar modo offline")) return@launch
                                busy = true
                                runCatching { app.payments.prepareOffline() }
                                    .onSuccess { toast(activity, "Modo offline pronto") }
                                    .onFailure { toast(activity, "Falhou: ${it.message}") }
                                busy = false
                                refresh()
                            }
                        },
                        Modifier.fillMaxWidth(),
                        enabled = !busy,
                        border = BorderStroke(1.dp, BorderSubtle),
                    ) { Text(if (busy) "Preparando…" else "Preparar modo offline", color = Neon) }
                }

                HorizontalDivider(color = DividerLine)
                Text("Fundos de teste (devnet)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                busy = true
                                val r = withContext(Dispatchers.IO) { runCatching { app.rpc.requestAirdrop(app.wallet.address!!) } }
                                busy = false
                                if (r.isSuccess) {
                                    toast(activity, "1 SOL de teste a caminho")
                                    delay(3000)
                                    refresh()
                                } else {
                                    toast(activity, "Limite atingido, abrindo faucet web")
                                    copyAndOpen(activity, address, "https://faucet.solana.com")
                                }
                            }
                        },
                        Modifier.weight(1f),
                        enabled = !busy,
                        border = BorderStroke(1.dp, BorderSubtle),
                    ) { Text("+ Pegar SOL", color = TextPrimary) }
                    OutlinedButton(
                        onClick = { copyAndOpen(activity, address, "https://faucet.circle.com") },
                        Modifier.weight(1f),
                        border = BorderStroke(1.dp, BorderSubtle),
                    ) { Text("+ Pegar USDC", color = Neon) }
                }

                HorizontalDivider(color = DividerLine)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                if (!activity.authenticate("Ver frase de recuperação")) return@launch
                                runCatching { withContext(Dispatchers.Default) { app.wallet.revealMnemonic() } }
                                    .onSuccess { showMoreSheet = false; seedWords = it }
                                    .onFailure { toast(activity, it.message ?: "Erro ao revelar frase") }
                            }
                        },
                        Modifier.weight(1f),
                        border = BorderStroke(1.dp, BorderSubtle),
                    ) { Text("Ver frase", color = TextPrimary) }
                    TextButton(
                        onClick = { showMoreSheet = false; confirmWipe = true },
                        Modifier.weight(1f),
                    ) { Text("Trocar carteira", color = Danger) }
                }
            }
        }
    }

    seedWords?.let { words ->
        AlertDialog(
            onDismissRequest = { seedWords = null },
            containerColor = SurfaceCard,
            title = { Text("Frase de recuperação", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    words.chunked(2).forEachIndexed { row, pair ->
                        Row {
                            pair.forEachIndexed { i, w ->
                                Text("${row * 2 + i + 1}. $w", Modifier.weight(1f), fontFamily = FontFamily.Monospace, color = TextPrimary)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ seedWords = null }) { Text("Fechar", color = Neon) } },
        )
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            containerColor = SurfaceCard,
            title = { Text("Trocar ou apagar carteira?", color = TextPrimary) },
            text = { Text("Sem a frase de recuperação anotada, o saldo desta carteira não poderá ser recuperado.", color = TextMuted) },
            confirmButton = {
                TextButton({
                    confirmWipe = false
                    app.wallet.wipe()
                    app.nonce.clear()
                    onResetWallet()
                }) { Text("Apagar", color = Danger) }
            },
            dismissButton = { TextButton({ confirmWipe = false }) { Text("Cancelar", color = TextMuted) } },
        )
    }
}

@Composable
private fun QuickActionButton(
    label: String,
    icon: ImageVector,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(74.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (primary) Neon else SurfaceCard,
        border = if (primary) null else BorderStroke(1.dp, BorderSubtle),
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, label, tint = if (primary) OnNeon else TextPrimary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (primary) OnNeon else TextPrimary)
        }
    }
}

@Composable
private fun TxRowItem(
    tx: TxEntity,
    timeLabel: String,
    currency: DisplayCurrency,
    rate: BigDecimal,
    onClick: () -> Unit,
) {
    val sent = tx.direction == Direction.SENT
    val usdcDec = tx.amount.toBigDecimalOrNull() ?: BigDecimal.ZERO
    val formattedValue = if (currency == DisplayCurrency.BRL) {
        CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(usdcDec, rate))
    } else {
        CurrencyMath.formatUsdc(usdcDec)
    }
    val iconColor = when {
        tx.status == TxStatus.FAILED -> Danger
        tx.status == TxStatus.PENDING -> Warn
        sent -> TextMuted
        else -> Neon
    }
    val circleBg = when {
        tx.status == TxStatus.FAILED -> Color(0x1AFF5A5F)
        tx.status == TxStatus.PENDING -> Color(0x1AFFB020)
        sent -> Elevated
        else -> NeonSoft
    }
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = tx.signature != null, onClick = onClick)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(circleBg), contentAlignment = Alignment.Center) {
                Icon(
                    if (sent) Icons.AutoMirrored.Filled.CallMade else Icons.AutoMirrored.Filled.CallReceived,
                    null,
                    tint = iconColor,
                    modifier = Modifier.size(17.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    tx.counterparty?.let { short(it) } ?: if (sent) "Envio" else "Recebimento",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildString {
                        append(timeLabel)
                        if (tx.offline) append(" · offline")
                    },
                    color = TextMuted,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "${if (sent) "-" else "+"}$formattedValue",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = if (!sent && tx.status == TxStatus.CONFIRMED) Neon else TextPrimary,
                )
                Text(
                    when (tx.status) {
                        TxStatus.PENDING -> "Pendente"
                        TxStatus.CONFIRMED -> "Confirmado"
                        TxStatus.FAILED -> "Falhou"
                    },
                    fontSize = 11.sp,
                    color = when (tx.status) {
                        TxStatus.PENDING -> Warn
                        TxStatus.CONFIRMED -> TextMuted
                        TxStatus.FAILED -> Danger
                    },
                )
            }
        }
        HorizontalDivider(color = DividerLine)
    }
}

// ------------------------------------------------------------------ Receber / Cobrar

@Composable
fun ChargeScreen(activity: MainActivity, onBack: () -> Unit) {
    var amountText by remember { mutableStateOf("") }
    var inputCurrency by remember { mutableStateOf(app.fx.currency.value) }
    val rate by app.fx.usdToBrl.collectAsState()
    var request by remember { mutableStateOf<PaymentRequest?>(null) }
    var status by remember { mutableStateOf("") }
    var paid by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        onDispose { ChargeSession.stop(); ChargeSession.onOfflineTx = null; ChargeSession.onRead = null }
    }

    DisposableEffect(request) {
        val adapter = NfcAdapter.getDefaultAdapter(activity)
        val ce = if (request != null && adapter != null) runCatching { CardEmulation.getInstance(adapter) }.getOrNull() else null
        if (ce != null) {
            runCatching { ce.setPreferredService(activity, ComponentName(activity, ChargeHceService::class.java)) }
        }
        onDispose {
            if (ce != null) runCatching { ce.unsetPreferredService(activity) }
        }
    }

    LaunchedEffect(request) {
        val req = request ?: return@LaunchedEffect
        ChargeSession.onRead = { scope.launch { if (!paid) status = "Cobrança lida — aguardando confirmação…" } }
        ChargeSession.onOfflineTx = { raw ->
            scope.launch {
                runCatching { app.payments.acceptOfflineTx(req, raw) }
                    .onSuccess {
                        status = "Pagamento offline recebido — pendente de conexão"
                        scope.launch(Dispatchers.IO) { app.payments.broadcastPending() }
                    }
                    .onFailure { status = "❌ ${it.message}" }
            }
        }
        ChargeSession.start(req)
        val adapter = NfcAdapter.getDefaultAdapter(activity)
        status = when {
            adapter == null -> "Sem NFC neste aparelho — use o QR"
            !adapter.isEnabled -> "Ative o NFC ou peça para escanear o QR"
            else -> "Aguardando aproximação…"
        }
        val sig = app.payments.waitForPayment(req)
        if (sig != null) {
            paid = true
            status = "Pago"
            ChargeSession.stop()
        }
    }

    fun appendKey(k: String) {
        when (k) {
            "⌫" -> if (amountText.isNotEmpty()) amountText = amountText.dropLast(1)
            "." -> if (!amountText.contains(".")) amountText = if (amountText.isEmpty()) "0." else "$amountText."
            else -> {
                val afterDot = amountText.substringAfter(".", "")
                if (!amountText.contains(".") || afterDot.length < 6) {
                    amountText = if (amountText == "0") k else amountText + k
                }
            }
        }
    }

    Screen(title = if (paid) null else "Receber", onBack = if (paid) null else onBack, scrollable = false) {
        val req = request
        if (req == null) {
            val typed = amountText.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
            val convertedUsdc = typed?.let {
                if (inputCurrency == DisplayCurrency.BRL) CurrencyMath.brlToUsdc(it, rate) else it
            }?.takeIf { it.signum() > 0 && it.scale() <= 6 }

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CurrencyTogglePill(inputCurrency) { next ->
                        if (next != inputCurrency) {
                            val current = amountText.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
                            amountText = if (current == null) {
                                ""
                            } else if (next == DisplayCurrency.BRL) {
                                CurrencyMath.usdcToBrl(current, rate).toPlainString()
                            } else {
                                CurrencyMath.brlToUsdc(current, rate).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
                            }
                            inputCurrency = next
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (inputCurrency == DisplayCurrency.BRL) "R$" else "$",
                            fontSize = 30.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextMuted,
                        )
                        Text(
                            amountText.ifEmpty { "0.00" }.let { if (inputCurrency == DisplayCurrency.BRL) it.replace('.', ',') else it },
                            fontSize = 52.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            typed != null && inputCurrency == DisplayCurrency.BRL && convertedUsdc != null ->
                                "≈ ${CurrencyMath.formatUsdc(convertedUsdc)} USDC · 1 USD = ${CurrencyMath.formatRate(rate)}"
                            typed != null && inputCurrency == DisplayCurrency.USDC ->
                                "≈ ${CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(typed, rate))}"
                            inputCurrency == DisplayCurrency.BRL ->
                                "Reais → enviado em USDC (1 USD = ${CurrencyMath.formatRate(rate)})"
                            else -> "USDC · Solana Devnet"
                        },
                        color = Neon,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            val presets = if (inputCurrency == DisplayCurrency.BRL) listOf("10", "25", "50", "100") else listOf("5", "10", "25", "50")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (preset in presets) {
                    val active = amountText == preset
                    Surface(
                        onClick = { amountText = preset },
                        Modifier.weight(1f).height(36.dp),
                        shape = RoundedCornerShape(18.dp),
                        color = if (active) NeonSoft else SurfaceCard,
                        border = BorderStroke(1.dp, if (active) Color(0x4D00FF66) else BorderSubtle),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                "${if (inputCurrency == DisplayCurrency.BRL) "R$ " else "$"}$preset",
                                color = if (active) Neon else TextMuted,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(".", "0", "⌫"))) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (k in row) {
                            Box(
                                Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(16.dp)).clickable { appendKey(k) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (k == "." && inputCurrency == DisplayCurrency.BRL) "," else k,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            Button(
                onClick = {
                    if (convertedUsdc == null) { toast(activity, "Digite um valor válido"); return@Button }
                    scope.launch { request = app.payments.newCharge(convertedUsdc) }
                },
                Modifier.fillMaxWidth().height(54.dp),
                enabled = convertedUsdc != null,
                shape = RoundedCornerShape(27.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = OnNeon),
            ) {
                val btnLabel = when {
                    typed == null || convertedUsdc == null -> "Gerar cobrança"
                    inputCurrency == DisplayCurrency.BRL -> "Cobrar ${CurrencyMath.formatBrl(typed)}"
                    else -> "Cobrar ${CurrencyMath.formatUsdc(convertedUsdc)}"
                }
                Text(btnLabel, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.height(20.dp))
        } else if (paid) {
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(88.dp).clip(CircleShape).background(NeonSoft).border(2.dp, Color(0x4D00FF66), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Check, null, tint = Neon, modifier = Modifier.size(44.dp)) }
            Spacer(Modifier.height(16.dp))
            Text("Pago", color = Neon, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                if (inputCurrency == DisplayCurrency.BRL) CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(req.amount, rate))
                else "${CurrencyMath.formatUsdc(req.amount)} USDC",
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Text(
                if (inputCurrency == DisplayCurrency.BRL) "${CurrencyMath.formatUsdc(req.amount)} USDC recebidos"
                else "≈ ${CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(req.amount, rate))}",
                color = Neon,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
            )
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onBack,
                Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(27.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = OnNeon),
            ) { Text("Concluir", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            Spacer(Modifier.height(24.dp))
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                if (inputCurrency == DisplayCurrency.BRL) CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(req.amount, rate))
                else "${CurrencyMath.formatUsdc(req.amount)} USDC",
                fontSize = 38.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Text(
                if (inputCurrency == DisplayCurrency.BRL) "${CurrencyMath.formatUsdc(req.amount)} USDC"
                else "≈ ${CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(req.amount, rate))}",
                color = Neon,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(NeonSoft).border(1.dp, Color(0x4D00FF66), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Contactless, null, tint = Neon, modifier = Modifier.size(34.dp)) }
            Spacer(Modifier.height(10.dp))
            Text("Encoste o celular para pagar", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Spacer(Modifier.height(16.dp))
            Surface(shape = RoundedCornerShape(22.dp), color = Color.White) {
                Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val qr = remember(req) { qrBitmap(req.toUri()) }
                    Image(qr.asImageBitmap(), "QR da cobrança", Modifier.size(190.dp))
                    Spacer(Modifier.height(6.dp))
                    Text("ou escaneie o QR", color = Color(0xFF475569), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            Surface(shape = RoundedCornerShape(99.dp), color = SurfaceCard, border = BorderStroke(1.dp, BorderSubtle)) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Neon))
                    Text(status, color = TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Cancelar", color = TextMuted, fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun qrBitmap(text: String, size: Int = 512): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
    for (x in 0 until size) for (y in 0 until size) bmp.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    return bmp
}

// ------------------------------------------------------------------ Pagar

private enum class PayStep { WAITING, CONFIRM, SENDING, DELIVER, DONE, ERROR }

@Composable
fun PayScreen(activity: MainActivity, startWithQr: Boolean = false, onBack: () -> Unit) {
    var step by remember { mutableStateOf(PayStep.WAITING) }
    var request by remember { mutableStateOf<PaymentRequest?>(null) }
    var message by remember { mutableStateOf("") }
    var myUsdc by remember { mutableStateOf<BigDecimal?>(null) }
    val currency by app.fx.currency.collectAsState()
    val rate by app.fx.usdToBrl.collectAsState()
    val pendingDelivery = remember { AtomicReference<ByteArray?>(null) }
    val scope = rememberCoroutineScope()
    val reader = remember { NfcPayReader(activity) }

    LaunchedEffect(step) {
        if (step == PayStep.CONFIRM) {
            launch { app.fx.refreshRate() }
            withContext(Dispatchers.IO) {
                runCatching { app.wallet.address?.let { app.rpc.getTokenBalance(it) } }.getOrNull()?.let { myUsdc = it }
            }
        }
    }

    fun onRequest(uri: String) {
        runCatching { PaymentRequest.parse(uri) }
            .onSuccess { if (step == PayStep.WAITING) { request = it; message = ""; step = PayStep.CONFIRM } }
            .onFailure { message = "Cobrança inválida: ${it.message}" }
    }

    val nfcActive = step == PayStep.WAITING || step == PayStep.DELIVER
    DisposableEffect(nfcActive) {
        if (nfcActive && reader.isAvailable) reader.enable(
            onTag = { transceive ->
                val delivery = pendingDelivery.get()
                if (delivery != null) {
                    ApduProtocol.writeAll(transceive, ApduProtocol.INS_PUT_TX, delivery)
                    pendingDelivery.set(null)
                    activity.runOnUiThread { step = PayStep.DONE; message = "Entregue! Será confirmado quando houver conexão." }
                } else {
                    val uri = String(ApduProtocol.readAll(transceive, ApduProtocol.INS_GET_REQUEST))
                    activity.runOnUiThread { onRequest(uri) }
                }
            },
            onError = { e -> activity.runOnUiThread { message = e } },
        )
        onDispose { reader.disable() }
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { onRequest(it) } }
    LaunchedEffect(startWithQr) {
        if (startWithQr && step == PayStep.WAITING) {
            scanner.launch(ScanOptions().setPrompt("Escaneie o QR da cobrança").setBeepEnabled(false).setOrientationLocked(true))
        }
    }

    fun confirm() = scope.launch {
        val req = request ?: return@launch
        val authTitle = if (currency == DisplayCurrency.BRL) {
            "Pagar ${CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(req.amount, rate))}"
        } else {
            "Pagar ${CurrencyMath.formatUsdc(req.amount)} USDC"
        }
        if (!activity.authenticate(authTitle, "${CurrencyMath.formatUsdc(req.amount)} USDC para ${short(req.recipient.toBase58())}")) return@launch
        step = PayStep.SENDING; message = "Confirmando na blockchain…"
        try {
            when (val r = app.payments.pay(req)) {
                is PayResult.Online -> {
                    when (app.payments.waitForSignature(req.reference.toBase58(), r.signature)) {
                        true -> { step = PayStep.DONE; message = "Pago" }
                        false -> { step = PayStep.ERROR; message = "A transação falhou (saldo de USDC ou SOL insuficiente?)" }
                        null -> { step = PayStep.DONE; message = "Enviado, aguardando confirmação" }
                    }
                }
                is PayResult.Offline -> {
                    pendingDelivery.set(r.rawTx)
                    step = PayStep.DELIVER
                    message = "Assinado offline.\nEncoste os celulares de novo para entregar."
                }
            }
        } catch (e: Exception) {
            step = PayStep.ERROR
            message = e.message ?: "Erro"
        }
    }

    Screen(title = if (step == PayStep.DONE) null else "Pagar", onBack = if (step == PayStep.DONE) null else onBack, scrollable = false) {
        when (step) {
            PayStep.WAITING -> {
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(104.dp).clip(CircleShape).background(NeonSoft).border(1.dp, Color(0x4D00FF66), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Contactless, null, Modifier.size(52.dp), tint = Neon) }
                Spacer(Modifier.height(20.dp))
                Text(
                    when {
                        !reader.isAvailable -> "Este aparelho não tem NFC — use o QR"
                        !reader.isEnabled -> "Ative o NFC nas configurações"
                        else -> "Aproxime do celular que está cobrando"
                    },
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    color = TextPrimary,
                )
                if (message.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(message, color = Warn, textAlign = TextAlign.Center, fontSize = 13.sp)
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = { scanner.launch(ScanOptions().setPrompt("Escaneie o QR da cobrança").setBeepEnabled(false).setOrientationLocked(true)) },
                    Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(26.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = SurfaceCard, contentColor = TextPrimary),
                ) {
                    Icon(Icons.Default.QrCodeScanner, null, tint = Neon)
                    Spacer(Modifier.width(8.dp))
                    Text("Escanear QR", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(24.dp))
            }
            PayStep.CONFIRM, PayStep.SENDING -> {
                val req = request!!
                Spacer(Modifier.weight(1f))
                CurrencyTogglePill(currency) { app.fx.setCurrency(it) }
                Spacer(Modifier.height(14.dp))
                Text("Você vai pagar", color = TextMuted, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                if (currency == DisplayCurrency.BRL) {
                    Text(
                        CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(req.amount, rate)),
                        fontSize = 46.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                    )
                    Text(
                        "${CurrencyMath.formatUsdc(req.amount)} USDC",
                        color = Neon,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                } else {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(CurrencyMath.formatUsdc(req.amount), fontSize = 48.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text("USDC", color = Neon, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    Text(
                        "≈ ${CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(req.amount, rate))}",
                        color = TextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Surface(shape = RoundedCornerShape(99.dp), color = SurfaceCard, border = BorderStroke(1.dp, BorderSubtle)) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AccountBalanceWallet, null, tint = Neon, modifier = Modifier.size(14.dp))
                        Text("Para ${short(req.recipient.toBase58())}", fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = TextPrimary)
                    }
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, BorderSubtle),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val balText = myUsdc?.let { bal ->
                            if (currency == DisplayCurrency.BRL) CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(bal, rate))
                            else "${CurrencyMath.formatUsdc(bal)} USDC"
                        } ?: "…"
                        val enough = myUsdc?.let { it >= req.amount } ?: true
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Seu saldo (${currency.name})", color = TextMuted, fontSize = 13.sp)
                            Text(balText, color = if (enough) Neon else Danger, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Cotação", color = TextMuted, fontSize = 13.sp)
                            Text("1 USDC = ${CurrencyMath.formatRate(rate)}", color = TextPrimary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Rede", color = TextMuted, fontSize = 13.sp)
                            Text("Solana Devnet · ~$0.0001", color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                if (step == PayStep.CONFIRM) {
                    Button(
                        onClick = { confirm() },
                        Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(27.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = OnNeon),
                    ) {
                        Icon(Icons.Default.Fingerprint, null, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Confirmar com biometria", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    TextButton({ request = null; step = PayStep.WAITING }) { Text("Cancelar", color = TextMuted) }
                } else {
                    CircularProgressIndicator(color = Neon)
                    Spacer(Modifier.height(10.dp))
                    Text(message, color = TextMuted, fontSize = 14.sp)
                }
                Spacer(Modifier.height(16.dp))
            }
            PayStep.DELIVER -> {
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(104.dp).clip(CircleShape).background(Color(0x1AFFB020)).border(1.dp, Color(0x4DFFB020), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Contactless, null, Modifier.size(52.dp), tint = Warn) }
                Spacer(Modifier.height(20.dp))
                Text(message, textAlign = TextAlign.Center, fontSize = 17.sp, color = TextPrimary)
                Spacer(Modifier.weight(1f))
            }
            PayStep.DONE -> {
                val req = request
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(88.dp).clip(CircleShape).background(NeonSoft).border(2.dp, Color(0x4D00FF66), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Check, null, Modifier.size(44.dp), tint = Neon) }
                Spacer(Modifier.height(16.dp))
                Text(message, color = Neon, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                if (req != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (currency == DisplayCurrency.BRL) CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(req.amount, rate))
                        else "${CurrencyMath.formatUsdc(req.amount)} USDC",
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                    )
                    Text(
                        if (currency == DisplayCurrency.BRL) "${CurrencyMath.formatUsdc(req.amount)} USDC"
                        else "≈ ${CurrencyMath.formatBrl(CurrencyMath.usdcToBrl(req.amount, rate))}",
                        color = Neon,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(20.dp))
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = SurfaceCard, border = BorderStroke(1.dp, BorderSubtle)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Destinatário", color = TextMuted, fontSize = 13.sp)
                                Text(short(req.recipient.toBase58()), color = TextPrimary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Rede", color = TextMuted, fontSize = 13.sp)
                                Text("Solana Devnet", color = Neon, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = onBack,
                    Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(27.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Neon, contentColor = OnNeon),
                ) { Text("Concluir", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                Spacer(Modifier.height(24.dp))
            }
            PayStep.ERROR -> {
                Spacer(Modifier.weight(1f))
                Icon(Icons.Default.Error, null, Modifier.size(88.dp), tint = Danger)
                Spacer(Modifier.height(16.dp))
                Text(message, textAlign = TextAlign.Center, fontSize = 16.sp, color = TextPrimary)
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = onBack,
                    Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(27.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SurfaceCard, contentColor = TextPrimary),
                ) { Text("Voltar", fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ------------------------------------------------------------------ Histórico

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val txs by app.db.txDao().all().collectAsState(initial = emptyList())
    val currency by app.fx.currency.collectAsState()
    val rate by app.fx.usdToBrl.collectAsState()
    var filter by remember { mutableStateOf("ALL") }
    val fmt = remember { SimpleDateFormat("dd/MM · HH:mm", Locale("pt", "BR")) }

    val visible = txs.filter { it.direction == Direction.SENT || it.status != TxStatus.PENDING || it.signature != null }
        .filter {
            when (filter) {
                "RECEIVED" -> it.direction == Direction.RECEIVED
                "SENT" -> it.direction == Direction.SENT
                else -> true
            }
        }

    Screen("Histórico", onBack) {
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((key, label) in listOf("ALL" to "Todas", "RECEIVED" to "Recebidas", "SENT" to "Enviadas")) {
                    val active = filter == key
                    Surface(
                        onClick = { filter = key },
                        shape = RoundedCornerShape(99.dp),
                        color = if (active) Neon else SurfaceCard,
                        border = BorderStroke(1.dp, if (active) Neon else BorderSubtle),
                    ) {
                        Text(
                            label,
                            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) OnNeon else TextMuted,
                        )
                    }
                }
            }
            CurrencyTogglePill(currency) { app.fx.setCurrency(it) }
        }
        Spacer(Modifier.height(12.dp))
        if (visible.isEmpty()) {
            Text("Nenhuma movimentação ainda", color = TextMuted, modifier = Modifier.padding(32.dp))
        } else {
            visible.forEach { tx ->
                TxRowItem(tx, fmt.format(Date(tx.createdAt)), currency, rate) {
                    tx.signature?.let { sig ->
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://explorer.solana.com/tx/$sig?cluster=devnet")))
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
