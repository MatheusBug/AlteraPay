# Política de Segurança — AlteraPay

## Escopo atual

O **AlteraPay** encontra-se atualmente em fase de **protótipo na Solana Devnet** (rede de testes, sem dinheiro real). Consulte [docs/SEGURANCA_E_LIMITACOES.md](docs/SEGURANCA_E_LIMITACOES.md) para detalhes sobre o modelo criptográfico e limitações conhecidas.

## Reportando vulnerabilidades

**Não abra issues públicas para falhas de segurança críticas**, especialmente envolvendo:
- Extração ou vazamento de mnemônicos/chaves do `AndroidKeyStore`;
- Falsificação ou bypass na validação de transações offline (`INS_PUT_TX`);
- Manipulação de valores no protocolo APDU ou na URI Solana Pay.

Em vez disso, utilize o recurso **Private Vulnerability Reporting** (Security Advisories) do próprio repositório no GitHub ou envie os detalhes técnicos (passos de reprodução, impacto e sugestão de correção) diretamente aos mantenedores antes de qualquer divulgação pública.

## Práticas do repositório

- Chaves privadas, keystores de release (`*.jks`, `*.keystore`) e arquivos locais (`local.properties`) são ignorados pelo `.gitignore` e nunca devem ser commitados.
- `android:allowBackup="false"` está ativado por padrão no `AndroidManifest.xml`.
