# AlteraPay

**Dinheiro sem fronteiras, com mais liberdade.**

Aplicativo Android open source para **pagamentos P2P em USDC por aproximação (NFC)** e **QR Code** na rede **Solana Devnet**, com visualização e cobrança em **BRL** e **USDC**. Qualquer celular funciona ao mesmo tempo como carteira e "maquininha", sem intermediários ou bandeiras de cartão.

> [!IMPORTANT]
> Este projeto é um **protótipo funcional na Solana Devnet** (rede de testes, sem dinheiro real) usando o mint de teste de USDC da Circle (`4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU`). Não deve ser usado na mainnet com fundos reais sem auditoria de segurança, validações adicionais on-chain e adequação regulatória.

---

## Funcionalidades implementadas

- **Carteira não-custodial**: geração e importação de frase de recuperação BIP39 (12 ou 24 palavras) com derivação SLIP-0010 (`m/44'/501'/0'/0'`) em Ed25519, compatível com Phantom e Solflare.
- **Proteção por Keystore e biometria**: frase cifrada com AES-256-GCM no Android Keystore, exigindo biometria ou PIN/credencial do aparelho para criar, revelar ou assinar pagamentos.
- **Saldo, cobrança e pagamento em BRL e USDC**: alternância instantânea (`BRL | USDC`) com cotação USD/BRL em tempo real (e cache local para funcionar offline), ocultação de saldo na Home e cálculo automático do valor exato em USDC on-chain.
- **Cobrar e Pagar por NFC (HCE ↔ Reader Mode)**:
  - O celular que cobra emula um cartão ISO-DEP via `HostApduService` (`ChargeHceService`).
  - O celular que paga entra em `Reader Mode` (`NfcPayReader`), lê a cobrança via comandos APDU paginados, exibe valor (em BRL/USDC) e saldo atual do pagador, e solicita confirmação biométrica.
- **Fallback automático para QR Code (Solana Pay)**: a mesma URI Solana Pay usada no NFC é exibida como QR code na tela **Receber** e pode ser lida pela câmera na tela **Pagar**.
- **Modo offline com Durable Nonce**: permite preparar uma *durable nonce account* na Solana e assinar 1 pagamento sem internet, entregando a transação assinada ao recebedor em uma segunda aproximação NFC (`INS_PUT_TX`) para transmissão imediata ou automática em segundo plano via `WorkManager`.
- **Histórico com filtros**: persistido localmente em Room (`stabletap.db`) com filtros (`Todas`, `Recebidas`, `Enviadas`), status (`Pendente`, `Confirmado`, `Falhou`) e link direto para o Solana Explorer (devnet).

---

## Stack e requisitos

| Item | Versão / Detalhe |
|---|---|
| Linguagem | Kotlin `2.0.21` |
| Android Gradle Plugin | `8.7.3` |
| Gradle | `8.10.2` (Wrapper incluído) |
| SDK | `minSdk 26` (Android 8.0), `compileSdk 35`, `targetSdk 35` |
| JDK | Java `17` |
| UI | Jetpack Compose (BOM `2024.12.01`), Material 3, Navigation Compose `2.8.5` |
| Persistência e Background | Room `2.6.1` (KSP `2.0.21-1.0.28`), WorkManager `2.10.0` |
| Segurança | `androidx.biometric:1.1.0`, Android Keystore (AES-256-GCM) |
| Cripto / Rede / QR | BouncyCastle `bcprov-jdk18on:1.79`, OkHttp `4.12.0`, `org.json:20240303`, ZXing `core:3.5.3` + `zxing-android-embedded:4.3.0` |
| Testes | JUnit `4.13.2` |

---

## Estrutura do projeto

