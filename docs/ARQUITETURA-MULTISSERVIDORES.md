# ZarkTV — arquitetura multisservidores, compatibilidade e segurança

O ZarkTV é um aplicativo de reprodução: os servidores, listas, DNS e contas são do fornecedor que o cliente contratou.
Esta análise foi feita lendo o código do ramo `homolog-esportes` e com servidores **simulados** nos testes
(`MultiServidorTest`). Nada aqui comprova compatibilidade com um fornecedor real.

## 1. Como o app já funciona (o que foi aproveitado, sem reescrever)
| Camada | Onde | Situação |
|---|---|---|
| Lista de servidores | `config.json` do painel (`ZarkConfig.servers`) com reservas (`"reserva"`) e guias extras por servidor (`"epg"`) | Dinâmica: adicionar/trocar servidor ou DNS no painel não exige APK novo |
| Lista embutida de reserva | `ZarkConfig.PADRAO` (Club, Uniplay, Five, Live) | Usada **só** se o `config.json` e a cópia salva falharem. Elite e novos fornecedores vêm do painel |
| Adaptadores de formato | `XtreamClient` (Xtream Codes), `M3uParser` (M3U/M3U8), `StalkerClient` (portal MAG), `JellyfinClient` | Já separados por formato; a interface usa os tipos normalizados (`ChannelEntity`, `VodEntity`, `ProgramEntity`) |
| Troca de DNS | login testa os DNS do servidor em ordem; identidade/UA de reserva | Já existente (correção do Five) |
| Recursos ausentes | servidor sem filmes/séries/guia | Fileiras e abas vazias não aparecem; canal sem guia fica sem programação (testado: `servidorSomenteComCanaisESemGuia`) |

## 2. Isolamento entre servidores e contas
| Dado | Chave | Isolado? |
|---|---|---|
| Canal | endereço do stream (inclui host, usuário e senha do servidor) | Sim — testado: mesmo `stream_id` em dois servidores vira dois canais (`mesmosIdsEmServidoresDiferentesNaoColidem`) |
| Filme | `vodId(playlistId, url)` | Sim |
| Série | `xseries:<playlistId>:<id>` | Sim |
| Episódio | endereço do episódio | Sim |
| Favoritos, progresso, histórico | ids acima | Sim (herdam o isolamento do id); favoritos ainda separados por perfil (normal/infantil) |
| Classificação indicativa (Kids) | id do título/canal | Sim |
| Canais liberados no Kids | id do canal | Sim — liberar num servidor não vale em outro (testado) |
| Canal do jogo | painel: `Servidor: canal` | Sim — por servidor |
| Troca de servidor | `reload` cancela a tarefa anterior; o repositório serializa a sincronização (Mutex); canais só de listas ativas; filmes/séries de listas removidas são apagados | Respostas atrasadas do servidor anterior não entram na lista atual (pela chave de lista ativa) — **não testado com servidor real** |

Ponto de atenção: o caminho reserva `http://tv.zarktvqx.cfd/v/<servidor>` (quando o endereço direto recusa)
repassa o endereço do stream — com usuário e senha do fornecedor — pelo serviço próprio do ZarkTV, em HTTP.
É infraestrutura própria, mas recomenda-se HTTPS nesse serviço e não registrar caminhos em log na VPS.

## 3. Central de Esportes independente
- Dados esportivos (motor no painel, `esportes.js`) e transmissões (canais do servidor do cliente) já são separados.
- Fonte atual: ESPN pública (uso comercial não autorizado/documentado — pendente da sua decisão). O motor guarda a
  última resposta e mostra "desatualizado"; a chave `motorEsportivo` desliga a Central sem afetar TV, filmes e séries.
- Associação jogo ↔ canal: só canais confirmados (painel por servidor, ou nome da emissora que bate com exatamente
  uma base de canal). Sem associação válida: "Transmissão ainda não disponível". Nunca canal aleatório.
- Pendente: interface de provedor substituível no motor (hoje a normalização é específica da ESPN) e cadastro
  manual de partidas no painel. Não há fonte gratuita com autorização comercial confirmada nesta análise.

## 4. Matriz de compatibilidade (o que é comprovado e como)
| Cenário | Situação | Evidência |
|---|---|---|
| Xtream com catálogo completo | Funciona hoje com os servidores dos clientes | uso real (oficial) |
| Xtream só com canais / sem guia / categoria desconhecida | OK | `MultiServidorTest` (simulado) |
| IDs iguais em servidores diferentes | Não colidem | `MultiServidorTest` |
| Conta vencida / senha errada | Mensagem clara, sem trocar DNS à toa | `MultiServidorTest` |
| Resposta inválida (HTML de manutenção) / servidor fora do ar | Erro sem confundir com senha | `MultiServidorTest` |
| Senha em mensagens de erro | Não aparece | `MultiServidorTest` |
| M3U/M3U8, Stalker | Parsers existentes | `M3uParserTest`, `StalkerClientTest` |
| Catálogo muito grande | Gravação em lotes no banco (`VodWriter`); Início lê 450 por vez | código; não medido |
| Troca durante sincronização/reprodução | `reload` cancela a anterior | código; **falta teste em aparelho** |
| Elite e fornecedores novos | Depende do formato (Xtream/M3U) | **precisa de conta de teste autorizada** |

## 5. Segurança (resumo)
- Senha do fornecedor: fica no aparelho (configurações do app); não vai para logs do app nem para mensagens de erro
  (teste). O diagnóstico enviado ao painel não inclui senha (ver `ZarkDiagEnvio`).
- Senha dos pais: hash; 5 erros travam 5 min; sair do Kids, trocar faixa, escolher canais e trocar de servidor no
  Kids sempre pedem a senha.
- Kids: sem classificação = bloqueado; canais todos bloqueados até os pais liberarem; reprodução, download e troca
  de servidor protegidos; PiP só mostra o que já passou pela proteção do `tune`/`playVod`.
- TLS: nenhuma verificação desligada. Os fornecedores Xtream geralmente só oferecem HTTP — limitação deles.
- Painel: rotas de homologação só GET/HEAD via Caddy de teste (não aplicado no Caddy real).

## 6. Desempenho por aparelho
`ZarkLeve.Perfil`: Leve / Equilibrado / Avançado, automático (memória total, low-RAM, núcleos, limite por app) ou
escolhido no Perfil. Leve: sem zoom no foco, sem transições, imagens RGB565, menos downloads simultâneos, cache de
imagens de 10%. Aviso de pouca memória do Android → Leve até reabrir. Mesmas telas nos três.
