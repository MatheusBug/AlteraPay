# Arquitetura — AlteraPay

Este documento descreve a organização interna do aplicativo **AlteraPay**, suas camadas, responsabilidades de cada arquivo, formato das transações Solana, conversão cambial e persistência local.

> **Nota sobre pacotes:** o código-fonte mantém o namespace Android `com.stabletap` (e `StableTapApp` / `StableTapNav`) por compatibilidade com a base inicial do projeto, exibindo a marca **AlteraPay** ao usuário.

---

## Visão geral

O aplicativo foi construído em **Kotlin nativo** com **Jetpack Compose**, sem dependências externas de SDKs pesados da Solana: toda a camada criptográfica (BIP39, SLIP-0010, Ed25519), derivação de PDAs/ATAs, serialização de transações e cliente JSON-RPC foi implementada diretamente sobre **BouncyCastle** e **OkHttp**.

```mermaid
flowchart LR
    subgraph Recebedor["Celular Recebedor"]
        UI_R["ChargeScreen (Compose)"] --> CS["ChargeSession"]
        HCE["ChargeHceService (HCE)"] <--> CS
        UI_R --> PS_R["PaymentService"]
    end

    subgraph Pagador["Celular Pagador"]
        UI_P["PayScreen (Compose)"] --> NFC_P["NfcPayReader (Reader Mode)"]
        UI_P --> PS_P["PaymentService"]
        PS_P --> PB["PaymentBuilder"]
        PS_P --> WR["WalletRepository / KeyStoreManager"]
        PS_P --> NM["NonceManager"]
    end

    HCE <-- "APDU (ISO-DEP): GET_REQUEST / PUT_TX" --> NFC_P

    PS_P -- "Online: sendTransaction" --> RPC[("Solana devnet JSON-RPC")]
    PS_R -- "waitForPayment / broadcastPending" --> RPC

    PS_R --> DB[("Room: AppDatabase / TxDao")]
    PS_P --> DB
    BW["BroadcastWorker (WorkManager)"] --> PS_R
```

---

## Camadas e módulos

### 1. Aplicação e Entrada (`com.stabletap`)

| Arquivo | Responsabilidade |
|---|---|
| `StableTapApp.kt` | Classe `Application` (`StableTapApp.instance`). Instancia o grafo principal de dependências: `SolanaRpc`, `WalletRepository`, `NonceManager`, `AppDatabase`, `PaymentService` e `ExchangeRateRepository`. |
| `MainActivity.kt` | `AppCompatActivity` única que aplica o tema **AlteraPay** (`#00FF66` / `#0B0B0B`), hospeda o `StableTapNav`, agenda o `BroadcastWorker` em `onResume()` e implementa `authenticate(title, subtitle)` com `BiometricPrompt` (`BIOMETRIC_STRONG \| DEVICE_CREDENTIAL` no Android 11+/API 30+, `BIOMETRIC_WEAK \| DEVICE_CREDENTIAL` no Android 8–10/API 26–29, com `try/catch` defensivo). |

---

### 2. Camada Solana (`com.stabletap.solana`)

| Arquivo | Responsabilidade |
|---|---|
| `Base58.kt` | Codificação e decodificação Base58 preservando zeros à esquerda (`1`). |
| `PublicKey.kt` | Representa chaves públicas de 32 bytes, endereços de programas (`SYSTEM_PROGRAM`, `TOKEN_PROGRAM`, `ASSOCIATED_TOKEN_PROGRAM`, `SYSVAR_RECENT_BLOCKHASHES`, `SYSVAR_RENT`) e o mint `USDC_DEVNET_MINT` (`4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU`, 6 casas decimais). Implementa `isOnCurve` via `Ed25519.validatePublicKeyPartial`, `createProgramAddress`, `findProgramAddress` e `associatedTokenAddress`. |
| `Keys.kt` | `Keypair` (geração, assinatura e verificação Ed25519 via BouncyCastle) e `Mnemonic` (BIP39 usando `assets/bip39_english.txt`, validação de checksum, PBKDF2-HMAC-SHA512 e derivação hardened SLIP-0010 no caminho `m/44'/501'/0'/0'`). |
| `Transaction.kt` | `AccountMeta`, `Instruction`, `Message` (ordenação canônica de contas: *fee payer*, signatários graváveis, signatários somente leitura, não signatários graváveis, não signatários somente leitura; codificação *shortVec*) e `Transaction` (`sign`, `serialize`, `signatureOf` e `verify`). Contém também `Instructions` (`transferChecked`, `transferCheckedData`, `createAssociatedTokenAccountIdempotent`, `createAccount`, `initializeNonce`, `advanceNonce`). |
| `SolanaRpc.kt` | Cliente JSON-RPC síncrono (deve ser chamado em `Dispatchers.IO`) apontando para `https://api.devnet.solana.com` com commitment `confirmed`: `getLatestBlockhash`, `getBalanceLamports`, `getTokenBalance`, `accountExists`, `getMinimumBalanceForRentExemption`, `sendTransaction`, `getSignatureStatus`, `getSignaturesForAddress`, `requestAirdrop` e `getNonceValue` (leitura dos bytes `40..72` da conta de nonce). |

