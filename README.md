<p align="center"><img src="docs/icone.png" width="128" alt="Ícone do Cerberus"></p>
<h1 align="center">Cerberus</h1>
<p align="center">Antivírus, anti-malware e firewall de código aberto para Windows e Android, feito em Kotlin.</p>

![Tela inicial do Cerberus no Windows](docs/guarda.png)

O Cerberus é uma **segunda opinião**. Ele analisa arquivos depois de gravados e não impede que um programa
abra; mantenha o Microsoft Defender e o Play Protect ligados.

## O que ele faz

| | Windows | Android |
| --- | --- | --- |
| Lista de hashes de amostras conhecidas | Sim | Sim |
| Motor YARA-X com as regras do YARA Forge | Sim | Sim (64 bits) |
| ClamAV | Opcional, baixado à parte | Não |
| Apps espiões conhecidos (stalkerware) | | Pelo arquivo, certificado e pacote |
| Risco pelo que o app pode fazer | | Sim |
| Arquivos novos | Vigia as pastas que você escolher | Analisa cada app instalado e o que você compartilhar |
| Sinais de sequestro de arquivos | Alteração em massa e arquivos-isca | Não |
| Firewall | Por programa, com regras do Firewall do Windows | Por app, com uma VPN local |
| Endereços denunciados | Avisa quando um programa conversa com um | Não |
| Quarentena cifrada, com restauração | Sim | Não: o Android não deixa um app mexer nos outros |
| Revisão do que abre com o sistema | Sim, com assinatura digital | |

Nada do que ele vê sai do aparelho. A internet só é usada para buscar no GitHub a base de detecção e versões novas.

<p><img src="docs/ameacas.png" width="49%" alt="Ameaças esperando decisão"> <img src="docs/inicializacao.png" width="49%" alt="Revisão do que abre com o Windows"></p>

## Limites

- Sem driver assinado pela Microsoft, não há bloqueio em tempo real, proteção contra remoção nem busca de rootkits.
- A lista de hashes tem cerca de 10 mil amostras públicas, muito menos que a de um antivírus comercial. O YARA-X e o ClamAV cobrem o resto. As fontes e o motivo da escolha estão em [base/FONTES.md](base/FONTES.md).
- Uma detecção de regra pode ser engano. Arquivos apenas suspeitos, ou com assinatura digital válida, sempre esperam a sua decisão.
- No Windows, instalado fora do disco C, os dados ficam em uma pasta ao lado do programa (`Cerberus-dados`). Ela continua lá depois de desinstalar.

## Compilar

Precisa do JDK 17 e, para o Android, do Android SDK. A versão de PC só é compilada no Windows.

```powershell
.\scripts\build.ps1               # PC e Android
.\scripts\build.ps1 -Alvo pc
```

O script roda os testes, deixa em `dist\` só a versão mais recente e apaga as sobras da build.

Para manter tudo fora do disco C, crie dois arquivos na raiz, que não vão para o Git:

- `local.properties`, com `cerberus.discoProibido=C`: a build para se algo for gravar lá.
- `local.env.bat`, com `set "GRADLE_USER_HOME=D:\..."`, `ANDROID_HOME`, `JAVA_HOME`, `TEMP` e `TMP` apontando para outro disco.

| Módulo | Conteúdo |
| --- | --- |
| `core` | Motor, base assinada, quarentena, comportamento e atualizador, em Kotlin puro |
| `ui` | Identidade visual e componentes, em Compose Multiplatform |
| `desktop` | Aplicativo para Windows |
| `android` | Aplicativo para Android |
| `base` | Gerador da base de detecção |

O YARA-X oficial não publica uma versão para Android. Ela é compilada do código oficial
[por este fluxo](.github/workflows/yara-x-android.yml), e a build confere o SHA-256 do resultado.

## Licença

[GPL-3.0](LICENSE). As licenças das partes de terceiros estão em [licencas](licencas) e na tela Sobre do app.
