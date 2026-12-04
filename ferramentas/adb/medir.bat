@echo off
chcp 65001 >nul
REM Mede o ZarkTV no aparelho e compara oficial x homologação (pelo ADB). Uso: medir.bat [IP_DA_TV:5555]
setlocal enabledelayedexpansion
if not "%~1"=="" adb connect %1 >nul
set OFICIAL=io.github.axon07.channelbox
set HOMOLOG=io.github.axon07.channelbox.homolog
set SAIDA=medicoes_%date:~6,4%%date:~3,2%%date:~0,2%.csv
echo versao;medida;valor> %SAIDA%
for %%V in (oficial homologacao) do (
  if "%%V"=="oficial" (set PACOTE=%OFICIAL%) else (set PACOTE=%HOMOLOG%)
  adb shell pm list packages | findstr /x "package:!PACOTE!" >nul
  if errorlevel 1 (
    echo == %%V: não instalado, pulando
  ) else (
    echo == %%V ^(!PACOTE!^)
    for /l %%i in (1,1,3) do (
      adb shell am force-stop !PACOTE!
      timeout /t 2 >nul
      for /f "tokens=2" %%t in ('adb shell am start -W -n !PACOTE!/io.github.axon07.channelbox.MainActivity ^| findstr TotalTime') do (
        echo   abertura a frio %%i: %%t ms
        echo %%V;abertura a frio %%i ^(ms^);%%t>> %SAIDA%
      )
      timeout /t 12 >nul
    )
    echo   Role a Início por 20 s...
    adb shell dumpsys gfxinfo !PACOTE! reset >nul
    timeout /t 20 >nul
    for /f "tokens=3" %%m in ('adb shell dumpsys meminfo !PACOTE! ^| findstr /c:"TOTAL PSS:"') do (
      echo   memória PSS na Início: %%m KB
      echo %%V;memória PSS na Início ^(KB^);%%m>> %SAIDA%
    )
    for /f "tokens=2 delims=:" %%j in ('adb shell dumpsys gfxinfo !PACOTE! ^| findstr /c:"Janky frames"') do (
      echo   quadros travados ao rolar:%%j
      echo %%V;quadros travados;%%j>> %SAIDA%
    )
  )
)
echo.
echo Pronto. Resultados em %SAIDA%
pause
