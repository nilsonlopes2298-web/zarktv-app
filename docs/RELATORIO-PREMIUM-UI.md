# ZarkTV Premium UI 2.0 — relatório de homologação

Ramo: `homolog-esportes` (nada publicado em produção, nenhum APK distribuído, Caddy real intocado).
APKs: artefato `apks-homologacao` do workflow "APK de homologação" (ZarkTV Mobile, ZarkTV TV, ZarkPlay; pacote `.homolog`, sem atualização automática).
Capturas: ramo `capturas-homolog` (geradas a cada envio pelo workflow "Capturas de tela").

## 1. O que foi feito, por tela

| Tela | O que mudou | Evidência |
|---|---|---|
| Design System | Cores, cantos, tipos, botões, selos e avisos únicos (`ZarkDS.kt`). | captura `06-design-system` |
| Abertura | 1,4 s, vetor, feixe vermelho, marca do cabeçalho (triângulo + "Zark" + "TV/Play"); respeita "remover animações". Uma abertura só. | `11`–`14` (quadros) |
| Carregamento | Etapas reais lidas do repositório: Conectando → Canais (n) → Filmes e séries (n) → Guia. Sem porcentagem inventada. | `15`, `16` |
| Login | Banner do catálogo (celular e TV) com fundo local se a imagem falhar; formulário no Design System; todos os servidores visíveis; destaque da TV não encosta mais no QR em TVs de 540 dp. | `a01-login` (celular, TV, página inteira) |
| Início (celular) | Banner com Assistir/Minha lista; Continuar assistindo com progresso real; Jogos de hoje; Minha lista; Em alta e mais bem avaliados; Lançamentos (ano do servidor) separado de Adicionados recentemente (data de entrada); Episódios novos; seções vazias não aparecem; banner não se repete nas fileiras. | `a02-home` |
| Início (TV) | Tela própria para controle remoto: banner horizontal, fileiras com foco (borda branca + aumento), jogos sobem quando há ao vivo, posição e foco preservados ao voltar de um filme; banners pagos do painel viram fileira. | `a05-inicio-tv` |
| Catálogo | Capas 2:3; só um selo na capa (NOVO/EP. NOVO) e coração se favorito; título em 2 linhas; ano e nota embaixo; ordem por Recentes / Mais bem avaliados / Ano (só com dados do servidor). | `a02-home` (cartões) |
| Desenhos | Filtro de categoria corrigido (Infantis/Infanto/Animações) e bloqueio de adulto, anime, Marvel/Star Wars/terror. Teste `DesenhosTest` (28 nomes). | teste unitário |
| Central de Esportes (celular/TV) | 15 correções; escudos da fonte com escudo gerado de reserva; estádio em imagem local (3 KB); estados de conexão, dados e transmissão separados. | `01`–`04`, `t01`, `t02` |
| Partida | Antes/durante/depois; sem lances antes do jogo; ícones de lance (bola, cartões, substituição); pênaltis quando a fonte informa; "Outro canal" apagado sem alternativa; "canal abre 30 min antes" só com canal confirmado. | `08`–`10`, `t03`–`t05` |
| TV ao vivo (celular) | Categorias na horizontal (lista com a largura toda); faixa "agora no canal": programa atual, andamento, a seguir, qualidades, favorito, tela cheia. Player não foi trocado. | `a04-tv-ao-vivo` |
| Perfil | Cartão de assinatura (situação, dias, barra, vencimento, Renovar com Pix); Indique e ganhe com dados do painel (`/api/indicacao`). | `a03-perfil` |
| Barra inferior | Início · Jogos · TV · Perfil. "Minha lista" ficou como fileira na Início e atalho no Perfil: 5 itens apertariam os rótulos em 360 dp e duplicariam a Início. | todas as capturas do celular |