```text
alterapay/
├── .github/workflows/android-ci.yml   # CI (testes unitários + build APK)
├── build.gradle.kts / settings.gradle.kts / gradle.properties
├── design/stabletap.pen               # Design system e telas UI (Pen)
├── docs/
│   ├── ARQUITETURA.md                 # Arquitetura, módulos, transações, FX e Room
│   ├── PROTOCOLO_NFC.md               # Fluxo APDU, HCE, Reader Mode e URI Solana Pay
│   └── SEGURANCA_E_LIMITACOES.md      # Modelo de segurança, riscos e roadmap
├── LICENSE                            # Apache License 2.0
├── CONTRIBUTING.md                    # Guia para contribuidores
├── SECURITY.md                        # Política de segurança
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── assets/bip39_english.txt
        │   ├── res/xml/apdu_service.xml
        │   └── java/com/stabletap/
        │       ├── StableTapApp.kt         # Inicialização de RPC, carteira, nonce, DB, pagamentos e FX
        │       ├── MainActivity.kt         # Tema AlteraPay (#00FF66 / #0B0B0B) e BiometricPrompt
        │       ├── solana/                 # Base58, PublicKey/PDA/ATA, BIP39/SLIP-0010, Tx e JSON-RPC
        │       ├── wallet/                 # KeyStoreManager, WalletRepository, NonceManager, ExchangeRateRepository
        │       ├── payment/                # Solana Pay, APDU, HCE, Reader Mode, PaymentService
        │       ├── data/                   # Entidade Room, TxDao e AppDatabase
        │       └── ui/                     # Screens.kt (Onboarding, Home, Receber, Pagar, Histórico)
        └── test/java/com/stabletap/
            ├── CoreTest.kt                 # Testes unitários offline (13 testes)
            └── DevnetSmokeTest.kt          # Teste ao vivo contra a Solana devnet
```

---

## Build, testes e instalação

### Pré-requisitos
- **JDK 17** configurado em `JAVA_HOME`.
- **Android SDK** com `platform-tools`, `platforms;android-35` e `build-tools;35.0.0`.

### Clonar e testar

```bash
git clone https://github.com/MatheusBug/AlteraPay.git
cd AlteraPay

# Testes unitários offline
./gradlew testDebugUnitTest --console=plain

# Testes unitários + verificação ao vivo na Solana devnet + APK
./gradlew testDebugUnitTest -DrunDevnet=true assembleDebug --console=plain
```

No Windows (PowerShell):

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --console=plain
```

O APK de debug é gerado em:
`app/build/outputs/apk/debug/app-debug.apk`

### Instalar em um celular Android via ADB
1. No celular, ative **Opções do desenvolvedor → Depuração USB** e conecte o cabo ao PC.
2. Execute:
   ```bash
   adb devices
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
Também é possível abrir a pasta do projeto diretamente no **Android Studio** e clicar em **Run ▶**.

---

## Guia rápido de uso e testes manuais

1. **Onboarding**: abra o app em cada celular e toque em **Criar carteira** (anote as 12 palavras) ou **Já tenho uma carteira**.
2. **Fundos de teste**:
   - Na tela inicial, toque em **Mais** (ou no ícone de carteira no topo) → **+ Pegar SOL** (necessário para taxas de rede e criação da conta de nonce offline).
   - No mesmo menu, toque em **+ Pegar USDC** para copiar seu endereço e abrir `https://faucet.circle.com` (selecione **Solana Devnet**).
3. **Pagamento online (NFC ou QR)**:
   - Celular **A**: toque em **Receber**, alterne entre **BRL** e **USDC**, informe o valor e gere a cobrança.
   - Celular **B**: toque em **Pagar** (ou **QR**), encoste a traseira no celular **A** ou escaneie o QR, confira o valor e seu saldo em **BRL** ou **USDC**, e confirme com biometria/PIN.
4. **Pagamento offline**:
   - Com internet no celular **B**, abra **Mais → Preparar modo offline** até aparecer `✅ Pronto`.
   - Ative o **Modo Avião** no celular **B**, leia a cobrança do celular **A**, confirme com biometria/PIN e encoste os celulares **novamente** para entregar a transação assinada ao recebedor.

---

## Documentação e Comunidade

- [Arquitetura do sistema](docs/ARQUITETURA.md)
- [Protocolo NFC e Solana Pay](docs/PROTOCOLO_NFC.md)
- [Segurança e limitações](docs/SEGURANCA_E_LIMITACOES.md)
- [Guia de contribuição](CONTRIBUTING.md)
- [Política de segurança](SECURITY.md)

## Licença

Distribuído sob a licença **Apache 2.0**. Veja [LICENSE](LICENSE) para mais detalhes.
