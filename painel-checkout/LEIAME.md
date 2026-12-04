# Checkout Pix do ZarkTV (ZarkTV Cloud)

Página onde o cliente paga a renovação no Pix. Funciona com **Mercado Pago** (QR Code na própria página)
ou **InfinitePay** (página de pagamento da InfinitePay). Você escolhe no admin.

- Cliente: `https://painel.zarktvqx.cfd/checkout?usuario=NOME&servidor=Club`
- Admin: `https://painel.zarktvqx.cfd/checkout/admin`

Quando o cliente gera o Pix você recebe no WhatsApp **"Novo pedido"**; quando ele paga, **"PIX PAGO"**
com usuário, servidor e plano. O pagamento é sempre conferido direto no Mercado Pago/InfinitePay
(não confia só no aviso). O cliente também pode receber a confirmação.

## Instalar na VPS (Roxinha)

1. Copie a pasta `painel-checkout` para a VPS (ou `git clone` deste repositório).
2. Na pasta, rode: `bash instalar.sh` (pede a senha do admin e deixa rodando sozinho, inclusive depois de reiniciar).
3. No Caddy, dentro do bloco de `painel.zarktvqx.cfd`, antes do resto, coloque:

   ```
   handle /checkout* {
       reverse_proxy 127.0.0.1:3090
   }
   ```

   e rode `systemctl reload caddy`.
4. Abra `https://painel.zarktvqx.cfd/checkout/admin`, entre com a senha e configure:
   - **Gateway**: Mercado Pago ou InfinitePay.
   - **Mercado Pago**: Access Token de produção (Mercado Pago → Seu negócio → Configurações → Credenciais).
   - **InfinitePay**: sua InfiniteTag (o nome de usuário do app, sem o `$`).
   - **Planos** (Mensal R$ 30 já vem pronto), **servidores** e **WhatsApp** (Evolution: URL, API key, instância e seu número).
5. Para o botão **Pagar/Renovar do app** abrir o checkout, coloque no `config.json` do webplay
   (`tv.zarktvqx.cfd/config.json`) o campo:

   ```json
   "checkout": "https://painel.zarktvqx.cfd/checkout"
   ```

   O app manda junto o usuário e o servidor do cliente.

## Renovação automática

No admin há o campo **URL de renovação automática**. Quando um Pix é pago, o checkout envia
`{ usuario, servidor, dias, pedido, valor }` para essa URL — é onde o ZarkPlay Gestor vai renovar o
cliente sozinho no painel do servidor. Enquanto não estiver ligado, o aviso de "PIX PAGO" chega no
seu WhatsApp para você renovar.

## Novidades (dez/2026): canal do jogo, teste grátis e Indique e ganhe

Tudo fica no mesmo admin (`/checkout/admin`), mais embaixo:

- **Canal de cada jogo**: lista os jogos de hoje. Escreva o nome do canal (como aparece na lista do servidor,
  ex.: `SPORTV 2`) e salve. Todos os apps abrem esse canal primeiro naquele jogo.
- **Teste grátis**: página `https://painel.zarktvqx.cfd/checkout/teste`. O app mostra o QR Code (TV) ou o link
  (celular). Cada pedido chega no seu WhatsApp e aparece na lista do admin, com os botões
  "Teste liberado" e "Virou cliente".
- **Indique e ganhe**: o código de cada cliente é o próprio usuário em maiúsculas. O app mostra o código
  (Perfil → Convidar amigos). Quando um indicado vira cliente, o admin avisa para você dar os dias de bônus
  (padrão 7, você muda no admin) a quem indicou; depois clique em "Dei … dias".

### Como atualizar na VPS

Na pasta do repositório atualizado (`git pull`), entre em `painel-checkout` e rode `bash instalar.sh`.
Ele copia o `server.js` novo e reinicia o serviço. Configuração, pedidos e senha continuam como estão.
O Caddy não muda (a página de teste também fica em `/checkout`).

## Monitor de servidores (dez/2026)

- Testa **todos os DNS a cada 1 minuto sem usuário e senha** (só vê se o `player_api.php` responde) e
  **o vídeo a cada 5 minutos** com a conta de teste de cada servidor (se cadastrada).
- Só avisa que **caiu** depois de **3 testes seguidos com falha** (evita alarme falso); avisa que **voltou**
  no primeiro teste bom. Um DNS sozinho caído não gera aviso: o app já troca para outro DNS.
- Aviso no **WhatsApp** (Evolution) e, se você configurar no admin, também no **Telegram**
  (token do bot do @BotFather + seu chat ID). Ao salvar, chega uma mensagem de teste.
