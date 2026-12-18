# Contribuindo com o AlteraPay

Obrigado pelo interesse em contribuir para o **AlteraPay**, um protocolo e aplicativo open source de pagamentos P2P em stablecoins por aproximação (NFC) e QR Code.

## Pré-requisitos

- **JDK 17**
- **Android SDK** (`compileSdk 35`, `minSdk 26`, `build-tools 35.0.0`)
- Para testes físicos de NFC: dois aparelhos Android com NFC ativado (Android 8.0+).

## Executando testes e build

```bash
# Testes unitários offline (cripto, derivação, Solana Pay, APDU, conversão BRL/USDC)
./gradlew testDebugUnitTest --console=plain

# Testes incluindo verificação ao vivo na Solana devnet
./gradlew testDebugUnitTest -DrunDevnet=true --console=plain

# Gerar APK de debug
./gradlew assembleDebug --console=plain
```

No Windows (PowerShell):

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --console=plain
```

## Fluxo de Pull Request

1. Faça um fork do repositório e crie uma branch descritiva (`feat/...`, `fix/...`, `docs/...`).
2. Mantenha o código limpo, sem segredos, chaves privadas ou caminhos locais hardcoded.
3. Adicione ou atualize testes unitários em `app/src/test/java/com/stabletap/` quando alterar lógica de negócio, criptografia ou protocolo NFC.
4. Garanta que `./gradlew testDebugUnitTest assembleDebug` passa sem erros antes de abrir o PR.

## Áreas prioritárias de contribuição

- **Recebedor como `feePayer` via NFC (100% P2P)**: permitir que o pagador sem saldo de SOL envie a transação parcialmente assinada por `PUT_TX` para co-assinatura do recebedor.
- **Rede aberta de Relayers P2P**: suporte ao padrão Octane/Kora descentralizado para pagamentos *gasless* pagos em microtaxa de USDC.
- **Validação on-chain completa**: verificação dos saldos pré/pós-transação em `getTransaction` no lado do recebedor.
- **Suporte multichain e iOS**: abstração para Base/Polygon e cliente iOS compatível com o mesmo protocolo Solana Pay / QR.
