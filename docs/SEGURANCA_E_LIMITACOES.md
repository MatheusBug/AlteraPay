# Segurança e Limitações — AlteraPay

Este documento detalha o modelo de segurança implementado no protótipo **AlteraPay**, suas limitações conhecidas e o que precisa evoluir antes de uma eventual ida à produção na mainnet.

---

## Modelo de segurança implementado

### 1. Custódia local das chaves (`KeyStoreManager.kt` e `WalletRepository.kt`)
- **Não-custodial**: nenhuma chave privada ou mnemônico sai do aparelho ou é enviada a servidores de terceiros.
- **Derivação padrão**: mnemônico BIP39 (128 bits de entropia por padrão = 12 palavras) convertido em seed PBKDF2-HMAC-SHA512 e derivado via SLIP-0010 (`m/44'/501'/0'/0'`).
- **Armazenamento cifrado**: o texto da frase mnemônica é cifrado com `AES/GCM/NoPadding` (chave de 256 bits, alias `stabletap_seed_key`) gerada dentro do **Android Keystore**. Apenas o ciphertext (`seed_enc`) e o IV (`seed_iv`) ficam gravados em `SharedPreferences`.
- **Autenticação obrigatória**:
  - A chave AES exige autenticação recente (`AUTH_SECONDS = 30` segundos).
  - No Android 11+ (API 30+), utiliza `AUTH_BIOMETRIC_STRONG or AUTH_DEVICE_CREDENTIAL`.
  - No Android 8–10 (API 26–29), `MainActivity.authenticate` utiliza `BIOMETRIC_WEAK or DEVICE_CREDENTIAL` por compatibilidade com a API `BiometricPrompt`.
  - Se o aparelho não tiver bloqueio de tela configurado, `KeyStoreManager` cria a chave sem exigir autenticação (`isAuthProtected = false`) para permitir testes em emuladores/dispositivos de desenvolvimento. **Em produção, dispositivos sem bloqueio de tela devem ser recusados.**
- **Backup desativado**: `android:allowBackup="false"` no `AndroidManifest.xml` impede backup automático via ADB/nuvem dos dados locais do app.

### 2. Confirmação explícita e anti-replay
- O pagador sempre visualiza na tela `PayScreen` o **valor em USDC** e o **endereço abreviado do destinatário** antes de autorizar com biometria/PIN.
- Cada cobrança gera uma `reference` aleatória única (`Keypair.generate().publicKey`), usada como chave primária no banco local (`TxEntity`) e como conta *readonly* na instrução `TransferChecked`.

### 3. Validação defensiva de transações offline (`PaymentService.acceptOfflineTx`)
Antes de aceitar uma transação recebida via `INS_PUT_TX` por NFC, o celular recebedor verifica localmente:
1. **Assinatura Ed25519 válida** (`Transaction.verify(raw)`): checa contagem de signatários, integridade estrutural da mensagem legacy e verifica todas as assinaturas Ed25519 contra as chaves públicas da mensagem.
2. **Cobrança correspondente**: confirma que `req.reference.bytes` está presente na transação.
3. **Destinatário correto**: confirma que a ATA do recebedor (`associatedTokenAddress(req.recipient, req.splToken)`) está presente na transação.
4. **Valor exato**: confirma que os bytes da instrução SPL `TransferChecked` (`[12] + amount_le64 + [decimals]`) conferem com `req.amountBaseUnits()`.

---

## Limitações conhecidas do protótipo

1. **Risco inerente de gasto duplo no modo offline**:
   - Enquanto não houver conexão com a internet para transmitir e confirmar a transação com durable nonce na Solana, não há garantia criptográfica de que o pagador não gastou o saldo de USDC ou avançou o mesmo nonce em outro lugar.
   - Por isso, a UI exibe o pagamento como **pendente** até confirmação on-chain.
   - Cada conta suporta **1 pagamento offline** por vez até reconectar e atualizar o valor do nonce em cache (`NonceManager.refresh()`).
2. **Confirmação do recebedor por `reference` (`waitForPayment`)**:
   - No modo online, `waitForPayment` consulta `getSignaturesForAddress(req.reference)` e considera pago quando encontra uma assinatura sem erro (`!it.err`).
   - Como proteção adicional contra transações forjadas que incluam a `reference` com valor menor ou destinatário diferente, em produção o recebedor deve buscar `getTransaction` e verificar os *postTokenBalances* / delta real da própria ATA.
3. **Necessidade de SOL para taxas e aluguel**:
   - O pagador precisa de um saldo mínimo de **SOL** para pagar taxas de rede (e para criar a ATA do recebedor caso seja a primeira vez que ele recebe USDC) e ~0,0015 SOL recuperável se ativar a *durable nonce account*. Não há *paymaster/relayer* para taxas em USDC (*gasless*).
4. **Plataforma e rede**:
   - Somente **Android** (`minSdk 26`). No iOS, a API HCE equivalente é restrita pela Apple.
   - Endpoint fixo na **Solana devnet** (`https://api.devnet.solana.com`), que possui limites de taxa (*rate limiting*) no RPC público e no faucet de airdrop.
5. **Segurança operacional do protótipo**:
   - Para evitar manter a chave descriptografada na memória além do necessário, `unlockKeypair()` lê o mnemônico por operação; porém `Keypair.secretSeed` em `ByteArray` na JVM não é zerado explicitamente após a assinatura.
   - Ainda não há ofuscação/shrink (`isMinifyEnabled = false` no `buildTypes.release`).

---

## Checklist para evolução rumo à produção

- [ ] **Validação on-chain completa no recebedor**: inspecionar `meta.preTokenBalances` e `meta.postTokenBalances` em `getTransaction` para confirmar o crédito exato de USDC na ATA do recebedor antes de exibir "Pago ✅".
- [ ] **Transações sem SOL (*Gasless / Fee Payer*)**: integrar um serviço *paymaster* ou Octane para patrocinar taxas em SOL e descontar uma pequena fração em USDC.
- [ ] **RPC dedicado**: substituir o endpoint público da devnet por provedor RPC de produção com failover e WebSockets (`signatureSubscribe`) para confirmação mais rápida.
- [ ] **Política de dispositivo seguro**: bloquear criação/uso de carteira em aparelhos sem bloqueio de tela (`isAuthProtected == false`) e limpar arrays de chave em memória após uso.
- [ ] **Off-ramp / Pix e conformidade regulatória**: caso haja conversão de stablecoins para BRL ou custódia/intermediação comercial no Brasil, integrar parceiro licenciado ou adequar a operação às normas do Banco Central do Brasil para Prestadoras de Serviços de Ativos Virtuais (VASPs) e requisitos de KYC/AML.
- [ ] **Build de release**: configurar assinatura de produção, ProGuard/R8 (`isMinifyEnabled = true`) e testes instrumentados em dispositivos físicos variados.
