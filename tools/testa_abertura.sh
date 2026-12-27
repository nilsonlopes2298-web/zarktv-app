#!/usr/bin/env bash
<<<<<<< HEAD
# Abre os quatro apps oficiais num Android TV virtual e vê se algum fecha sozinho.
=======
# Abre o app oficial (comparação) e o de teste num Android TV virtual e vê se algum fecha sozinho.
>>>>>>> origin/main
API=$1; mkdir -p resultado; RES=resultado/resumo.txt; : > $RES
testa() { # nome, apk, pacote
  adb install -r -g "$2" || { echo "$1: NÃO INSTALOU" >> $RES; return 1; }
  adb logcat -c
  for vez in 1 2 3; do
    adb shell am force-stop "$3"
<<<<<<< HEAD
    adb shell monkey -p "$3" -c android.intent.category.LEANBACK_LAUNCHER 1 > /dev/null 2>&1; adb shell pidof "$3" > /dev/null || adb shell monkey -p "$3" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
=======
    adb shell monkey -p "$3" -c android.intent.category.LEANBACK_LAUNCHER 1 > /dev/null 2>&1
>>>>>>> origin/main
    sleep 25
    adb shell pidof "$3" > /dev/null && echo "$1 (Android API $API) abertura $vez: ABERTO" >> $RES || echo "$1 (Android API $API) abertura $vez: FECHOU" >> $RES
    adb exec-out screencap -p > "resultado/$1-$vez.png"
  done
  adb shell input keyevent KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_UP KEYCODE_DPAD_RIGHT; sleep 5
  adb exec-out screencap -p > "resultado/$1-controle.png"
  adb logcat -d -b crash > "resultado/$1-travamentos.log"
  # Só o nosso app: no Android 14 a interface do próprio emulador vive travando.
  n=$(grep -c "Process: $3," "resultado/$1-travamentos.log")
  echo "$1 (Android API $API): $n travamento(s)" >> $RES
  grep -m1 -A3 "Process: $3," "resultado/$1-travamentos.log" | cut -c1-260 >> $RES
  adb shell am force-stop "$3"
  [ "$n" = 0 ] && adb shell true
}
<<<<<<< HEAD
testa zarktv zarktv.apk io.github.axon07.channelbox; testa zarktv-tv zarktv-tv.apk cfd.zarktvqx.tv
testa zarkplay zarkplay.apk cfd.zarktvqx.zarkplay; testa mobile zarktv-mobile.apk cfd.zarktvqx.mobile
cat $RES; echo "::notice title=Oficial Android API $API::$(tr '\n' ' ' < $RES | cut -c1-900)"
! grep -qE 'FECHOU|NÃO INSTALOU|: [1-9][0-9]* travamento' $RES
=======
testa oficial oficial.apk cfd.zarktvqx.tv || true
testa teste novo/zarktv-tv-teste.apk cfd.zarktvqx.tv.teste; R=$?
cat $RES
grep -q '^teste.*FECHOU' $RES && R=1
exit $R
>>>>>>> origin/main