---

### 3. Camada Carteira (`com.stabletap.wallet`)

| Arquivo | Responsabilidade |
|---|---|
| `KeyStoreManager.kt` | Cria e gerencia a chave AES-256-GCM (`stabletap_seed_key`) no `AndroidKeyStore`, exigindo autenticação do usuário nos últimos `30` segundos (`AUTH_SECONDS = 30`). Cifra o mnemônico e persiste `seed_enc`, `seed_iv` e `auth_protected` em `SharedPreferences` (`stabletap_secure`). Se o aparelho não possuir bloqueio de tela, cria uma chave sem `setUserAuthenticationRequired` e registra `isAuthProtected = false`. |
| `WalletRepository.kt` | Lê `bip39_english.txt`, valida/salva/revela/apaga a frase mnemônica via `KeyStoreManager` e guarda o endereço público em `SharedPreferences` (`stabletap_wallet`). |
| `NonceManager.kt` | Cria uma *durable nonce account* de `80` bytes na Solana (`create`), consulta e armazena em cache (`stabletap_nonce`) o valor atual do nonce (`refresh`) e invalida o cache após assinatura offline (`markUsed`) até nova sincronização online. |
| `ExchangeRateRepository.kt` | Gerencia a preferência de moeda (`DisplayCurrency.BRL` ou `USDC`), busca a cotação USD/BRL (`economia.awesomeapi.com.br` com fallback para `open.er-api.com`), mantém cache local em `SharedPreferences` (`alterapay_fx`) e expõe `CurrencyMath` (`usdcToBrl`, `brlToUsdc`, `formatBrl`, `formatUsdc`, `formatRate`). |

---

### 4. Camada de Pagamentos (`com.stabletap.payment`)

| Arquivo | Responsabilidade |
|---|---|
| `PaymentRequest.kt` | Modelo de cobrança Solana Pay (`recipient`, `amount`, `reference`, `splToken`, `label`, `message`), serialização `toUri()`, conversão `amountBaseUnits()` (6 casas para USDC) e `parse(uri)` com validação de casas decimais. |
| `PaymentBuilder.kt` | Monta transações de pagamento USDC: online (`build`) ou offline com durable nonce (`buildWithNonce`). |
| `ApduProtocol.kt` | Constantes e helpers ISO 7816-4 (`AID`, `CLA`, `INS_*`, status words, paginação/fragmentação em chunks de `240` bytes, `readAll` e `writeAll`). |
| `ChargeSession.kt` | Singleton em memória que mantém a URI da cobrança ativa, acumula chunks de `INS_PUT_TX` (`incoming`) com `resetIncoming()` e expõe callbacks `onRead`, `onOfflineTx` e `onAck`. |
| `ChargeHceService.kt` | `HostApduService` que delega `processCommandApdu` para `ChargeSession.process` e limpa buffers parciais em `onDeactivated`. |
| `NfcPayReader.kt` | Encapsula `NfcAdapter.enableReaderMode` (`NFC_A` \| `NFC_B` \| `SKIP_NDEF_CHECK`), abre `IsoDep` (timeout 3000 ms) e envia `SELECT AID` antes de entregar `transceive` ao fluxo da UI. |
| `PaymentService.kt` | Orquestra cobrança (`newCharge`, `waitForPayment`, `acceptOfflineTx`), pagamento (`pay`, `waitForSignature`), preparação offline (`prepareOffline`) e sincronização (`broadcastPending`, `scheduleBroadcast`, `BroadcastWorker`). |

---

### 5. Estrutura das transações Solana construídas

#### Pagamento online (`PaymentBuilder.build`)
- `recentBlockhash`: obtido via `getLatestBlockhash()` (~60–90 s de validade).
- Instruções:
  1. `CreateAssociatedTokenAccountIdempotent`: garante que a ATA USDC do recebedor exista (idempotente se já criada).
  2. `TransferChecked`: transfere `amountBaseUnits` com `decimals = 6` da ATA do pagador para a ATA do recebedor, incluindo `req.reference` como conta adicional *readonly* para rastreio via `getSignaturesForAddress`.

#### Pagamento offline (`PaymentBuilder.buildWithNonce`)
- `recentBlockhash`: valor em cache da *durable nonce account* do pagador (não expira por tempo; só é invalidado quando o nonce avança on-chain).
- Instruções:
  1. `SystemProgram.AdvanceNonceAccount` (**obrigatoriamente a primeira instrução** da mensagem).
  2. `CreateAssociatedTokenAccountIdempotent`.
  3. `TransferChecked` com `req.reference`.

---

