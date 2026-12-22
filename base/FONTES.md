# Fontes da base de detecção

Só entram fontes cuja licença permite redistribuir. O pacote é montado por `:base:run`, em
`.github/workflows/base.yml`, e também gera a base que vai dentro do app.

| Fonte | O que entra | Licença |
| --- | --- | --- |
| [YARA Forge](https://github.com/YARAHQ/yara-forge), pacote core | Regras YARA | Cada regra mantém a sua, indicada nela mesma |
| [ESET malware-ioc](https://github.com/eset/malware-ioc) | SHA-256 de amostras | BSD de 2 cláusulas |
| [signature-base](https://github.com/Neo23x0/signature-base), de Florian Roth | SHA-256 de amostras | [Detection Rule License 1.1](https://github.com/Neo23x0/signature-base/blob/master/LICENSE) |
| [stalkerware-indicators](https://github.com/AssoEchap/stalkerware-indicators), da Echap | SHA-256, pacotes e certificados de apps espiões | CC BY 4.0 |
| [Feodo Tracker](https://feodotracker.abuse.ch/), da abuse.ch | Endereços que controlam computadores infectados | CC0 |
| [IPsum](https://github.com/stamparm/ipsum), de Miroslav Stampar | Endereços presentes em 6 ou mais listas de ataques | Domínio público |

## Por que não MalwareBazaar, URLhaus e ThreatFox

Desde 21 de outubro de 2026, os arquivos dessas plataformas exigem uma chave pessoal, e os
[termos](https://abuse.ch/terms-of-use/) não permitem criar trabalhos derivados sem consentimento
expresso. Publicar um pacote com esses dados depende de uma autorização por escrito da abuse.ch.

## O que barra um engano

- Todas as regras e hashes são testados contra milhares de arquivos de um Windows limpo. A regra que
  acusa um deles sai da conta (`ignoradas.txt`); se forem mais de 25, nada é publicado.
- Os certificados de teste do Android, que são públicos, nunca contam como assinatura de app espião.
- Cada app ainda confere a base antes de trocar e guarda a anterior para voltar atrás.

## Chave de assinatura

1. `gradlew :base:run --args="chave D:\caminho\seguro\base.txt"` cria a chave privada no arquivo e mostra a pública.
2. A pública vai em `core/src/main/resources/cerberus/chaves-base.txt`.
3. A privada vira o segredo `CERBERUS_CHAVE_BASE` do repositório: `gh secret set CERBERUS_CHAVE_BASE < D:\caminho\seguro\base.txt`.

A chave privada nunca entra no repositório. Para trocá-la, publique antes uma versão do app que aceite as duas.
Enquanto não houver chave pública no arquivo, os apps renovam só as regras, direto do YARA Forge.
