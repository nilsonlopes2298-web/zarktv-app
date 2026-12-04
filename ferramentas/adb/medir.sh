#!/usr/bin/env bash
# Mede o ZarkTV no aparelho (celular ou TV Box) e compara oficial x homologação. Tudo pelo ADB, nada é inventado:
# se uma medida falhar, aparece "não medido".
# Uso: ./medir.sh [IP_DA_TV:5555]     (sem IP = aparelho no cabo USB)
set -u
[ $# -ge 1 ] && adb connect "$1" >/dev/null
OFICIAL=io.github.axon07.channelbox
HOMOLOG=io.github.axon07.channelbox.homolog
SAIDA="medicoes_$(date +%Y%m%d_%H%M).csv"
echo "aparelho;versao;pacote;medida;valor" > "$SAIDA"
MODELO=$(adb shell getprop ro.product.model | tr -d '\r'); ANDROID=$(adb shell getprop ro.build.version.release | tr -d '\r')
RAM=$(adb shell cat /proc/meminfo | awk '/MemTotal/{print int($2/1024)" MB"}')
echo "Aparelho: $MODELO (Android $ANDROID, RAM $RAM)"
grava(){ echo "$MODELO;$1;$2;$3;$4" >> "$SAIDA"; echo "  $3: $4"; }
for VERSAO in oficial homologacao; do
  PACOTE=$OFICIAL; [ "$VERSAO" = homologacao ] && PACOTE=$HOMOLOG
  if ! adb shell pm list packages | grep -q "package:$PACOTE\$"; then echo "== $VERSAO: não instalado ($PACOTE), pulando"; continue; fi
  echo "== $VERSAO ($PACOTE)"
  TAM=$(adb shell pm path "$PACOTE" | head -1 | sed 's/package://' | tr -d '\r' | xargs -I{} adb shell stat -c %s {} 2>/dev/null | tr -d '\r')
  grava "$VERSAO" "$PACOTE" "tamanho do APK instalado (bytes)" "${TAM:-não medido}"
  for i in 1 2 3; do
    adb shell am force-stop "$PACOTE"; sleep 2
    T=$(adb shell am start -W -n "$PACOTE/io.github.axon07.channelbox.MainActivity" 2>/dev/null | awk '/TotalTime/{print $2}' | tr -d '\r')
    grava "$VERSAO" "$PACOTE" "abertura a frio $i (ms)" "${T:-não medido}"; sleep 12
  done
  echo "  Agora role a Início até o fim por 20 s (medindo memória e fluidez)..."
  adb shell dumpsys gfxinfo "$PACOTE" reset >/dev/null; sleep 20
  PSS=$(adb shell dumpsys meminfo "$PACOTE" | awk '/TOTAL PSS:/{print $3; exit} /TOTAL:/{print $2; exit}' | tr -d '\r')
  grava "$VERSAO" "$PACOTE" "memória PSS na Início (KB)" "${PSS:-não medido}"
  JANK=$(adb shell dumpsys gfxinfo "$PACOTE" | awk -F': ' '/Janky frames/{print $2; exit}' | tr -d '\r')
  grava "$VERSAO" "$PACOTE" "quadros travados ao rolar" "${JANK:-não medido}"
  CPU=$(adb shell top -n 1 -b 2>/dev/null | grep "$PACOTE" | head -1 | awk '{print $9}' | tr -d '\r')
  grava "$VERSAO" "$PACOTE" "CPU parado na Início (%)" "${CPU:-não medido}"
  ANR=$(adb shell dumpsys activity processes 2>/dev/null | grep -c "notResponding=true" | tr -d '\r')
  grava "$VERSAO" "$PACOTE" "ANR no momento" "${ANR:-não medido}"
done
echo; echo "Pronto. Resultados em $SAIDA (abre no Excel/Planilhas)."
echo "Tempo de iniciar/trocar canal e buffering: use o cronômetro e anote no roteiro (docs/ROTEIRO-TESTES-REAIS.md)."
