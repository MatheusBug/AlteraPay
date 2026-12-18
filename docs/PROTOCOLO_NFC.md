# Protocolo NFC e Formato Solana Pay — AlteraPay

Este documento especifica a comunicação por aproximação entre dois celulares Android no **AlteraPay**, incluindo o protocolo APDU sobre ISO-DEP, o registro HCE, o tratamento de fragmentação/erros e o formato de cobrança Solana Pay compartilhado com o QR code.

---

## Visão geral da comunicação NFC

No Android, dois aparelhos não podem operar simultaneamente como leitor e cartão no mesmo papel. Por isso, os papéis são explícitos por tela:

- **Quem cobra (`ChargeScreen`)**: atua como **cartão emulado (HCE)** através de `ChargeHceService` (`HostApduService`). Enquanto uma cobrança está ativa na tela, `ChargeScreen` chama `CardEmulation.setPreferredService` para priorizar o `ChargeHceService` em primeiro plano.
- **Quem paga (`PayScreen`)**: ativa o **Reader Mode** via `NfcPayReader` (`NfcAdapter.FLAG_READER_NFC_A or FLAG_READER_NFC_B or FLAG_READER_SKIP_NDEF_CHECK`), o que suspende temporariamente a emulação de cartão desse aparelho e permite conversar com o HCE do recebedor via `IsoDep` (timeout de `3000 ms`). O Reader Mode só fica ativo nos estados `WAITING` e `DELIVER`.

---

## Registro HCE e AID

Em `app/src/main/AndroidManifest.xml`, o serviço `ChargeHceService` declara a ação `android.nfc.cardemulation.action.HOST_APDU_SERVICE` com permissão `android.permission.BIND_NFC_SERVICE`.

Em `app/src/main/res/xml/apdu_service.xml`:
- `android:requireDeviceUnlock="true"` — exige o aparelho desbloqueado para responder via HCE.
- `android:category="other"` — categoria para aplicação própria (não ocupa a vaga de carteira padrão de pagamento por bandeira do sistema).
- `<aid-filter android:name="F0535441424C45" />` — AID proprietário do protocolo (7 bytes: `0xF0` + ASCII `"STABLE"`).

---

## Especificação do protocolo APDU (`ApduProtocol.kt`)

### Constantes principais
- **AID**: `F0 53 54 41 42 4C 45`
- **CLA proprietário**: `0x80`
- **Tamanho máximo de payload por comando/resposta (`CHUNK`)**: `240` bytes

### Comandos

| Comando | CLA | INS | P1 | P2 | Dados (Lc + Data) | Resposta |
|---|---|---|---|---|---|---|
| `SELECT AID` | `0x00` | `0xA4` | `0x04` | `0x00` | `07 F0 53 54 41 42 4C 45` | `90 00` (pronto), `69 85` (sem cobrança ativa) ou `6A 82` (AID inválido) |
| `GET_REQUEST` | `0x80` | `0x10` | Índice da página (`0, 1, ...`) | `0x00` | Vazio | Fatia de até `240` bytes da URI Solana Pay + `61 00` (há mais páginas) ou `90 00` (última página) |
| `PUT_TX` | `0x80` | `0x20` | `0x00` (continua) ou `0x01` (último chunk) | `0x00` | Pedaço de até `240` bytes da transação Solana assinada | `90 00` |
| `ACK` | `0x80` | `0x30` | `0x00` | `0x00` | Assinatura Base58 (UTF-8) | `90 00` (implementado no HCE/sessão; no fluxo online atual o recebedor confirma diretamente on-chain via `reference`) |

### Status Words (SW)

| Código | Constante | Significado |
|---|---|---|
| `90 00` | `SW_OK` | Sucesso / último bloco da leitura |
| `61 00` | `SW_MORE` | Há mais páginas a serem lidas com `GET_REQUEST` (`P1 + 1`) |
| `69 85` | `SW_NOT_READY` | Tela **Cobrar** não possui cobrança ativa em `ChargeSession` |
| `6A 82` | `SW_BAD_AID` | `SELECT` enviado para outro AID |
| `6D 00` | `SW_UNKNOWN` | Comando desconhecido, página fora do intervalo ou erro inesperado |

---

## Paginação, fragmentação e recuperação de interrupções

