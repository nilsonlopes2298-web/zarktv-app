# Roteiro de testes reais — ZarkTV (oficial x homologação)

Use o MESMO aparelho, servidor, conta, conteúdo e rede para as duas versões. As duas convivem no aparelho:
oficial = `io.github.axon07.channelbox`, homologação = `io.github.axon07.channelbox.homolog`.
Aparelhos sugeridos: 1 celular antigo (2–3 GB) e 1 TV Box de 1–2 GB.

## 0. Preparar (no PC, com o aparelho em "Depuração USB" ou "ADB pela rede")
```
adb connect IP_DA_TV:5555          # TV Box (ou cabo USB no celular)
adb install -r ZarkTV-homolog.apk   # do artefato apks-homologacao
```
Anote para cada teste: versão (oficial/homolog), aparelho, horário, rede (Wi-Fi/cabo, velocidade do speedtest).

## 1. Tempos (repita 3 vezes e anote a mediana)
| Medida | Como medir |
|---|---|
| Abertura (frio) | `adb shell am force-stop PACOTE` e depois `adb shell am start -W -n PACOTE/io.github.axon07.channelbox.MainActivity` → anotar `TotalTime` |
| Até a Início utilizável | cronômetro do toque no ícone até conseguir rolar a Início |
| Catálogo (primeira sincronização do dia) | cronômetro da tela "Carregando" até a Início (as etapas mostram o andamento) |
| Iniciar um canal | do OK no canal até aparecer a imagem (cronômetro ou gravação de tela) |
| Troca de canal | do botão até a imagem do novo canal |

## 2. Memória e processador
```
adb shell dumpsys meminfo PACOTE | grep -E "TOTAL PSS|TOTAL RSS"     # com a Início aberta, depois de rolar tudo
adb shell top -n 1 -o %CPU,RES,NAME | grep channelbox                  # parado na Início e tocando um canal
adb shell dumpsys gfxinfo PACOTE reset ; (rolar o catálogo 20 s) ; adb shell dumpsys gfxinfo PACOTE | grep -E "Janky frames|90th"
```

## 3. Funcionalidades (marque OK / Falhou / Observação)
- Login com cada servidor (Club, Uniplay, Five, Ao vivo); troca de servidor; QR "Entrar pelo celular" na TV.
- Renovar com Pix; Indique e ganhe (números batem com o painel).
- Filmes, Séries, Animes, Desenhos: abrir, tocar, continuar de onde parou; ordenar por Recentes/Nota/Ano.
- Pesquisa; Favoritos; Minha lista; Histórico; Downloads.
- TV ao vivo: categorias, programação atual/próxima, qualidades, favoritos, tela cheia, troca rápida.
- Jogos: Central, partida antes/durante/depois, lembrete (notificação 10 min antes), canal do jogo.
- Controle parental: senha, conteúdo adulto, 5 senhas erradas travam por 5 min.
- ZarkTV Kids: entrar; ver que só aparecem títulos com classificação liberada; tentar abrir um título bloqueado pela busca, pelos favoritos e pelo histórico; sair pede a senha.
- Picture-in-Picture (celular): tocar um canal e apertar o botão "início" do aparelho.
- Guia de programação; atualização do catálogo; app sem internet (modo avião) e com internet lenta (limitar o Wi-Fi do roteador ou usar 3G).
- Controle remoto (TV): borda branca visível em todos os itens; voltar de um filme mantém a fileira e o cartão.

## 4. Travamentos e buffering
Durante 30 min de um canal de esporte: anotar quantas vezes travou (buffering) e se o app fechou.
Se fechar: `adb logcat -d > log.txt` logo depois e enviar o arquivo.