## 2. Testes automatizados
- Painel: `painel-checkout/test/esportes.test.js` (24 testes) e `test/carga.js`.
- App: `ZarkEsportesTest` (MockWebServer), `DesenhosTest`, e as capturas (`CapturasTest`, `CapturasPequenoTest`, `CapturasTvTest`, `CapturasAppCelularTest`, `CapturasAppTvTest`, `CapturasAppLongaTest`).
- As capturas usam os componentes reais; as de login/Início/Perfil/TV ao vivo usam o app real (classe `App`, ViewModel, banco Room com catálogo, progresso e favoritos de teste).
- Imagens de teste: biblioteca local própria (`app/src/test/resources/imagens`, gerada por `ferramentas/gerar_imagens_teste.py`): capas, banners, estádio, escudos e logos de canais fictícios. Inclui um item com imagem inexistente (cenário "indisponível").

## 3. Auditoria de desempenho (leitura do código — nada medido em aparelho)
Pontos de atenção, em ordem de impacto provável em celular antigo / TV Box com pouca memória:
1. **`/api/em-alta` chamado duas vezes** na Início (`vodDestaquesWeb` e `vodTop10`): guardar a resposta por alguns minutos no ViewModel.
2. **Muitas consultas ao banco por mudança de catálogo**: cada fileira da Início coleta um `Flow` próprio que relê o banco a cada `vodVersion`. Durante a sincronização isso repete leituras; vale agrupar em um só `Flow` da Início.
3. **Capas**: `CapaGerada` fica desenhada por baixo de toda capa (para nunca aparecer vazio). É barata (degradê + texto), mas em listas longas na TV Box pode ser trocada por desenhar só quando a imagem falhar.
4. **Contagem regressiva por segundo** nos destaques da Central (até 5 cartões): só recompõe o próprio cartão; dá para limitar ao cartão visível.
5. **Ficha do destaque** (`zarkFicha`) na Início da TV faz uma chamada de rede para a imagem larga; já tem a capa como reserva.
6. **Estádio**: WebP de 3 KB, decodificado uma vez pelo `painterResource` (cache do Compose).
7. Player, cache de imagens (Coil) e consultas ao painel de esportes (ETag/304, cache em disco) não foram alterados.
Medições reais pendentes: tempo de abertura até a Início, RAM com a Início da TV aberta, FPS rolando o catálogo, tempo da primeira sincronização — em um celular antigo e numa TV Box de 1–2 GB.

## 4. Classificação indicativa e controle parental — investigação
- A lista do servidor (Xtream `get_vod_streams` / `get_series`) não traz faixa etária. A ficha (`get_vod_info`) às vezes traz `age`/`mpaa_rating`, mas não em todos os servidores, e só item a item.
- Hoje: aba Desenhos por categoria + exclusões; adulto bloqueado com senha; controle parental existente.
- Proposta (não implementada nesta rodada): camada `Classificacao` com a faixa da ficha quando houver, tratando "desconhecida" como bloqueada no perfil infantil; PIN; e o mesmo filtro aplicado à busca, Início, histórico, favoritos e recomendações do perfil infantil, com testes.

## 5. Pendências de validação em aparelho real
- Foco do controle remoto (borda branca) na Início da TV, Central e partida — o Robolectric não mostra o foco.
- Picture-in-Picture: existe no código (`supportsPictureInPicture` + `enterPictureInPictureMode`); falta testar.
- Abertura de 1,4 s até login/Início sem tela em branco; teclado da TV sobre o login.
- Pênaltis e "Indique e ganhe" dependem do painel atualizado na VPS.
- Desempenho (item 3).

## 6. Rollback
1. Nada desta rodada está em produção: os clientes continuam no `main`. Para descartar, basta não juntar o ramo `homolog-esportes`.
2. APKs de homologação usam outro pacote (`.homolog`): desinstalar o "ZarkTV (homolog)" no aparelho de teste; o app de produção não é tocado.
3. Se um dia o ramo for publicado e der problema: publicar de novo o APK da última versão estável do `main` (mesma assinatura) e reverter o merge com `git revert -m 1 <merge>`.
4. Painel: o motor esportivo tem chave (`motorEsportivo`); desligada, o app volta sozinho ao modo antigo. Os instaladores fazem backup antes de copiar; o script do Caddy de homologação tem `--remover` e volta o backup se a validação falhar.
