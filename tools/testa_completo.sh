#!/usr/bin/env bash
# Roda dentro do emulador do GitHub: $1 = nome, $2 = apk, $3 = pacote
set -u; mkdir -p resultado; : > servidor.log
python3 tools/servidor_simulado.py 8099 servidor.log & SRV=$!
adb shell settings put secure show_ime_with_hard_keyboard 0
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put global hide_error_dialogs 1 # "Pixel Launcher não responde" cobria o app no emulador
adb install -r -g "$2" || { echo "$1: NÃO INSTALOU" | tee "resultado/$1-resumo.txt"; exit 1; }
python3 tools/robo_app.py "$1" "$3" servidor.log; R=$?
cp servidor.log "resultado/$1-servidor.log"; kill $SRV; exit $R
