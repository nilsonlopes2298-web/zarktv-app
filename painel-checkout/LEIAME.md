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

## Diagnósticos dos clientes (dez/2026)

No app, **Perfil → Enviar diagnóstico** (ou Configurações → Diagnóstico → Enviar ao painel) manda para
`/checkout/api/diagnostico`: usuário, servidor, domínio do DNS em uso, internet, quantos canais carregaram,
situação do carregamento, canal atual e aparelho — **nunca a senha**. Chega no seu WhatsApp/Telegram com um
código (ex.: *Diagnóstico #4821*) e aparece no admin no card **Diagnósticos dos clientes**.