- **Leitura (`GET_REQUEST`)**: URIs Solana Pay típicas têm entre ~140 e ~350 bytes (dependendo de `label`/`message`). `ApduProtocol.readAll` solicita `P1 = 0, 1, ...` concatenando os payloads enquanto o HCE responder `SW_MORE` (`61 00`) e encerra ao receber `SW_OK` (`90 00`).
- **Escrita (`PUT_TX`)**: uma transação Solana legacy com durable nonce serializada tem ~400–500 bytes. `ApduProtocol.writeAll` divide em pedaços de até `240` bytes; todos os pedaços intermediários vão com `P1 = 0`, e o último vai com `P1 = 1` (bit 0 = 1), disparando `ChargeSession.onOfflineTx` no recebedor.
- **Proteção contra aproximação interrompida**:
  - Se o usuário afastar o celular no meio de uma transferência `PUT_TX`, o buffer `incoming` poderia ficar com bytes parciais.
  - Por segurança, `ChargeSession.resetIncoming()` é chamado em três momentos: ao iniciar/parar a sessão (`start`/`stop`), em `ChargeHceService.onDeactivated(reason)` e ao receber um novo `SELECT AID` válido antes de retornar `SW_OK`.
  - `ApduProtocol.selectedAid` e `ApduProtocol.data` validam `apdu.size >= 5 + lc` antes de fatiar o array, evitando exceções em APDUs malformados ou truncados.

---

## Fluxos de sequência

### 1. Pagamento online (1 aproximação)

```mermaid
sequenceDiagram
    participant R as Recebedor (ChargeScreen + HCE)
    participant P as Pagador (PayScreen + Reader Mode)
    participant S as Solana devnet RPC

    Note over R: Usuário gera cobrança (ChargeSession.start)
    P->>R: SELECT AID (F0535441424C45)
    R-->>P: 90 00 (SW_OK)
    loop P1 = 0, 1... até SW_OK
        P->>R: GET_REQUEST (80 10 P1 00)
        R-->>P: URI Solana Pay (chunk) + 61 00 / 90 00
    end
    Note over P: Mostra valor/destino; usuário confirma com biometria
    P->>S: sendTransaction (TransferChecked + reference)
    S-->>P: signature
    P->>S: getSignatureStatuses(signature) -> confirmed
    R->>S: getSignaturesForAddress(reference) -> signature
    Note over R,P: Ambos exibem "Pago ✅"
```

### 2. Pagamento offline (2 aproximações)

```mermaid
sequenceDiagram
    participant R as Recebedor (ChargeScreen + HCE)
    participant P as Pagador (PayScreen + Reader Mode, sem internet)
    participant S as Solana devnet RPC

    P->>R: SELECT AID + GET_REQUEST
    R-->>P: URI Solana Pay
    Note over P: Tenta online -> IOException.<br/>Assina com Durable Nonce em cache.
    Note over P: Tela muda para DELIVER ("Encoste de novo")
    P->>R: SELECT AID (reseta buffer parcial)
    R-->>P: 90 00
    loop Chunks de 240 B (P1=0, último P1=1)
        P->>R: PUT_TX (80 20 P1 00 + chunk)
        R-->>P: 90 00
    end
    Note over R: Valida assinatura Ed25519, reference, ATA e valor.<br/>Salva no Room e agenda BroadcastWorker.
    alt Recebedor está online
        R->>S: sendTransaction (imediato)
        S-->>R: confirmed -> "Pago ✅"
    else Ambos offline
        Note over R,P: Fica "Pendente" até algum aparelho conectar
    end
```

---

## Formato da URI Solana Pay (`PaymentRequest.kt`)

A mesma string gerada por `PaymentRequest.toUri()` trafega no APDU `GET_REQUEST` e dentro do QR code:

```text
solana:<recipient_base58>?amount=<valor>&spl-token=<mint_base58>&reference=<pubkey_unica_base58>&label=AlteraPay
```

- `recipient`: endereço da carteira principal (owner) do recebedor (a ATA do token é derivada deterministicamente pelo pagador em `PaymentBuilder`).
- `amount`: valor decimal positivo com até 6 casas decimais (convertido para unidades inteiras via `amountBaseUnits()`, `1 USDC = 1_000_000`).
- `spl-token`: padrão `4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU` (USDC devnet).
- `reference`: chave pública aleatória de 32 bytes gerada por cobrança (`Keypair.generate().publicKey`), usada para impedir colisão/replay de cobranças no histórico e rastrear o pagamento na rede.
- `label` / `message`: campos opcionais codificados em URL (`%20` para espaços).