- Para atualizar: `git pull` e `bash instalar.sh` na pasta `painel-checkout`.
- **Sem conta de teste** (opcional): o monitor também lê os relatórios de erro que os apps mandam.
  Se **5 clientes diferentes** (você muda o número no admin) do mesmo servidor ficarem com canal/filme
  sem abrir em 5 minutos, chega o alerta 🟠 "vídeo não está saindo para os clientes". Demora e
  travadinha não contam. Volta ao normal depois de 10 minutos sem nenhuma falha (aviso 🟢).

## Motor esportivo — Zark Sports Engine (Fase 1, em homologação)

Busca os jogos **uma vez só** na fonte (hoje a API pública da ESPN, não oficial) e entrega uma lista pronta
para todos os apps. Fica **desligado** até você ligar: desligado, nada muda para ninguém.

- **Ligar/desligar:** admin → card **Motor esportivo (teste)** → botão. (Ou `MOTOR_ESPORTIVO=1` no `.env`.)
- **API** (só leitura, com ETag/304 e gzip, limite de 120 pedidos por minuto por IP):
  - `GET /checkout/api/sports/v1/health` — situação da fonte, consultas externas, cache
  - `GET /checkout/api/sports/v1/matches?date=AAAA-MM-DD&tz=America/Fortaleza&league=bra.1&live=1`
  - `GET /checkout/api/sports/v1/matches/<id>` — jogo + lances, escalações, estatísticas, classificação
  - `GET /checkout/api/sports/v1/leagues` e `/calendar` (ontem, hoje e 7 dias)
- **Datas:** pede à fonte datas explícitas (de 2 dias atrás até 8 à frente) e separa os dias no fuso do
  cliente (`tz`), padrão America/Fortaleza. Corrige "jogos de ontem" e jogos perto da meia-noite.
- **Atualização adaptativa por campeonato:** ao vivo 45 s · todos no intervalo 2 min · começando em até
  1 h 3 min · mais tarde hoje 12 min · só outros dias 45 min. Falha da fonte: espera 1, 2, 4… até 30 min
  e continua entregando o último dado bom, marcado `desatualizado: true`. Nunca inventa placar.
- **Detalhes** só quando um app pede, com validade: ao vivo 45 s, antes do jogo 30 min, encerrado 10 min
  até virar a versão final (depois não consulta mais).
- **Cache em disco:** `data/esportes.json` (sobrevive a reiniciar o painel).
- **Testes:** `node --test painel-checkout/test/esportes.test.js` e `node painel-checkout/test/carga.js`
  (também rodam sozinhos no GitHub a cada envio).

### Rollback

1. No admin, **Desligar motor esportivo** (efeito na hora, sem reiniciar). A API volta a responder 503 e
   o painel volta a buscar os jogos do jeito antigo.
2. Se precisar voltar o código: `git checkout <versão anterior> -- painel-checkout && bash instalar.sh`.
   O arquivo `data/esportes.json` pode ser apagado sem perder nada (é só cache).
## Diagnósticos dos clientes (dez/2026)

No app, **Perfil → Enviar diagnóstico** (ou Configurações → Diagnóstico → Enviar ao painel) manda para
`/checkout/api/diagnostico`: usuário, servidor, domínio do DNS em uso, internet, quantos canais carregaram,
situação do carregamento, canal atual e aparelho — **nunca a senha**. Chega no seu WhatsApp/Telegram com um
código (ex.: *Diagnóstico #4821*) e aparece no admin no card **Diagnósticos dos clientes**.

## Homologação do motor esportivo na VPS (isolada da produção)

Na pasta `painel-checkout/homologacao` do repositório (ramo `homolog-esportes`), como root:

```
bash instalar-homolog.sh                                   # instala o serviço de teste (porta 3190, só local)
node /opt/zarktv-esportes-homolog/homologacao/validar-fonte.js   # valida a fonte real (≈45 consultas lentas)
bash /opt/zarktv-esportes-homolog/homologacao/medir.sh 30        # mede CPU, memória, disco e consultas por 30 min
```

Não toca em `/opt/zarktv-checkout` nem no serviço `zarktv-checkout`. Serviço próprio `zarktv-esportes-homolog`
com limite de 256 MB e 25% de um núcleo. Remover: `systemctl disable --now zarktv-esportes-homolog &&
rm -rf /opt/zarktv-esportes-homolog /etc/systemd/system/zarktv-esportes-homolog.service`.