### 6. Persistência e sincronização (`com.stabletap.data`)

O banco `stabletap.db` (Room, versão 1) possui a tabela `transactions` (`TxEntity`):

| Campo | Tipo | Descrição |
|---|---|---|
| `reference` (PK) | `String` | Chave pública Base58 única da cobrança |
| `direction` | `Direction` | `SENT` ou `RECEIVED` |
| `amount` | `String` | Valor legível em USDC (ex.: `"12.5"`) |
| `counterparty` | `String?` | Endereço do destinatário (quando enviado) |
| `signature` | `String?` | Assinatura principal Base58 da transação |
| `status` | `TxStatus` | `PENDING`, `CONFIRMED` ou `FAILED` |
| `offline` | `Boolean` | Indica se foi assinada offline |
| `rawTx` | `String?` | Transação serializada em Base64 aguardando transmissão |
| `createdAt` | `Long` | Timestamp em ms |

#### Sincronização automática (`BroadcastWorker`)
- Sempre que uma transação offline é criada (`pay`) ou recebida (`acceptOfflineTx`), ou quando a `MainActivity` volta ao primeiro plano (`onResume`), `scheduleBroadcast()` agenda um `OneTimeWorkRequest` único (`"broadcast"`, política `REPLACE`) com restrição `NetworkType.CONNECTED`.
- Em `ChargeScreen`, após `acceptOfflineTx` validar e persistir a transação offline, `broadcastPending()` também é disparado imediatamente em `Dispatchers.IO` caso o recebedor já esteja conectado.
- `broadcastPending()` diferencia erro de rede (`IOException`, que mantém pendente para retry) de rejeição definitiva do RPC (`RpcException`, consultando `getSignatureStatus` ou marcando `FAILED` quando o erro não é `"already"`), além de renovar o cache do nonce quando necessário.

---

### 7. Interface (`com.stabletap.ui.Screens.kt`)

Navegação via `NavHost` (`StableTapNav`):
- `onboarding` (`OnboardingScreen`): marca **AlteraPay** (`AlteraPayMark` + `AlteraPayWordmark`), geração de 12 palavras com confirmação de backup ou importação de frase existente.
- `home` (`HomeScreen`): topo com `AlteraPayWordmark`, card de saldo com seletor **BRL | USDC** e botão de ocultar saldo, 4 ações rápidas (**Pagar**, **Receber**, **QR**, **Mais** abrindo `ModalBottomSheet` com cotação, Modo offline, Pegar SOL/USDC, Ver frase e Trocar carteira) e prévia das últimas movimentações.
- `charge` (`ChargeScreen`): seletor **BRL | USDC**, chips rápidos, teclado numérico customizado, ativação de `ChargeSession` + `CardEmulation.setPreferredService`, exibição do QR Solana Pay e confirmação automática.
- `pay` (`PayScreen`): `Reader Mode` ativo apenas nos estados `WAITING` e `DELIVER`, scanner QR via `ScanContract` (também acionável direto pelo atalho **QR** da Home), confirmação com seletor **BRL | USDC** e saldo atual do pagador, biometria/PIN e entrega offline.
- `history` (`HistoryScreen`): filtros (**Todas**, **Recebidas**, **Enviadas**), toggle **BRL | USDC**, lista reativa via `Flow<List<TxEntity>>` com abertura da assinatura no Solana Explorer (`?cluster=devnet`).

---

## Estratégia de testes automatizados

- **`app/src/test/java/com/stabletap/CoreTest.kt`** (13 testes unitários executados em JVM):
  - `Base58` roundtrip;
  - Vetores oficiais **BIP39** e **SLIP-0010**;
  - Geração aleatória e validação de mnemônicos;
  - Derivação de ATA *off-curve* e comparação com endereço real da devnet (`Cf9abfrZbkkcKthpkKqwmA8H3LiGtGZ2ZL8NsfQzYLQP` → `5iv62nJJJHsV7pgJcA3sf9kp98uWaQcjyKtxFZ5dEbcW`);
  - Roundtrip e validação de casas decimais de `PaymentRequest`;
  - Assinatura de transações (online e durable nonce) abaixo do limite MTU de 1232 bytes da Solana e detecção de adulteração em `Transaction.verify`;
  - Fluxo APDU completo (`SELECT AID`, `GET_REQUEST` paginado, `PUT_TX`) e recuperação após interrupção parcial de `PUT_TX`;
  - Conversões e formatação BRL ↔ USDC em `CurrencyMath`.
- **`app/src/test/java/com/stabletap/DevnetSmokeTest.kt`** (executado quando `-DrunDevnet=true`):
  - Valida conectividade e respostas do nó `https://api.devnet.solana.com` (`getLatestBlockhash`, existência do mint `USDC_DEVNET_MINT`, `getTokenBalance`, `getMinimumBalanceForRentExemption`) e submete uma transação assinada a `simulateTransaction` com `sigVerify = true`.
