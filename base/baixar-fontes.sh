#!/usr/bin/env bash
# Baixa as fontes da base. Só entram fontes cuja licença permite redistribuir (veja base/FONTES.md).
# Uso: base/baixar-fontes.sh <pasta>
set -euo pipefail
mkdir -p "$1"
cd "$1"
get() { curl -fsSL --retry 3 --max-time 120 -o "$1" "$2"; }
clone() { rm -rf "$1"; git clone -q --depth 1 "$2" "$1"; }
clone eset https://github.com/eset/malware-ioc.git
clone stalkerware https://github.com/AssoEchap/stalkerware-indicators.git
clone signature-base https://github.com/Neo23x0/signature-base.git
get feodo.csv https://feodotracker.abuse.ch/downloads/ipblocklist.csv
get ipsum6.txt https://raw.githubusercontent.com/stamparm/ipsum/master/levels/6.txt
get yara-forge-rules-core.zip https://github.com/YARAHQ/yara-forge/releases/latest/download/yara-forge-rules-core.zip
