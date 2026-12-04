// ZarkTV Cloud — Checkout Pix (Mercado Pago ou InfinitePay)
// Sem dependências: só Node 18+. Dados em ./data (config.json e pedidos.json).
//
//   Cliente:  /checkout?usuario=joao&servidor=Club   -> escolhe o plano e paga no Pix
//   Admin:    /checkout/admin                         -> configura gateway, planos e WhatsApp; vê pedidos
//   Webhooks: /checkout/webhook/mercadopago  e  /checkout/webhook/infinitepay
//
// Variáveis de ambiente:
//   PORTA (padrão 3090), ADMIN_SENHA (obrigatória), URL_PUBLICA (ex.: https://painel.zarktvqx.cfd)

'use strict';
const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const PORTA = Number(process.env.PORTA || 3090);
const ADMIN_SENHA = process.env.ADMIN_SENHA || '';
const DADOS = path.join(__dirname, 'data');
const ARQ_CONFIG = path.join(DADOS, 'config.json');
const ARQ_PEDIDOS = path.join(DADOS, 'pedidos.json');
const ARQ_ERROS = path.join(DADOS, 'erros.json');
const SEGREDO_SESSAO = crypto.createHash('sha256').update('zarktv:' + ADMIN_SENHA).digest();

if (!ADMIN_SENHA) {
  console.error('ERRO: defina a variável ADMIN_SENHA (senha do admin do checkout).');
  process.exit(1);
}
fs.mkdirSync(DADOS, { recursive: true, mode: 0o700 });

// ---------- armazenamento ----------------------------------------------------------------

const CONFIG_PADRAO = {
  telas: 'novo', // uso em 2 aparelhos ao mesmo tempo: 'novo' (o último que abriu assiste), 'primeiro' (quem já estava continua) ou 'livre'
  gateway: 'chave', // 'chave' (Pix na sua chave, cliente manda o comprovante), 'mercadopago' ou 'infinitepay'
  pixChave: '',
  pixNome: '',
  pixCidade: 'QUIXERAMOBIM',
  urlPublica: process.env.URL_PUBLICA || 'https://painel.zarktvqx.cfd',
  mpToken: '',
  mpEmailPagador: 'cliente@zarktvqx.cfd',
  ipHandle: '',
  planos: [
    { id: 'mensal', nome: 'Mensal', dias: 30, valor: 35 },
    { id: 'anual', nome: 'Anual', dias: 365, valor: 350 },
  ],
  servidores: ['Club', 'Uniplay', 'Five', 'Live'],
  whats: { url: '', apikey: '', instancia: '', numeroAdmin: '558587890473', avisarCliente: true },
  suporte: 'https://wa.me/558587890473',
  renovacaoUrl: '', // opcional: POST para o ZarkPlay Gestor renovar sozinho quando pagar
};

function ler(arq, padrao) {
  try { return JSON.parse(fs.readFileSync(arq, 'utf8')); } catch { return padrao; }
}
function gravar(arq, dados) {
  const tmp = arq + '.tmp';
  fs.writeFileSync(tmp, JSON.stringify(dados, null, 2), { mode: 0o600 });
  fs.renameSync(tmp, arq);
}
const config = () => ({ ...CONFIG_PADRAO, ...ler(ARQ_CONFIG, {}) });
const pedidos = () => ler(ARQ_PEDIDOS, []);
function salvarPedido(p) {
  const lista = pedidos();
  const i = lista.findIndex((x) => x.id === p.id);
  if (i >= 0) lista[i] = p; else lista.unshift(p);
  gravar(ARQ_PEDIDOS, lista.slice(0, 5000));
}
const acharPedido = (id) => pedidos().find((p) => p.id === id);

// ---------- utilidades --------------------------------------------------------------------

const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const brl = (v) => Number(v).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });
const agora = () => new Date().toISOString();
const soDigitos = (s) => String(s || '').replace(/\D/g, '');

function lerCorpo(req, limite = 100_000) {
  return new Promise((ok, erro) => {
    let txt = '';
    req.on('data', (c) => { txt += c; if (txt.length > limite) { erro(new Error('corpo grande demais')); req.destroy(); } });
    req.on('end', () => {
      const tipo = req.headers['content-type'] || '';
      if (!txt) return ok({});
      if (tipo.includes('application/json')) { try { return ok(JSON.parse(txt)); } catch { return ok({}); } }
      ok(Object.fromEntries(new URLSearchParams(txt)));
    });
    req.on('error', erro);
  });
}
function enviar(res, status, corpo, tipo = 'text/html; charset=utf-8', extra = {}) {
  res.writeHead(status, {
    'Content-Type': tipo,
    'X-Content-Type-Options': 'nosniff',
    'Referrer-Policy': 'same-origin',
    ...extra,
  });
  res.end(corpo);
}
const json = (res, status, obj) => enviar(res, status, JSON.stringify(obj), 'application/json; charset=utf-8');

// Sessão do admin: cookie assinado (HMAC) com validade de 12 h.
function criarSessao() {
  const exp = Date.now() + 12 * 3600 * 1000;
  const sig = crypto.createHmac('sha256', SEGREDO_SESSAO).update(String(exp)).digest('hex');
  return `${exp}.${sig}`;
}
function sessaoValida(req) {
  const m = /(?:^|;\s*)zk_adm=([^;]+)/.exec(req.headers.cookie || '');
  if (!m) return false;
  const [exp, sig] = m[1].split('.');
  if (!exp || !sig || Number(exp) < Date.now()) return false;
  const certo = crypto.createHmac('sha256', SEGREDO_SESSAO).update(exp).digest('hex');
  return sig.length === certo.length && crypto.timingSafeEqual(Buffer.from(sig), Buffer.from(certo));
}
function senhaConfere(s) {
  const a = crypto.createHash('sha256').update(String(s || '')).digest();
  const b = crypto.createHash('sha256').update(ADMIN_SENHA).digest();
  return crypto.timingSafeEqual(a, b);
}

// ---------- Erros dos aparelhos (relatório que os apps mandam) ---------------------------
// Cada app manda pacotes pequenos: aparelho + eventos (usuário, servidor, canal, tipo do erro).
// Guarda só os últimos 5000; nunca recebe senha nem endereço de canal.
const erros = () => ler(ARQ_ERROS, []);
const envioErros = new Map();
function limitarErros(ip) {
  const t = Date.now();
  const lista = (envioErros.get(ip) || []).filter((x) => t - x < 60_000);
  lista.push(t);
  envioErros.set(ip, lista);
  return lista.length > 20;
}
function guardarErros(corpo) {
  const ap = corpo && typeof corpo.aparelho === 'object' ? corpo.aparelho : {};
  const txt = (v, n = 80) => String(v ?? '').slice(0, n);
  const aparelho = { marca: txt(ap.marca, 40), modelo: txt(ap.modelo, 60), android: Number(ap.android) || 0, app: txt(ap.app, 20), versao: txt(ap.versao, 10) };
  const novos = (Array.isArray(corpo?.eventos) ? corpo.eventos : []).slice(0, 20).map((e) => ({
    quando: new Date(Number(e.quando) || Date.now()).toISOString(),
    tipo: txt(e.tipo), detalhe: txt(e.detalhe, 120), usuario: txt(e.usuario, 60), servidor: txt(e.servidor, 40), canal: txt(e.canal), leve: !!e.leve,
    ...aparelho,
  }));
  if (novos.length) gravar(ARQ_ERROS, [...novos.reverse(), ...erros()].slice(0, 5000));
}
// ---------- Diagnósticos (botão "Enviar diagnóstico" do app) -----------------------------
// O cliente toca no botão e chega aqui tudo do aparelho dele (nunca a senha). Você recebe no WhatsApp/Telegram
// com um código, e o cliente vê o mesmo código na tela.
const ARQ_DIAG = path.join(DADOS, 'diagnosticos.json');
const diagnosticos = () => ler(ARQ_DIAG, []);
const envioDiag = new Map();
function guardarDiagnostico(b, ip) {
  const t = Date.now();
  const ultimos = (envioDiag.get(ip) || []).filter((x) => t - x < 10 * 60_000);
  if (ultimos.length >= 5) return null; // no máximo 5 a cada 10 min por aparelho/rede
  ultimos.push(t);
  envioDiag.set(ip, ultimos);
  const txt = (v, n = 120) => String(v ?? '').slice(0, n);
  const codigo = String(1000 + Math.floor(Math.random() * 9000));
  const d = {
    codigo, quando: agora(),
    usuario: txt(b.usuario, 60), servidor: txt(b.servidor, 40), dns: txt(b.dns, 80), internet: txt(b.internet, 20),
    canais: Number(b.canais) || 0, carregamento: txt(b.carregamento, 200), canalAtual: txt(b.canalAtual, 80),
    app: txt(b.app, 20), versao: txt(b.versao, 10), aparelho: txt(b.aparelho, 100), texto: txt(b.texto, 1500),
  };
  gravar(ARQ_DIAG, [d, ...diagnosticos()].slice(0, 500));
  const hora = new Date().toLocaleString('pt-BR', { timeZone: 'America/Sao_Paulo' });
  avisarAdmin(`🩺 *Diagnóstico #${codigo}* — ZarkTV\n👤 ${d.usuario || '—'} · ${d.servidor || '—'}\n🌐 ${d.dns || '—'} · internet ${d.internet || '—'}\n📺 ${d.canais} canais · ${d.carregamento}\n📱 ${d.aparelho} · app ${d.app} (${d.versao})\n🕒 ${hora}`);
  return codigo;
}
function painelDiagnosticos() {
  const lista = diagnosticos().slice(0, 30).map((d) => `<tr><td><b>#${esc(d.codigo)}</b><br><small>${esc(new Date(d.quando).toLocaleString('pt-BR', { timeZone: 'America/Fortaleza' }))}</small></td>
<td>${esc(d.usuario)}<br><small>${esc(d.servidor)} · ${esc(d.dns)}</small></td>
<td>${esc(d.carregamento)}<br><small>${esc(d.canais)} canais · internet ${esc(d.internet)}${d.canalAtual ? ' · assistindo ' + esc(d.canalAtual) : ''}</small></td>
<td>${esc(d.aparelho)}<br><small>app ${esc(d.app)} (${esc(d.versao)})</small><details><summary>Detalhes</summary><pre style="white-space:pre-wrap">${esc(d.texto)}</pre></details></td></tr>`).join('');
  return `<div class="card"><h1>Diagnósticos dos clientes</h1>
<p class="dica">Quando o cliente toca em "Enviar diagnóstico" no app, aparece aqui e chega no seu WhatsApp com o código. Nunca vem a senha.</p>
<table><tr><th>Código</th><th>Cliente</th><th>Situação</th><th>Aparelho</th></tr>${lista || '<tr><td colspan="4">Nenhum diagnóstico recebido ainda.</td></tr>'}</table></div>`;
}

function painelErros() {
  const todos = erros();
  const dia = Date.now() - 24 * 3600_000;
  const hoje = todos.filter((e) => Date.parse(e.quando) > dia);
  const contar = (f) => Object.entries(hoje.reduce((m, e) => { const k = f(e) || '—'; m[k] = (m[k] || 0) + 1; return m; }, {}))
    .sort((a, b) => b[1] - a[1]).slice(0, 8).map(([k, n]) => `<tr><td>${esc(k)}</td><td>${n}</td></tr>`).join('') || '<tr><td colspan="2">Nada nas últimas 24 horas.</td></tr>';
  const ultimos = todos.slice(0, 40).map((e) => `<tr><td>${esc(new Date(e.quando).toLocaleString('pt-BR', { timeZone: 'America/Fortaleza' }))}</td><td>${esc(e.usuario)}<br><small>${esc(e.servidor)}</small></td><td>${esc(e.canal)}</td><td>${esc(e.tipo)}<br><small>${esc(e.detalhe)}</small></td><td>${esc(e.marca)} ${esc(e.modelo)}<br><small>Android ${esc(e.android)} · app ${esc(e.app)} (${esc(e.versao)})${e.leve ? ' · fraco' : ''}</small></td></tr>`).join('');
  return `<div class="card"><h1>Erros dos aparelhos</h1>
<p>${hoje.length} erro(s) nas últimas 24 horas. Os apps mandam sozinhos quando um canal ou filme não abre ou demora mais de 10 segundos.</p>
<h2>Por tipo</h2><table>${contar((e) => e.tipo)}</table>
<h2>Por canal</h2><table>${contar((e) => e.canal)}</table>
<h2>Por servidor</h2><table>${contar((e) => e.servidor)}</table>
<h2>Por aparelho</h2><table>${contar((e) => `${e.marca} ${e.modelo}`.trim())}</table>
<h2>Últimos</h2><table><tr><th>Quando</th><th>Cliente</th><th>Canal</th><th>Erro</th><th>Aparelho</th></tr>${ultimos || '<tr><td colspan="5">Nenhum erro recebido ainda.</td></tr>'}</table>
<form method="post" action="/checkout/admin/erros/limpar"><button class="btn cinza">Limpar relatório</button></form></div>`;
}

// ---------- Uma tela por conta (uso simultâneo) ------------------------------------------
// Cada app avisa a cada ~45 s enquanto está tocando: usuário, servidor, id do aparelho, modelo e
// quando começou a assistir. Se a mesma conta estiver tocando em 2 aparelhos, um deles para.
const sessoes = new Map(); // "servidor|usuario" -> Map(aparelho -> { modelo, inicio, visto })
function verificarSessao(b, modo) {
  const usuario = String(b.usuario || '').trim().toLowerCase().slice(0, 60);
  const aparelho = String(b.aparelho || '').slice(0, 80);
  if (!usuario || !aparelho || modo === 'livre') return { ok: true };
  const chave = String(b.servidor || '').toLowerCase().slice(0, 40) + '|' + usuario;
  const agora = Date.now();
  const lista = sessoes.get(chave) || new Map();
  for (const [id, x] of lista) if (agora - x.visto > 100_000) lista.delete(id);
  const anterior = lista.get(aparelho);
  const inicio = Number(b.inicio) || anterior?.inicio || agora;
  lista.set(aparelho, { modelo: String(b.modelo || '').slice(0, 60), inicio, visto: agora });
  sessoes.set(chave, lista);
  if (lista.size < 2) return { ok: true };
  const ordem = [...lista.entries()].sort((a, b2) => (modo === 'primeiro' ? a[1].inicio - b2[1].inicio : b2[1].inicio - a[1].inicio));
  const [vencedor, dados] = ordem[0];
  if (vencedor === aparelho) return { ok: true };
  return { ok: false, outro: dados.modelo || 'outro aparelho', modo };
}
function painelTelas(c) {
  const agora = Date.now();
  const emUso = [...sessoes.entries()].map(([k, l]) => [k, [...l.values()].filter((x) => agora - x.visto < 100_000)]).filter(([, l]) => l.length > 0);
  const linhas = emUso.map(([k, l]) => `<tr><td>${esc(k.split('|')[1])}</td><td>${esc(k.split('|')[0])}</td><td>${l.map((x) => esc(x.modelo)).join(', ')}</td></tr>`).join('');
  const op = (v, t) => `<option value="${v}" ${c.telas === v ? 'selected' : ''}>${t}</option>`;
  return `<form class="card" method="post" action="/checkout/admin/telas"><h1>Uma tela por conta</h1>
<p>Se a mesma conta estiver assistindo em 2 aparelhos ao mesmo tempo:</p>
<select name="telas">${op('novo', 'O último que abriu assiste (o outro para)')}${op('primeiro', 'Quem já estava assistindo continua (o novo não abre)')}${op('livre', 'Liberado (pode usar em vários ao mesmo tempo)')}</select>
<button>Salvar</button>
<h2>Assistindo agora</h2><table><tr><th>Cliente</th><th>Servidor</th><th>Aparelho(s)</th></tr>${linhas || '<tr><td colspan="3">Ninguém assistindo agora.</td></tr>'}</table></form>`;
}

// Limite simples: no máximo 10 pedidos por IP a cada 10 minutos.
const tentativas = new Map();
function limitar(ip) {
  const t = Date.now();
  const lista = (tentativas.get(ip) || []).filter((x) => t - x < 600_000);
  lista.push(t);
  tentativas.set(ip, lista);
  return lista.length > 10;
}
const ipDe = (req) => (req.headers['x-forwarded-for'] || '').split(',')[0].trim() || req.socket.remoteAddress;

// ---------- WhatsApp (Evolution API) ----------------------------------------------------

async function whats(numero, texto) {
  const w = config().whats;
  if (!w.url || !w.apikey || !w.instancia || !numero) return;
  try {
    await fetch(`${w.url.replace(/\/$/, '')}/message/sendText/${encodeURIComponent(w.instancia)}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', apikey: w.apikey },
      body: JSON.stringify({ number: soDigitos(numero), text: texto }),
      signal: AbortSignal.timeout(10_000),
    });
  } catch (e) {
    console.error('WhatsApp não enviado:', e.message);
  }
}

// ---------- gateways -------------------------------------------------------------------

// Pix na própria chave (padrão do Banco Central, "BR Code" estático com valor).
function campo(id, valor) { return id + String(valor.length).padStart(2, '0') + valor; }
function crc16(t) {
  let c = 0xffff;
  for (const b of Buffer.from(t, 'utf8')) {
    c ^= b << 8;
    for (let i = 0; i < 8; i++) c = c & 0x8000 ? ((c << 1) ^ 0x1021) & 0xffff : (c << 1) & 0xffff;
  }
  return c.toString(16).toUpperCase().padStart(4, '0');
}
const semAcento = (t, n) => String(t || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^A-Za-z0-9 ]/g, '').toUpperCase().trim().slice(0, n);
function brCode(chave, nome, cidade, valor, txid) {
  let chaveLimpa = String(chave).trim();
  // Telefone sem +55 vira +55…; CPF/CNPJ só números.
  if (/^\(?\d{2}\)?\s?9?\d{4}-?\d{4}$/.test(chaveLimpa)) chaveLimpa = '+55' + chaveLimpa.replace(/\D/g, '');
  else if (/^[\d.\-\/]+$/.test(chaveLimpa)) chaveLimpa = chaveLimpa.replace(/\D/g, '');
  const conta = campo('00', 'br.gov.bcb.pix') + campo('01', chaveLimpa);
  let t = campo('00', '01') + campo('26', conta) + campo('52', '0000') + campo('53', '986') +
    campo('54', Number(valor).toFixed(2)) + campo('58', 'BR') + campo('59', semAcento(nome, 25) || 'ZARKTV') +
    campo('60', semAcento(cidade, 15) || 'BRASIL') + campo('62', campo('05', String(txid).replace(/[^A-Za-z0-9]/g, '').slice(0, 25) || '***')) + '6304';
  return t + crc16(t);
}
let QR = null;
try { QR = require('qrcode'); } catch (e) { console.error('Pacote qrcode não instalado: a página do checkout mostra só o Copia e Cola.'); }
async function criarPixChave(cfg, p) {
  if (!cfg.pixChave) throw new Error('Chave Pix não cadastrada no admin.');
  const copia = brCode(cfg.pixChave, cfg.pixNome, cfg.pixCidade, p.valor, p.id);
  let qr = '';
  if (QR) qr = (await QR.toDataURL(copia, { margin: 1, width: 360 })).split(',')[1];
  return { pixCopiaCola: copia, pixQrBase64: qr, manual: true };
}

async function criarPixMercadoPago(cfg, p) {
  if (!cfg.mpToken) throw new Error('Mercado Pago sem token configurado no admin.');
  const r = await fetch('https://api.mercadopago.com/v1/payments', {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${cfg.mpToken}`,
      'Content-Type': 'application/json',
      'X-Idempotency-Key': p.id,
    },
    body: JSON.stringify({
      transaction_amount: Number(p.valor),
      description: `ZarkTV ${p.planoNome} - ${p.usuario}`,
      payment_method_id: 'pix',
      external_reference: p.id,
      notification_url: `${cfg.urlPublica}/checkout/webhook/mercadopago`,
      date_of_expiration: new Date(Date.now() + 30 * 60 * 1000).toISOString().replace('Z', '-00:00'),
      payer: { email: cfg.mpEmailPagador || 'cliente@zarktvqx.cfd' },
    }),
    signal: AbortSignal.timeout(20_000),
  });
  const d = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error('Mercado Pago recusou: ' + (d.message || r.status));
  const t = d.point_of_interaction?.transaction_data || {};
  return { gatewayId: String(d.id), pixCopiaCola: t.qr_code, pixQrBase64: t.qr_code_base64, linkPagamento: t.ticket_url };
}

async function statusMercadoPago(cfg, gatewayId) {
  const r = await fetch(`https://api.mercadopago.com/v1/payments/${encodeURIComponent(gatewayId)}`, {
    headers: { Authorization: `Bearer ${cfg.mpToken}` },
    signal: AbortSignal.timeout(15_000),
  });
  const d = await r.json().catch(() => ({}));
  return { pago: d.status === 'approved', status: d.status, ref: d.external_reference };
}

async function criarLinkInfinitePay(cfg, p) {
  if (!cfg.ipHandle) throw new Error('InfinitePay sem InfiniteTag configurada no admin.');
  const r = await fetch('https://api.checkout.infinitepay.io/links', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      handle: cfg.ipHandle.replace(/^\$/, ''),
      order_nsu: p.id,
      redirect_url: `${cfg.urlPublica}/checkout/pedido/${p.id}`,
      webhook_url: `${cfg.urlPublica}/checkout/webhook/infinitepay`,
      items: [{ quantity: 1, price: Math.round(Number(p.valor) * 100), description: `ZarkTV ${p.planoNome} - ${p.usuario}` }],
    }),
    signal: AbortSignal.timeout(20_000),
  });
  const d = await r.json().catch(() => ({}));
  if (!r.ok || !d.url) throw new Error('InfinitePay recusou: ' + (d.message || r.status));
  return { linkPagamento: d.url };
}

async function conferirInfinitePay(cfg, dados) {
  try {
    const r = await fetch('https://api.checkout.infinitepay.io/payment_check', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        handle: cfg.ipHandle.replace(/^\$/, ''),
        order_nsu: dados.order_nsu,
        transaction_nsu: dados.transaction_nsu,
        slug: dados.slug || dados.invoice_slug,
      }),
      signal: AbortSignal.timeout(15_000),
    });
    const d = await r.json().catch(() => ({}));
    return d.paid === true;
  } catch {
    return null; // não deu para conferir
  }
}

// ---------- pedido pago ----------------------------------------------------------------

async function marcarPago(p, origem) {
  if (p.status === 'pago') return;
  p.status = 'pago';
  p.pagoEm = agora();
  p.origemPagamento = origem;
  salvarPedido(p);
  const cfg = config();
  await whats(cfg.whats.numeroAdmin,
    `✅ *PIX PAGO* — ZarkTV\n👤 Usuário: ${p.usuario}\n🖥️ Servidor: ${p.servidor}\n📦 Plano: ${p.planoNome} (${p.dias} dias)\n💰 ${brl(p.valor)}\n🧾 Pedido: ${p.id}\n${cfg.renovacaoUrl ? '🔄 Renovação automática enviada.' : '👉 Renove o cliente no painel.'}`);
  if (cfg.whats.avisarCliente && p.whatsapp) {
    await whats(p.whatsapp, `✅ Recebemos seu pagamento do ZarkTV (${p.planoNome}). Obrigado! Seu acesso será renovado em instantes.`);
  }
  if (cfg.renovacaoUrl) {
    try {
      await fetch(cfg.renovacaoUrl, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ usuario: p.usuario, servidor: p.servidor, dias: p.dias, pedido: p.id, valor: p.valor }),
        signal: AbortSignal.timeout(15_000),
      });
    } catch (e) {
      console.error('Renovação automática falhou:', e.message);
    }
  }
}

// ---------- páginas ------------------------------------------------------------------

const CSS = `
*{box-sizing:border-box}body{margin:0;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:#0b0b0b;color:#f2f2f2;min-height:100vh;
background-image:radial-gradient(ellipse at top,#3a0609 0,#0b0b0b 60%)}
.wrap{max-width:460px;margin:0 auto;padding:24px 16px}.wrap.larga{max-width:1000px}
.logo{font-weight:800;font-size:28px;text-align:center;margin:8px 0 18px}.logo b{color:#e50914}
.card{background:#151515cc;border:1px solid #ffffff1f;border-radius:16px;padding:20px;margin-bottom:14px}
h1{font-size:20px;margin:0 0 6px}h2{font-size:16px;margin:18px 0 8px}p{color:#b9b9b9;margin:4px 0 12px;line-height:1.45}
label{display:block;font-size:13px;color:#b9b9b9;margin:10px 0 4px}
input,select,textarea{width:100%;padding:12px;border-radius:10px;border:1px solid #333;background:#0f0f0f;color:#fff;font-size:15px}
.planos{display:grid;gap:10px}.plano{display:flex;align-items:center;justify-content:space-between;padding:14px;border-radius:12px;border:2px solid #2a2a2a;background:#111;cursor:pointer}
.plano input{width:auto;margin-right:10px}.plano:has(input:checked){border-color:#e50914;background:#1d0a0b}.preco{font-weight:800;font-size:18px}
button,.btn{display:inline-block;width:100%;padding:14px;border:0;border-radius:12px;background:#e50914;color:#fff;font-weight:700;font-size:16px;cursor:pointer;text-align:center;text-decoration:none;margin-top:14px}
.btn.cinza{background:#2a2a2a}.pequeno{width:auto;padding:8px 12px;font-size:13px;margin:0}
.qr{background:#fff;border-radius:12px;padding:12px;display:block;margin:10px auto;width:240px;height:240px}
.ok{color:#3ddc84;font-weight:700}.pend{color:#ffb020;font-weight:700}.erro{color:#ff6b6b}
table{width:100%;border-collapse:collapse;font-size:13px}th,td{padding:8px;border-bottom:1px solid #222;text-align:left;vertical-align:top}
.linha{display:grid;grid-template-columns:2fr 1fr 1fr auto;gap:8px;align-items:end}
.dica{font-size:12px;color:#888}`;

function pagina(titulo, corpo, larga = false) {
  return `<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${esc(titulo)}</title><style>${CSS}</style></head><body><div class="wrap${larga ? ' larga' : ''}">
<div class="logo">▶ Zark<b>TV</b></div>${corpo}</div></body></html>`;
}

function paginaCheckout(q) {
  const cfg = config();
  const servidores = cfg.servidores.map((s) => `<option ${s === q.servidor ? 'selected' : ''}>${esc(s)}</option>`).join('');
  const planos = cfg.planos.map((p, i) => `<label class="plano"><span><input type="radio" name="plano" value="${esc(p.id)}" ${i === 0 ? 'checked' : ''}>${esc(p.nome)} <span class="dica">· ${p.dias} dias</span></span><span class="preco">${brl(p.valor)}</span></label>`).join('');
  return pagina('Renovar ZarkTV', `
<form class="card" method="post" action="/checkout/pedido">
  <h1>Renovar meu acesso</h1><p>Escolha o plano e pague no Pix.${cfg.gateway === 'chave' ? ' Depois envie o comprovante no WhatsApp.' : ' A liberação é automática após o pagamento.'}</p>
  <label>Seu usuário do ZarkTV</label><input name="usuario" required maxlength="60" value="${esc(q.usuario)}" autocomplete="username">
  <label>Servidor</label><select name="servidor">${servidores}</select>
  <label>Seu WhatsApp (opcional, para receber a confirmação)</label><input name="whatsapp" inputmode="tel" maxlength="20" placeholder="(85) 9 9999-9999">
  <h2>Plano</h2><div class="planos">${planos}</div>
  <button type="submit">Pagar com Pix</button>
</form>
<a class="btn cinza" href="${esc(cfg.suporte)}">Falar com o suporte</a>`);
}

function paginaPedido(p) {
  const cfg = config();
  if (p.status === 'pago') {
    return pagina('Pagamento confirmado', `<div class="card" style="text-align:center"><h1 class="ok">✅ Pagamento confirmado!</h1>
<p>Recebemos ${brl(p.valor)} do plano ${esc(p.planoNome)} para o usuário <b>${esc(p.usuario)}</b>. Seu acesso será renovado em instantes.</p>
<a class="btn cinza" href="${esc(cfg.suporte)}">Falar com o suporte</a></div>`);
  }
  const pix = p.pixCopiaCola ? `
${p.pixQrBase64 ? `<img class="qr" alt="QR Code Pix" src="data:image/png;base64,${esc(p.pixQrBase64)}">` : ''}
<label>Pix copia e cola</label><textarea id="cc" rows="4" readonly>${esc(p.pixCopiaCola)}</textarea>
<button type="button" onclick="navigator.clipboard.writeText(document.getElementById('cc').value).then(()=>this.textContent='Copiado! ✅')">Copiar código Pix</button>` :
    p.linkPagamento ? `<a class="btn" href="${esc(p.linkPagamento)}">Abrir pagamento Pix</a>` : '<p class="erro">Não foi possível gerar o Pix.</p>';
  return pagina('Pague com Pix', `<div class="card" style="text-align:center">
<h1>Pague com Pix</h1><p>${esc(p.planoNome)} · usuário <b>${esc(p.usuario)}</b> · servidor ${esc(p.servidor)}</p>
<div class="preco" style="font-size:28px">${brl(p.valor)}</div>${pix}
${p.manual
    ? `<p style="margin-top:14px">Depois de pagar, envie o comprovante para liberarmos o seu acesso.</p>
<a class="btn" href="${esc(cfg.suporte)}?text=${encodeURIComponent(`Olá! Paguei o Pix do ZarkTV.\nUsuário: ${p.usuario} (${p.servidor})\nPlano: ${p.planoNome} · ${brl(p.valor)}\nPedido: ${p.id}`)}">Enviar comprovante no WhatsApp</a>`
    : `<p id="st" class="pend" style="margin-top:14px">⏳ Aguardando pagamento…</p>`}</div>
<a class="btn cinza" href="${esc(cfg.suporte)}">Falar com o suporte</a>
<script>
setInterval(async()=>{try{const r=await fetch('/checkout/api/pedido/${encodeURIComponent(p.id)}');const d=await r.json();
if(d.status==='pago'){location.reload()}}catch(e){}},5000);
</script>`);
}

function paginaLogin(erro) {
  return pagina('Admin do checkout', `<form class="card" method="post" action="/checkout/admin/login">
<h1>Admin do checkout</h1>${erro ? `<p class="erro">${esc(erro)}</p>` : ''}
<label>Senha</label><input type="password" name="senha" required autofocus><button>Entrar</button></form>`);
}

function paginaAdmin(msg, canaisJogoHtml = '') {
  const c = config();
  const lista = pedidos().slice(0, 100);
  const planos = c.planos.map((p, i) => `<div class="linha">
<div><label>Nome</label><input name="plano_nome_${i}" value="${esc(p.nome)}"></div>
<div><label>Dias</label><input name="plano_dias_${i}" type="number" value="${p.dias}"></div>
<div><label>Valor (R$)</label><input name="plano_valor_${i}" type="number" step="0.01" value="${p.valor}"></div><div></div></div>`).join('');
  const linhas = lista.map((p) => `<tr><td>${esc(new Date(p.criadoEm).toLocaleString('pt-BR', { timeZone: 'America/Fortaleza' }))}</td>
<td><b>${esc(p.usuario)}</b><br><span class="dica">${esc(p.servidor)} · ${esc(p.whatsapp || '')}</span></td><td>${esc(p.planoNome)}<br>${brl(p.valor)}</td>
<td>${esc(p.gateway)}</td><td class="${p.status === 'pago' ? 'ok' : 'pend'}">${esc(p.status)}</td>
<td>${p.status !== 'pago' ? `<form method="post" action="/checkout/admin/pago"><input type="hidden" name="id" value="${esc(p.id)}"><button class="pequeno">Marcar pago</button></form>` : ''}</td></tr>`).join('');
  return pagina('Admin do checkout', `
${msg ? `<div class="card ok">${esc(msg)}</div>` : ''}
<form class="card" method="post" action="/checkout/admin/config">
<h1>Checkout Pix — configuração</h1>
<p>Link para os clientes: <b>${esc(c.urlPublica)}/checkout?usuario=NOME&amp;servidor=Club</b></p>
<label>Gateway de pagamento</label><select name="gateway">
<option value="chave" ${c.gateway === 'chave' ? 'selected' : ''}>Minha chave Pix (cliente manda o comprovante no WhatsApp)</option>
<option value="mercadopago" ${c.gateway === 'mercadopago' ? 'selected' : ''}>Mercado Pago (QR Code Pix na própria página)</option>
<option value="infinitepay" ${c.gateway === 'infinitepay' ? 'selected' : ''}>InfinitePay (página de pagamento da InfinitePay)</option></select>
<h2>Minha chave Pix</h2>
<label>Chave Pix (CPF, CNPJ, e-mail, telefone ou chave aleatória)</label><input name="pixChave" value="${esc(c.pixChave || '')}">
<label>Nome do recebedor (como está no banco)</label><input name="pixNome" maxlength="25" value="${esc(c.pixNome || '')}">
<label>Cidade</label><input name="pixCidade" maxlength="15" value="${esc(c.pixCidade || '')}">
<h2>Mercado Pago</h2>
<label>Access Token de produção (APP_USR-…)</label><input name="mpToken" type="password" placeholder="${c.mpToken ? '•••••••• (salvo — deixe vazio para manter)' : 'APP_USR-...'}">
<label>E-mail do pagador padrão</label><input name="mpEmailPagador" value="${esc(c.mpEmailPagador)}">
<h2>InfinitePay</h2>
<label>InfiniteTag (sem o $)</label><input name="ipHandle" value="${esc(c.ipHandle)}">
<h2>Planos</h2>${planos}
<p class="dica">Deixe o nome vazio para apagar um plano. Linha extra para criar um novo:</p>
<div class="linha"><div><input name="plano_nome_${c.planos.length}" placeholder="Novo plano"></div>
<div><input name="plano_dias_${c.planos.length}" type="number" placeholder="30"></div>
<div><input name="plano_valor_${c.planos.length}" type="number" step="0.01" placeholder="30.00"></div><div></div></div>
<label>Servidores (separados por vírgula)</label><input name="servidores" value="${esc(c.servidores.join(', '))}">
<h2>Avisos no WhatsApp (Evolution API)</h2>
<label>URL da Evolution</label><input name="w_url" value="${esc(c.whats.url)}" placeholder="https://api.rstvquix.com">
<label>API key</label><input name="w_apikey" type="password" placeholder="${c.whats.apikey ? '•••••••• (salva — deixe vazio para manter)' : ''}">
<label>Instância</label><input name="w_instancia" value="${esc(c.whats.instancia)}">
<label>Seu número (recebe os avisos)</label><input name="w_numero" value="${esc(c.whats.numeroAdmin)}">
<label><input type="checkbox" name="w_cliente" style="width:auto" ${c.whats.avisarCliente ? 'checked' : ''}> Avisar o cliente quando pagar</label>
<h2>Outros</h2>
<label>Endereço público do painel</label><input name="urlPublica" value="${esc(c.urlPublica)}">
<label>Link do suporte</label><input name="suporte" value="${esc(c.suporte)}">
<label>URL de renovação automática (opcional — ZarkPlay Gestor)</label><input name="renovacaoUrl" value="${esc(c.renovacaoUrl)}">
<button>Salvar configuração</button></form>
${painelMotorEsportivo()}
${painelMonitor()}
${painelTelas(c)}
${painelDiagnosticos()}
${painelErros()}
${canaisJogoHtml}
${painelExtras()}
<div class="card"><h1>Pedidos</h1><table><tr><th>Data</th><th>Cliente</th><th>Plano</th><th>Gateway</th><th>Status</th><th></th></tr>${linhas || '<tr><td colspan="6">Nenhum pedido ainda.</td></tr>'}</table></div>
<form method="post" action="/checkout/admin/sair"><button class="btn cinza">Sair</button></form>`, true);
}

// ---------- Monitor de servidores ------------------------------------------------------
// A cada 5 min testa cada servidor/DNS do Web Play (config.json) e, com a conta de teste, se o vídeo sai.
// Avisa no WhatsApp quando cai e quando volta. /checkout/api/status mostra o resultado para os apps.

const ARQ_MONITOR = path.join(DADOS, 'monitor.json');
const CONFIG_WEB = process.env.CONFIG_WEB || 'http://tv.zarktvqx.cfd/config.json';
const monitorPadrao = { contas: {}, status: {}, ultimo: '', avisoApps: false, avisos: {} }; // avisos: { Five: 'texto manual' } // contas: { Club: { usuario, senha } }
const monitor = () => ({ ...monitorPadrao, ...ler(ARQ_MONITOR, {}) });

async function tempo(fn) { const t = Date.now(); try { const r = await fn(); return { ok: r !== false, ms: Date.now() - t }; } catch (e) { return { ok: false, ms: Date.now() - t, erro: e.name === 'TimeoutError' ? 'não respondeu' : (e.message || 'erro') }; } }

async function testarDns(dns) {
  const base = dns.replace(/\/+$/, '');
  return tempo(async () => {
    const r = await fetch(base + '/player_api.php', { signal: AbortSignal.timeout(8000), redirect: 'manual' });
    await r.body?.cancel();
    return r.status < 500 || r.status === 512;
  });
}

// Com a conta de teste: login, pega um canal e baixa os primeiros bytes do vídeo.
async function testarVideo(dns, conta) {
  const base = dns.replace(/\/+$/, '');
  const q = `username=${encodeURIComponent(conta.usuario)}&password=${encodeURIComponent(conta.senha)}`;
  return tempo(async () => {
    const cats = await (await fetch(`${base}/player_api.php?${q}&action=get_live_categories`, { signal: AbortSignal.timeout(10000) })).json();
    const cat = Array.isArray(cats) && cats[0] ? cats[0].category_id : null;
    if (!cat) throw new Error('login da conta de teste não funcionou');
    const lista = await (await fetch(`${base}/player_api.php?${q}&action=get_live_streams&category_id=${encodeURIComponent(cat)}`, { signal: AbortSignal.timeout(10000) })).json();
    const canal = Array.isArray(lista) && lista[0];
    if (!canal) throw new Error('sem canais na conta de teste');
    const r = await fetch(`${base}/live/${encodeURIComponent(conta.usuario)}/${encodeURIComponent(conta.senha)}/${canal.stream_id}.ts`,
      { signal: AbortSignal.timeout(10000), headers: { 'User-Agent': 'VLC/3.0.20 LibVLC/3.0.20' } });
    if (!r.ok) { await r.body?.cancel(); throw new Error('vídeo recusado (HTTP ' + r.status + ')'); }
    const leitor = r.body.getReader();
    const { value } = await leitor.read();
    await leitor.cancel();
    if (!value || !value.length) throw new Error('vídeo sem dados');
    return true;
  });
}

// Teste leve (sem usuário e senha) a cada 1 minuto: o DNS responde ao player_api.php?
// Teste do vídeo (com a conta de teste) a cada 5 minutos. Só avisa "caiu" depois de 3 testes
// seguidos com falha (evita alarme falso por uma piscada) e "voltou" no primeiro teste bom.
const FALHAS_PARA_AVISAR = 3;
let verificando = false;
let rodadas = 0;
async function verificarServidores(forcarVideo = false) {
  if (verificando) return;
  verificando = true;
  const comVideo = forcarVideo || rodadas % 5 === 0;
  rodadas++;
  try {
    const cfgWeb = await (await fetch(CONFIG_WEB, { signal: AbortSignal.timeout(10000) })).json();
    const lista = (cfgWeb.servidores || cfgWeb.servers || []).map((s) => ({ nome: s.nome || s.name || s.id, dns: (s.dns || s.urls || []).filter(Boolean) }));
    const m = monitor();
    const novo = {};
    for (const sv of lista) {
      const dnsRes = await Promise.all(sv.dns.slice(0, 6).map(async (d) => ({ dns: d, ...(await testarDns(d)) })));
      const algumDns = dnsRes.some((x) => x.ok);
      const antes = m.status[sv.nome];
      const conta = m.contas[sv.nome];
      let video = antes?.video || null;
      if (conta && conta.usuario && (comVideo || !video)) {
        const dnsBom = dnsRes.find((x) => x.ok)?.dns || sv.dns[0];
        video = dnsBom ? { dns: dnsBom, ...(await testarVideo(dnsBom, conta)) } : { ok: false, erro: 'nenhum DNS respondeu' };
      }
      if (!conta || !conta.usuario) video = null;
      const testeOk = algumDns && (video ? video.ok : true);
      const falhas = testeOk ? 0 : (antes?.falhas || 0) + 1;
      // O estado "no ar"/"fora do ar" só muda para fora depois de FALHAS_PARA_AVISAR testes ruins seguidos.
      const ok = testeOk ? true : (antes && antes.ok && falhas < FALHAS_PARA_AVISAR ? true : false);
      novo[sv.nome] = { ok, falhas, dns: dnsRes, video, em: agora(), desde: antes?.ok === ok ? (antes?.desde || agora()) : agora() };
      const hora = new Date().toLocaleString('pt-BR', { timeZone: 'America/Sao_Paulo' });
      if (antes && antes.ok && !ok) {
        const motivo = !algumDns ? 'nenhum DNS respondeu' : (video?.erro || 'o vídeo não sai');
        avisarAdmin(`🔴 *Servidor ${sv.nome} fora do ar* — ZarkTV\n${motivo}\n(${FALHAS_PARA_AVISAR} testes seguidos, 1 por minuto)\n🕒 ${hora}`);
      } else if (antes && !antes.ok && ok) {
        avisarAdmin(`🟢 *Servidor ${sv.nome} voltou* — ZarkTV\n🕒 ${hora}`);
      }
    }
    gravar(ARQ_MONITOR, { ...monitor(), status: novo, ultimo: agora() });
  } catch (e) {
    console.error('Monitor:', e.message);
  } finally {
    verificando = false;
  }
}
setTimeout(verificarServidores, 15_000);
setInterval(verificarServidores, 60_000);

// ---- Vídeo não sai para os clientes (sem conta de teste): usa os relatórios de erro dos próprios apps ----
// Se vários clientes DIFERENTES do mesmo servidor tiverem canal/filme sem abrir em poucos minutos, o servidor
// está no ar mas não entrega o vídeo. Não conta demora nem travadinha, só "não abriu".
const JANELA_CLIENTES_MIN = 5;
const ERROS_IGNORADOS = /^(Abertura lenta|Travada|App fechou sozinho)/i;
function clientesComFalha() {
  const desde = Date.now() - JANELA_CLIENTES_MIN * 60_000;
  const por = {};
  for (const e of erros()) {
    if (!(Date.parse(e.quando) >= desde)) continue;
    if (!e.servidor || !e.usuario || ERROS_IGNORADOS.test(e.tipo || '')) continue;
    (por[e.servidor] ||= new Set()).add(e.usuario.toLowerCase());
  }
  return Object.fromEntries(Object.entries(por).map(([n, set]) => [n, set.size]));
}
function verificarClientes() {
  try {
    const m = monitor();
    const minimo = Math.max(2, Number(m.minimoClientes) || 5);
    const contagem = clientesComFalha();
    const antes = m.clientes || {};
    const novo = {};
    const hora = new Date().toLocaleString('pt-BR', { timeZone: 'America/Sao_Paulo' });
    for (const nome of new Set([...Object.keys(antes), ...Object.keys(contagem)])) {
      const n = contagem[nome] || 0;
      const a = antes[nome] || { alerta: false, zeradoDesde: 0 };
      if (!a.alerta && n >= minimo) {
        novo[nome] = { alerta: true, n, desde: agora(), zeradoDesde: 0 };
        avisarAdmin(`🟠 *${nome}: vídeo não está saindo para os clientes* — ZarkTV\n${n} clientes diferentes com canal/filme sem abrir nos últimos ${JANELA_CLIENTES_MIN} min\n🕒 ${hora}`);
      } else if (a.alerta) {
        // Normalizou: 10 minutos seguidos sem nenhum cliente com falha.
        const zeradoDesde = n === 0 ? (a.zeradoDesde || Date.now()) : 0;
        if (zeradoDesde && Date.now() - zeradoDesde >= 10 * 60_000) {
          novo[nome] = { alerta: false, n: 0 };
          avisarAdmin(`🟢 *${nome}: vídeo voltou ao normal para os clientes* — ZarkTV\n🕒 ${hora}`);
        } else novo[nome] = { ...a, n, zeradoDesde };
      } else if (n > 0) novo[nome] = { alerta: false, n };
    }
    gravar(ARQ_MONITOR, { ...monitor(), clientes: novo });
  } catch (e) {
    console.error('Monitor (clientes):', e.message);
  }
}
setInterval(verificarClientes, 60_000);

/** Aviso de servidor caiu/voltou: WhatsApp (Evolution) e, se configurado, Telegram. */
function avisarAdmin(texto) {
  const cfg = config();
  whats(cfg.whats.numeroAdmin, texto);
  telegram(texto);
}

async function telegram(texto) {
  const t = monitor().telegram || {};
  if (!t.token || !t.chatId) return false;
  try {
    const r = await fetch(`https://api.telegram.org/bot${t.token}/sendMessage`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ chat_id: t.chatId, text: texto.replace(/\*/g, '') }),
      signal: AbortSignal.timeout(10_000),
    });
    return r.ok;
  } catch (e) {
    console.error('Telegram não enviado:', e.message);
    return false;
  }
}

function painelMotorEsportivo() {
  if (!motor) return '<div class="card"><h1>Motor esportivo</h1><p class="erro">Arquivo esportes.js não encontrado: rode o instalar.sh de novo.</p></div>';
  const on = motorLigado();
  const h = motor.saude();
  const linhas = h.ligas.map((l) => `<tr><td>${esc(l.nome)}</td><td>${l.ultimoOk ? esc(new Date(l.ultimoOk).toLocaleString('pt-BR', { timeZone: 'America/Fortaleza' })) : '—'}</td><td>${l.erro ? '<span class="erro">' + esc(l.erro) + '</span>' : (l.ultimoOk ? '<span class="ok">ok</span>' : '—')}</td><td>${on ? l.intervaloSeg + ' s' : '—'}</td></tr>`).join('');
  return `<div class="card"><h1>Motor esportivo (teste)</h1>
<p class="dica">Busca os jogos uma vez só para todos os apps. Enquanto estiver desligado, nada muda: os apps continuam como hoje.
API: <code>/checkout/api/sports/v1/matches</code> · <code>/health</code></p>
<p>Situação: <b>${on ? 'ligado' : 'desligado'}</b> · ${h.jogosEmCache} jogos em cache · consultas à ESPN na última hora: ${h.consultasExternas.ultimaHora} · respostas aos apps: ${h.api.respostas} (${h.api.naoModificado304} sem mudança)</p>
${on ? `<table><tr><th>Campeonato</th><th>Última atualização</th><th>Fonte</th><th>Intervalo</th></tr>${linhas}</table>` : ''}
${on ? '<p><a class="btn" href="/checkout/admin/esportes">Abrir controle esportivo</a></p>' : ''}
<form method="post" action="/checkout/admin/esportes"><input type="hidden" name="ligar" value="${on ? '0' : '1'}"><button class="btn ${on ? 'cinza' : ''}">${on ? 'Desligar motor esportivo' : 'Ligar motor esportivo'}</button></form></div>`;
}

function painelMonitor() {
  const m = monitor();
  const nomes = Object.keys(m.status).length ? Object.keys(m.status) : config().servidores;
  const linhas = nomes.map((n) => {
    const st = m.status[n];
    const dns = (st?.dns || []).map((d) => `<div class="dica">${d.ok ? '🟢' : '🔴'} ${esc(d.dns)} ${d.ok ? `· ${d.ms} ms` : `· ${esc(d.erro || 'falhou')}`}</div>`).join('');
    const cl = m.clientes?.[n];
    const clientes = `<div class="dica">${cl?.alerta ? '🟠' : '🟢'} Clientes com canal sem abrir (últimos ${JANELA_CLIENTES_MIN} min): ${cl?.n || 0}${cl?.alerta ? ' — alerta ativo' : ''}</div>`;
    const video = (st?.video ? `<div class="dica">${st.video.ok ? '🟢 Vídeo saindo (conta de teste)' : '🔴 Vídeo: ' + esc(st.video.erro || 'não sai')}</div>` : '') + clientes;
    return `<tr><td><b>${esc(n)}</b><br>${st ? (st.ok ? '<span class="ok">No ar</span>' : '<span class="erro">Fora do ar</span>') : 'Aguardando teste'}</td><td>${dns}${video}</td></tr>`;
  }).join('');
  const contas = nomes.map((n) => `<div class="linha"><div><label>${esc(n)} — usuário de teste</label><input name="u_${esc(n)}" value="${esc(m.contas[n]?.usuario || '')}"></div>
<div><label>Senha</label><input name="p_${esc(n)}" type="password" placeholder="${m.contas[n]?.senha ? '•••• (salva)' : ''}"></div><div></div><div></div></div>`).join('');
  return `<div class="card"><h1>Monitor de servidores</h1><p class="dica">Testa os DNS a cada 1 minuto, sem usuário e senha, e o vídeo a cada 5 minutos com a conta de teste${m.ultimo ? ' · último teste: ' + esc(m.ultimo) : ''}. Avisa no seu WhatsApp${m.telegram?.token ? ' e no Telegram' : ''} quando um servidor cai (depois de 3 testes seguidos com falha) e quando volta.</p>
<table><tr><th>Servidor</th><th>Detalhes</th></tr>${linhas}</table>
<form method="post" action="/checkout/admin/monitor/aviso"><p>Aviso nos apps: <b>${m.avisoApps ? 'ligado' : 'desligado'}</b> — quando ligado, o cliente vê "Servidor em manutenção" no meio da tela se o servidor dele cair.</p>
<input type="hidden" name="ligar" value="${m.avisoApps ? '0' : '1'}"><button class="btn ${m.avisoApps ? 'cinza' : ''}">${m.avisoApps ? 'Desligar aviso nos apps' : 'Ligar aviso nos apps'}</button></form>
<form method="post" action="/checkout/admin/monitor/agora"><button class="btn cinza">Testar agora</button></form></div>
<form class="card" method="post" action="/checkout/admin/avisos"><h2>Avisos por servidor (manual)</h2>
<p class="dica">Escreva um aviso e todos os clientes daquele servidor veem no meio da tela do app. Para tirar, apague o texto e salve.</p>
${nomes.map((n) => `<label>${esc(n)}</label><input name="a_${esc(n)}" maxlength="200" placeholder="Ex.: Servidor em manutenção, volta às 20h" value="${esc(m.avisos?.[n] || '')}">`).join('')}
<button>Salvar avisos</button></form>
<form class="card" method="post" action="/checkout/admin/monitor/telegram"><h2>Aviso no Telegram (opcional)</h2>
<p class="dica">Crie um bot no @BotFather, mande uma mensagem para ele e coloque aqui o token e o seu chat ID (o @userinfobot mostra o ID). O aviso chega junto com o do WhatsApp.</p>
<label>Token do bot</label><input name="tg_token" type="password" placeholder="${m.telegram?.token ? '•••• (salvo)' : '123456:ABC…'}">
<label>Chat ID</label><input name="tg_chat" value="${esc(m.telegram?.chatId || '')}">
<button>Salvar e mandar mensagem de teste</button></form>
<form class="card" method="post" action="/checkout/admin/monitor/clientes"><h2>Alerta pelos clientes</h2>
<p class="dica">Sem gastar conta de teste: quando vários clientes diferentes do mesmo servidor ficam com canal ou filme sem abrir em ${JANELA_CLIENTES_MIN} minutos, chega o alerta 🟠. Demora e travadinha não contam.</p>
<label>Quantos clientes diferentes para avisar</label><input name="minimo" type="number" min="2" max="100" value="${esc(m.minimoClientes || 5)}">
<button>Salvar</button></form>
<form class="card" method="post" action="/checkout/admin/monitor"><h2>Contas de teste (opcional) (para conferir se o vídeo sai)</h2>
<p class="dica">Opcional. Sem conta, o monitor testa só se o servidor responde (sem usuário e senha) e usa o alerta pelos clientes. Se quiser, use uma conta sua de cada servidor; fica guardada só nesta VPS.</p>${contas}<button>Salvar contas de teste</button></form>`;
}

// ---------- rotas -------------------------------------------------------------------

// ---------- Extras do app: canal do jogo, teste grátis e Indique e ganhe ----------------
// Tudo em ./data/extras.json. Nada aqui recebe senha de cliente.
//   GET  /checkout/api/jogos-canais        -> { "<id do jogo ESPN>": ["SPORTV 2", "PREMIERE"] }  (corrigido no admin)
//   GET  /checkout/teste?ind=CODIGO         -> página para pedir teste grátis (abre no celular pelo QR da TV ou direto)
//   POST /checkout/teste                    -> registra o pedido e avisa você no WhatsApp
//   GET  /checkout/api/indicacao?usuario=X  -> código do cliente, quantos indicou e quantos dias ganhou

const ARQ_EXTRAS = path.join(DADOS, 'extras.json');
const extrasPadrao = { canaisJogo: {}, testes: [], bonusDias: 7 };
const extras = () => ({ ...extrasPadrao, ...ler(ARQ_EXTRAS, {}) });
const salvarExtras = (e) => gravar(ARQ_EXTRAS, e);
/** Código de indicação do cliente: o próprio usuário em maiúsculas (só letras e números). */
const codigoIndicacao = (usuario) => String(usuario || '').normalize('NFD').replace(/[^A-Za-z0-9]/g, '').toUpperCase().slice(0, 30);

const LIGAS_JOGOS = ['bra.1', 'bra.2', 'conmebol.libertadores', 'conmebol.sudamericana', 'bra.copa_do_brazil',
  'uefa.champions', 'eng.1', 'esp.1', 'ita.1', 'ger.1', 'fra.1', 'por.1', 'arg.1', 'uefa.europa', 'fifa.world'];
// ---- Zark Sports Engine (Fase 1): motor central de jogos, desligado até você ligar no admin ----
// Chave: config.json → "motorEsportivo": true (ou variável MOTOR_ESPORTIVO=1). Desligado = tudo como antes.
// Se o arquivo esportes.js faltar (instalação antiga), o painel continua funcionando sem o motor.
let esportes = null;
try { esportes = require('./esportes'); } catch (e) { console.error('Motor esportivo indisponível (esportes.js):', e.message); }
const motorLigado = () => !!esportes && (process.env.MOTOR_ESPORTIVO === '1' || config().motorEsportivo === true);
// Fonte esportiva substituível: ZARK_FONTE_ESPORTES=espn (padrão) ou nenhum (sem fonte externa — só partidas
// cadastradas à mão no painel). Partidas manuais vêm de extras().partidasManuais (uma por linha).
const motor = esportes ? esportes.criarMotor({
  dadosDir: DADOS, destaques: () => new Set(extras().destaques || []),
  provedor: process.env.ZARK_FONTE_ESPORTES || 'espn',
  partidasManuais: () => extras().partidasManuais || [],
}) : null;
if (motorLigado()) motor.iniciar();
// Ao parar o serviço (systemctl stop/restart), grava o cache do motor antes de sair.
for (const sinal of ['SIGTERM', 'SIGINT']) process.once(sinal, () => { try { if (motor) motor.parar(); } finally { process.exit(0); } });
let cacheJogos = { quando: 0, lista: [] };
/** Jogos de hoje (mesma fonte e ligas do app), guardados por 5 minutos. */
async function jogosHoje() {
  // Motor ligado: usa o cache central (sem consultar a ESPN de novo) e já no dia de Fortaleza.
  if (motorLigado()) {
    return motor.jogosDoDia({}).map((j) => ({ id: j.id, liga: j.liga.nome, data: j.inicioUtc, estado: j.status.estado,
      titulo: `${j.casa.nome} × ${j.fora.nome}`, transmissao: j.transmissoes }));
  }
  if (Date.now() - cacheJogos.quando < 300_000) return cacheJogos.lista;
  const listas = await Promise.all(LIGAS_JOGOS.map(async (lg) => {
    try {
      const r = await fetch(`https://site.api.espn.com/apis/site/v2/sports/soccer/${lg}/scoreboard?lang=pt&region=br`, { signal: AbortSignal.timeout(10_000) });
      const j = await r.json();
      const liga = j.leagues?.[0]?.name || lg;
      return (j.events || []).map((e) => {
        const c = e.competitions?.[0]?.competitors || [];
        const nome = (lado) => c.find((x) => x.homeAway === lado)?.team?.shortDisplayName || '?';
        return { id: String(e.id), liga, data: e.date, estado: e.status?.type?.state || 'pre', titulo: `${nome('home')} × ${nome('away')}`,
          transmissao: (e.competitions?.[0]?.broadcasts || []).flatMap((b) => b.names || []) };
      });
    } catch { return []; }
  }));
  cacheJogos = { quando: Date.now(), lista: listas.flat().sort((a, b) => String(a.data).localeCompare(String(b.data))) };
  return cacheJogos.lista;
}

function paginaTeste(q, enviado) {
  const cfg = config();
  if (enviado) return pagina('Pedido enviado', `<div class="card"><h1>Pedido enviado ✓</h1>
<p>Recebemos seu pedido de teste. Em instantes você recebe o acesso no WhatsApp.</p></div>
<a class="btn cinza" href="${esc(cfg.suporte)}">Falar com o suporte agora</a>`);
  const servidores = cfg.servidores.map((s) => `<option>${esc(s)}</option>`).join('');
  return pagina('Teste grátis ZarkTV', `
<form class="card" method="post" action="/checkout/teste">
  <h1>Teste grátis</h1><p>Preencha e enviaremos seu acesso de teste no WhatsApp.</p>
  <label>Seu nome</label><input name="nome" required maxlength="60" autocomplete="name">
  <label>Seu WhatsApp</label><input name="whatsapp" required inputmode="tel" maxlength="20" placeholder="(85) 9 9999-9999">
  <label>Onde vai assistir</label><select name="aparelho"><option>TV / TV Box / Fire Stick</option><option>Celular</option><option>Computador</option></select>
  ${servidores ? `<label>Servidor de preferência (opcional)</label><select name="servidor"><option value="">Tanto faz</option>${servidores}</select>` : ''}
  <label>Código de quem te indicou (opcional)</label><input name="indicacao" maxlength="30" value="${esc(codigoIndicacao(q.ind))}" autocapitalize="characters">
  <button type="submit">Quero testar</button>
</form>
<a class="btn cinza" href="${esc(cfg.suporte)}">Falar com o suporte</a>`);
}

function painelExtras() {
  const e = extras();
  const testes = e.testes.slice(0, 100).map((t) => `<tr><td>${esc(new Date(t.criadoEm).toLocaleString('pt-BR', { timeZone: 'America/Fortaleza' }))}</td>
<td><b>${esc(t.nome)}</b><br><a href="https://wa.me/${esc(t.whatsapp)}">${esc(t.whatsapp)}</a><br><span class="dica">${esc(t.aparelho)}${t.servidor ? ' · ' + esc(t.servidor) : ''}</span></td>
<td>${t.indicacao ? `<b>${esc(t.indicacao)}</b>` : '—'}</td>
<td class="${t.status === 'cliente' ? 'ok' : 'pend'}">${esc(t.status)}${t.bonusDado ? '<br><span class="dica">bônus dado ✓</span>' : ''}</td>
<td><form method="post" action="/checkout/admin/teste"><input type="hidden" name="id" value="${esc(t.id)}">
${t.status === 'pedido' ? '<button class="pequeno" name="acao" value="liberado">Teste liberado</button>' : ''}
${t.status !== 'cliente' ? '<button class="pequeno" name="acao" value="cliente">Virou cliente</button>' : ''}
${t.status === 'cliente' && t.indicacao && !t.bonusDado ? `<button class="pequeno" name="acao" value="bonus">Dei ${e.bonusDias} dias a ${esc(t.indicacao)}</button>` : ''}
</form></td></tr>`).join('');
  const pendentes = e.testes.filter((t) => t.status === 'cliente' && t.indicacao && !t.bonusDado);
  return `<div class="card"><h1>Teste grátis e Indique e ganhe</h1>
<p>Página para os clientes pedirem teste: <b>${esc(config().urlPublica)}/checkout/teste</b> (o app mostra o QR Code e o link).
O código de indicação de cada cliente é o próprio usuário em maiúsculas.</p>
${pendentes.length ? `<p class="erro">🎁 ${pendentes.length} indicação(ões) viraram cliente: dê os ${e.bonusDias} dias a quem indicou e marque "Dei … dias".</p>` : ''}
<form method="post" action="/checkout/admin/bonus" class="linha"><div><label>Dias de bônus por indicação</label><input name="bonusDias" type="number" min="1" value="${e.bonusDias}"></div><div><button class="pequeno">Salvar</button></div></form>
<table><tr><th>Data</th><th>Quem pediu</th><th>Indicado por</th><th>Situação</th><th></th></tr>${testes || '<tr><td colspan="5">Nenhum pedido de teste ainda.</td></tr>'}</table></div>`;
}

async function painelCanaisJogo() {
  const e = extras();
  const lista = (await jogosHoje().catch(() => [])).filter((j) => j.estado !== 'post');
  const linhas = lista.map((j) => `<div class="linha"><div><b>${esc(j.titulo)}</b><br><span class="dica">${esc(j.liga)} · ${esc(new Date(j.data).toLocaleString('pt-BR', { timeZone: 'America/Fortaleza', hour: '2-digit', minute: '2-digit' }))}${j.transmissao.length ? ' · ESPN diz: ' + esc(j.transmissao.join(', ')) : ''}</span></div>
<div><input name="c_${esc(j.id)}" value="${esc((e.canaisJogo[j.id]?.canais || []).join(', '))}" placeholder="Ex.: SPORTV 2, PREMIERE 1"><input type="hidden" name="t_${esc(j.id)}" value="${esc(j.titulo)}"></div></div>`).join('');
  return `<form class="card" method="post" action="/checkout/admin/canais-jogo"><h1>Canal de cada jogo</h1>
<p>Escreva o nome do canal (como aparece na lista) que passa o jogo. Vale para todos os clientes: o app abre esse canal primeiro.
Separe vários com vírgula. Deixe vazio para o app escolher sozinho.</p>
${linhas || '<p>Nenhum jogo hoje (ou a ESPN não respondeu).</p>'}
${linhas ? '<button>Salvar canais dos jogos</button>' : ''}</form>`;
}

/** Controle esportivo: jogos de hoje/amanhã, ao vivo, sem canal; canal por jogo (por servidor), destaques e saúde. */
function paginaControleEsportivo(q) {
  const h = motor.saude();
  const e = extras();
  const dia = q.get('dia') === 'amanha' ? 1 : 0;
  const data = (() => { const d = esportes.dataLocal(Date.now()); return dia ? esportes.somarDias(d, 1) : d; })();
  const filtroLiga = q.get('liga') || '';
  const filtro = q.get('f') || '';
  const servidores = config().servidores || [];
  let jogos = motor.jogosDoDia({ data, liga: filtroLiga || null });
  const canaisDe = (id) => e.canaisJogo[id]?.canais || [];
  if (filtro === 'aovivo') jogos = jogos.filter((j) => j.status.estado === 'in');
  if (filtro === 'semcanal') jogos = jogos.filter((j) => !canaisDe(j.id).length && j.status.estado !== 'post');
  // Erros de canal nas últimas 3 h (dos relatórios que os apps já mandam): canal → clientes diferentes com falha.
  const desde = Date.now() - 3 * 3600_000;
  const falhas = {};
  for (const x of erros()) {
    if (!(Date.parse(x.quando) >= desde) || !x.canal || /^(Abertura lenta|Travada|App fechou)/i.test(x.tipo || '')) continue;
    const k = (x.servidor || '?') + ' · ' + x.canal;
    (falhas[k] ||= new Set()).add(String(x.usuario || '').toLowerCase());
  }
  const canaisComFalha = new Map(Object.entries(falhas).map(([k, v]) => [k.split(' · ')[1].toLowerCase(), v.size]));
  const hora = (iso) => new Date(iso).toLocaleTimeString('pt-BR', { timeZone: 'America/Fortaleza', hour: '2-digit', minute: '2-digit' });
  const linhas = jogos.map((j) => {
    const definidos = canaisDe(j.id);
    const auto = j.transmissoes.length === 1 ? j.transmissoes[0] : '';
    const confianca = definidos.length ? '<span class="ok">Manual</span>'
      : auto ? `<span class="dica">Automática se o nome bater com 1 canal: ${esc(auto)}</span>`
      : j.transmissoes.length ? `<span class="erro">Ambígua (${esc(j.transmissoes.join(', '))})</span>` : '<span class="erro">Sem canal</span>';
    const alerta = definidos.map((c) => canaisComFalha.get(c.replace(/^[^:]+:\s*/, '').toLowerCase())).filter(Boolean);
    const placar = j.status.estado === 'pre' ? hora(j.inicioUtc) : `${j.casa.placar ?? '-'} x ${j.fora.placar ?? '-'}`;
    return `<tr><td><b>${placar}</b><br><small>${esc(j.status.estado === 'in' ? (j.status.relogio || 'ao vivo') : j.status.estado === 'post' ? 'encerrado' : hora(j.inicioUtc))}</small></td>
<td>${esc(j.casa.nome)} x ${esc(j.fora.nome)}<br><small>${esc(j.liga.nome)}${j.desatualizado ? ' · <span class="erro">fonte atrasada</span>' : ''}</small></td>
<td>${confianca}${alerta.length ? `<br><span class="erro">${Math.max(...alerta)} cliente(s) com falha nesse canal (3 h)</span>` : ''}</td>
<td><input name="c_${esc(j.id)}" value="${esc(definidos.join(', '))}" placeholder="SPORTV 2  ou  Five: PREMIERE 2"><input type="hidden" name="t_${esc(j.id)}" value="${esc(j.casa.nome + ' × ' + j.fora.nome)}"></td>
<td><label><input type="checkbox" name="d_${esc(j.id)}" ${(e.destaques || []).includes(j.id) ? 'checked' : ''}> fixar</label><input type="hidden" name="v_${esc(j.id)}" value="1"></td></tr>`;
  }).join('');
  const ligasOpc = motor.ligas().map((l) => `<option value="${esc(l.id)}" ${l.id === filtroLiga ? 'selected' : ''}>${esc(l.nome)}</option>`).join('');
  const link = (extra) => '/checkout/admin/esportes?' + new URLSearchParams({ dia: dia ? 'amanha' : 'hoje', liga: filtroLiga, f: filtro, ...extra }).toString();
  const topFalhas = Object.entries(falhas).sort((a, b) => b[1].size - a[1].size).slice(0, 8)
    .map(([k, v]) => `<tr><td>${esc(k)}</td><td>${v.size}</td></tr>`).join('');
  return pagina('Controle esportivo', `<div class="card"><h1>Controle esportivo</h1>
<p><a href="/checkout/admin">← voltar ao admin</a> · fonte: ${esc(h.provedor.nome)} · ${h.jogosEmCache} jogos em cache · consultas à fonte na última hora: ${h.consultasExternas.ultimaHora} · cache ${h.cache.hits} acertos / ${h.cache.misses} buscas · memória ${h.memoriaMB} MB${h.disjuntor.aberto ? ' · <span class="erro">FONTE PAUSADA (disjuntor)</span>' : ''}</p>
<p><a class="btn ${dia ? 'cinza' : ''}" href="${link({ dia: 'hoje' })}">Hoje</a> <a class="btn ${dia ? '' : 'cinza'}" href="${link({ dia: 'amanha' })}">Amanhã</a>
<a class="btn ${filtro === 'aovivo' ? '' : 'cinza'}" href="${link({ f: filtro === 'aovivo' ? '' : 'aovivo' })}">Ao vivo</a>
<a class="btn ${filtro === 'semcanal' ? '' : 'cinza'}" href="${link({ f: filtro === 'semcanal' ? '' : 'semcanal' })}">Sem canal</a></p>
<form method="get" action="/checkout/admin/esportes"><input type="hidden" name="dia" value="${dia ? 'amanha' : 'hoje'}"><input type="hidden" name="f" value="${esc(filtro)}">
<select name="liga" onchange="this.form.submit()"><option value="">Todos os campeonatos</option>${ligasOpc}</select></form></div>
<form class="card" method="post" action="/checkout/admin/esportes/salvar?${esc(new URLSearchParams({ dia: dia ? 'amanha' : 'hoje', liga: filtroLiga, f: filtro }).toString())}">
<h2>Jogos de ${esc(data.split('-').reverse().join('/'))} (${jogos.length})</h2>
<p class="dica">Canal: o nome exato da lista. Vários com vírgula. Para valer só num servidor, escreva o servidor antes:
${servidores.map((s) => '<code>' + esc(s) + ': NOME</code>').join(' ')}. Vale na hora para todos os apps, sem nova versão.
"Fixar" coloca o jogo como destaque do dia.</p>
<table><tr><th>Placar/hora</th><th>Jogo</th><th>Canal confirmado?</th><th>Canal do jogo</th><th>Destaque</th></tr>${linhas || '<tr><td colspan="5">Nenhum jogo com esse filtro.</td></tr>'}</table>
${linhas ? '<button>Salvar</button>' : ''}</form>
<form class="card" method="post" action="/checkout/admin/esportes/manuais"><h2>Partidas cadastradas à mão</h2>
<p class="dica">Uma por linha: <code>AAAA-MM-DD HH:MM | Campeonato | Casa x Fora | estado | placar</code>. Hora de Fortaleza.
Estado (opcional): pre, in ou post. Placar (opcional, ex.: 2-1) — sem placar, o app não mostra placar. Fonte externa atual:
<b>${esc(h.provedor.nome)}</b>.</p>
<textarea name="linhas" rows="6" style="width:100%">${esc((e.partidasManuais || []).join('\n'))}</textarea>
<button>Salvar partidas</button></form>
<div class="card"><h2>Canais com falha (últimas 3 h)</h2><p class="dica">Clientes diferentes com canal sem abrir, pelos relatórios dos apps.</p>
<table><tr><th>Servidor · canal</th><th>Clientes</th></tr>${topFalhas || '<tr><td colspan="2">Nenhuma falha registrada.</td></tr>'}</table></div>
<div class="card"><h2>Fonte por campeonato</h2><table><tr><th>Campeonato</th><th>Última atualização</th><th>Situação</th><th>Próxima</th></tr>
${h.ligas.map((l) => `<tr><td>${esc(l.nome)}</td><td>${l.ultimoOk ? esc(new Date(l.ultimoOk).toLocaleTimeString('pt-BR', { timeZone: 'America/Fortaleza' })) : '—'}</td><td>${l.erro ? '<span class="erro">' + esc(l.erro) + '</span>' : 'ok'}</td><td>${l.proximaEmSeg} s</td></tr>`).join('')}</table></div>`, true);
}

async function rotas(req, res) {
  const url = new URL(req.url, 'http://x');
  const rota = url.pathname.replace(/\/+$/, '') || '/';
  const cfg = config();

  // ---- Zark Sports Engine: /checkout/api/sports/v1/... (devolve 503 enquanto a chave estiver desligada) ----
  if (esportes && await esportes.rotasEsportes(req, res, {
    motor, ativo: motorLigado, ip: ipDe(req),
    canaisPainel: (id) => (extras().canaisJogo[id]?.canais || []),
    versaoCanais: () => { try { return fs.statSync(ARQ_EXTRAS).mtimeMs; } catch { return 0; } },
  })) return;

  if (req.method === 'GET' && (rota === '/checkout' || rota === '/')) {
    return enviar(res, 200, paginaCheckout({ usuario: url.searchParams.get('usuario') || '', servidor: url.searchParams.get('servidor') || '' }));
  }

  // ---- API do app ZarkTV (Perfil → Pagar agora): planos, gerar Pix e conferir pagamento ----
  if (req.method === 'GET' && rota === '/checkout/api/status') {
    const m = monitor();
    // Aviso desligado no admin: os apps não recebem nada (não mostram "manutenção").
    const st = m.avisoApps ? Object.fromEntries(Object.entries(m.status).map(([n, x]) => [n, { ok: x.ok, desde: x.desde }])) : {};
    // Aviso manual do admin vale sempre (com ou sem o automático).
    for (const [n, texto] of Object.entries(m.avisos || {})) st[n] = { ...(st[n] || {}), ok: false, msg: texto };
    return json(res, 200, { ultimo: m.ultimo, aviso: !!m.avisoApps, servidores: st });
  }
  if (req.method === 'POST' && rota === '/checkout/api/sessao') {
    try { return json(res, 200, verificarSessao(await lerCorpo(req, 4_000), cfg.telas || 'novo')); } catch { return json(res, 200, { ok: true }); }
  }
  if (req.method === 'POST' && rota === '/checkout/api/diagnostico') {
    try {
      const codigo = guardarDiagnostico(await lerCorpo(req, 8_000), ipDe(req));
      if (!codigo) return json(res, 429, { ok: false });
      return json(res, 200, { ok: true, codigo });
    } catch (e) {
      console.error('Diagnóstico inválido:', e.message);
      return json(res, 400, { ok: false });
    }
  }
  if (req.method === 'POST' && rota === '/checkout/api/erros') {
    if (limitarErros(ipDe(req))) return json(res, 429, { ok: false });
    try { guardarErros(await lerCorpo(req)); } catch (e) { console.error('Relatório de erros inválido:', e.message); }
    return json(res, 200, { ok: true });
  }
  if (req.method === 'GET' && rota === '/checkout/api/planos') {
    return json(res, 200, { planos: cfg.planos.map((p) => ({ id: p.id, nome: p.nome, dias: p.dias, valor: Number(p.valor) })), gateway: cfg.gateway });
  }
  if (req.method === 'POST' && rota === '/checkout/api/pix') {
    if (limitar(ipDe(req))) return json(res, 429, { erro: 'Muitas tentativas. Aguarde alguns minutos.' });
    const b = await lerCorpo(req);
    const plano = cfg.planos.find((p) => p.id === b.plano) || cfg.planos[0];
    const usuario = String(b.usuario || '').trim().slice(0, 60);
    if (!usuario || !plano) return json(res, 400, { erro: 'Informe o usuário e o plano.' });
    const p = {
      id: 'ZK' + Date.now().toString(36).toUpperCase() + crypto.randomBytes(3).toString('hex').toUpperCase(),
      criadoEm: agora(), status: 'pendente', gateway: cfg.gateway, origem: 'app',
      usuario, servidor: cfg.servidores.includes(b.servidor) ? b.servidor : (cfg.servidores[0] || ''),
      whatsapp: '', planoId: plano.id, planoNome: plano.nome, dias: plano.dias, valor: plano.valor,
    };
    try {
      Object.assign(p, cfg.gateway === 'chave' ? await criarPixChave(cfg, p) : cfg.gateway === 'infinitepay' ? await criarLinkInfinitePay(cfg, p) : await criarPixMercadoPago(cfg, p));
    } catch (e) {
      console.error('Falha ao gerar Pix (app):', e.message);
      return json(res, 502, { erro: 'Não foi possível gerar o Pix agora. Tente de novo ou fale com o suporte.' });
    }
    salvarPedido(p);
    whats(cfg.whats.numeroAdmin, `🧾 *Novo pedido (app)* — ZarkTV\n👤 ${p.usuario} (${p.servidor})\n📦 ${p.planoNome} · ${brl(p.valor)}\n💳 ${p.gateway}`);
    return json(res, 200, {
      id: p.id, plano: p.planoNome, dias: p.dias, valor: Number(p.valor),
      pixCopiaCola: p.pixCopiaCola || null, link: p.linkPagamento || null,
      manual: !!p.manual, comprovante: cfg.suporte,
    });
  }

  if (req.method === 'POST' && rota === '/checkout/pedido') {
    if (limitar(ipDe(req))) return enviar(res, 429, pagina('Aguarde', '<div class="card"><p class="erro">Muitas tentativas. Aguarde alguns minutos.</p></div>'));
    const b = await lerCorpo(req);
    const plano = cfg.planos.find((p) => p.id === b.plano) || cfg.planos[0];
    const usuario = String(b.usuario || '').trim().slice(0, 60);
    if (!usuario || !plano) return enviar(res, 400, pagina('Erro', '<div class="card"><p class="erro">Informe o usuário e o plano.</p></div>'));
    const p = {
      id: 'ZK' + Date.now().toString(36).toUpperCase() + crypto.randomBytes(3).toString('hex').toUpperCase(),
      criadoEm: agora(), status: 'pendente', gateway: cfg.gateway,
      usuario, servidor: cfg.servidores.includes(b.servidor) ? b.servidor : (cfg.servidores[0] || ''),
      whatsapp: soDigitos(b.whatsapp).slice(0, 13), planoId: plano.id, planoNome: plano.nome, dias: plano.dias, valor: plano.valor,
    };
    try {
      Object.assign(p, cfg.gateway === 'chave' ? await criarPixChave(cfg, p) : cfg.gateway === 'infinitepay' ? await criarLinkInfinitePay(cfg, p) : await criarPixMercadoPago(cfg, p));
    } catch (e) {
      console.error('Falha ao gerar Pix:', e.message);
      return enviar(res, 502, pagina('Erro', `<div class="card"><p class="erro">Não foi possível gerar o Pix agora. Tente de novo ou fale com o suporte.</p><a class="btn cinza" href="${esc(cfg.suporte)}">Suporte</a></div>`));
    }
    salvarPedido(p);
    whats(cfg.whats.numeroAdmin, `🧾 *Novo pedido* — ZarkTV\n👤 ${p.usuario} (${p.servidor})\n📦 ${p.planoNome} · ${brl(p.valor)}\n💳 ${p.gateway}\n🔗 ${cfg.urlPublica}/checkout/pedido/${p.id}`);
    if (cfg.gateway === 'infinitepay' && p.linkPagamento) return enviar(res, 303, '', 'text/plain', { Location: p.linkPagamento });
    return enviar(res, 303, '', 'text/plain', { Location: `/checkout/pedido/${p.id}` });
  }

  let m;
  if (req.method === 'GET' && (m = /^\/checkout\/pedido\/([A-Z0-9]+)$/.exec(rota))) {
    const p = acharPedido(m[1]);
    if (!p) return enviar(res, 404, pagina('Não encontrado', '<div class="card"><p>Pedido não encontrado.</p></div>'));
    return enviar(res, 200, paginaPedido(p));
  }

  if (req.method === 'GET' && (m = /^\/checkout\/api\/pedido\/([A-Z0-9]+)$/.exec(rota))) {
    const p = acharPedido(m[1]);
    if (!p) return json(res, 404, { erro: 'não encontrado' });
    // Mercado Pago: confere direto na API (caso o webhook atrase).
    if (p.status !== 'pago' && p.gateway === 'mercadopago' && p.gatewayId && cfg.mpToken) {
      const s = await statusMercadoPago(cfg, p.gatewayId).catch(() => null);
      if (s?.pago && s.ref === p.id) await marcarPago(p, 'consulta');
    }
    return json(res, 200, { status: acharPedido(p.id).status });
  }

  if (req.method === 'POST' && rota === '/checkout/webhook/mercadopago') {
    const b = await lerCorpo(req);
    const id = b?.data?.id || url.searchParams.get('data.id') || url.searchParams.get('id');
    if (id && cfg.mpToken) {
      // Nunca confia no corpo do aviso: confere o pagamento na API do Mercado Pago.
      const s = await statusMercadoPago(cfg, id).catch(() => null);
      const p = s?.ref && acharPedido(s.ref);
      if (p && s.pago) await marcarPago(p, 'webhook-mp');
    }
    return json(res, 200, { ok: true });
  }

  if (req.method === 'POST' && rota === '/checkout/webhook/infinitepay') {
    const b = await lerCorpo(req);
    const p = b.order_nsu && acharPedido(String(b.order_nsu));
    if (p && p.status !== 'pago') {
      const conferido = await conferirInfinitePay(cfg, b);
      if (conferido === true) await marcarPago(p, 'webhook-infinitepay');
      else if (conferido === null) {
        p.status = 'a conferir';
        salvarPedido(p);
        whats(cfg.whats.numeroAdmin, `⚠️ InfinitePay avisou pagamento do pedido ${p.id} (${p.usuario}), mas não consegui conferir. Veja no app da InfinitePay e marque como pago no admin.`);
      }
    }
    return json(res, 200, { ok: true });
  }

  // ---- Extras do app ----
  if (req.method === 'GET' && rota === '/checkout/api/jogos-canais') {
    const e = extras();
    return json(res, 200, Object.fromEntries(Object.entries(e.canaisJogo).map(([id, v]) => [id, v.canais || []])));
  }
  if (req.method === 'GET' && rota === '/checkout/api/indicacao') {
    const codigo = codigoIndicacao(url.searchParams.get('usuario'));
    if (!codigo) return json(res, 400, { erro: 'usuario' });
    const e = extras();
    const meus = e.testes.filter((t) => t.indicacao === codigo);
    return json(res, 200, {
      codigo, bonusDias: e.bonusDias,
      link: `${config().urlPublica}/checkout/teste?ind=${encodeURIComponent(codigo)}`,
      indicados: meus.length, viraramClientes: meus.filter((t) => t.status === 'cliente').length,
      diasGanhos: meus.filter((t) => t.bonusDado).length * e.bonusDias,
    });
  }
  if (req.method === 'GET' && rota === '/checkout/teste') {
    return enviar(res, 200, paginaTeste({ ind: url.searchParams.get('ind') || '' }));
  }
  if (req.method === 'POST' && rota === '/checkout/teste') {
    if (limitar('teste:' + ipDe(req))) return enviar(res, 429, pagina('Aguarde', '<div class="card"><p class="erro">Muitas tentativas. Aguarde alguns minutos.</p></div>'));
    const b = await lerCorpo(req, 5_000);
    const nome = String(b.nome || '').trim().slice(0, 60);
    const zap = soDigitos(b.whatsapp).slice(0, 13);
    if (!nome || zap.length < 10) return enviar(res, 400, pagina('Erro', '<div class="card"><p class="erro">Informe seu nome e um WhatsApp com DDD.</p><a class="btn cinza" href="/checkout/teste">Voltar</a></div>'));
    const numero = zap.length <= 11 ? '55' + zap : zap;
    const e = extras();
    // Mesmo WhatsApp pedindo de novo em 24 h: não duplica.
    if (!e.testes.some((t) => t.whatsapp === numero && Date.now() - Date.parse(t.criadoEm) < 86_400_000)) {
      const t = {
        id: 'T' + Date.now().toString(36).toUpperCase() + crypto.randomBytes(2).toString('hex').toUpperCase(),
        criadoEm: agora(), nome, whatsapp: numero,
        aparelho: String(b.aparelho || '').slice(0, 40), servidor: config().servidores.includes(b.servidor) ? b.servidor : '',
        indicacao: codigoIndicacao(b.indicacao), status: 'pedido', bonusDado: false,
      };
      e.testes.unshift(t);
      e.testes = e.testes.slice(0, 3000);
      salvarExtras(e);
      whats(config().whats.numeroAdmin, `🆕 *Pedido de teste* — ZarkTV\n👤 ${t.nome}\n📱 https://wa.me/${t.whatsapp}\n📺 ${t.aparelho}${t.servidor ? ' · ' + t.servidor : ''}${t.indicacao ? `\n🎁 Indicado por: ${t.indicacao}` : ''}`);
    }
    return enviar(res, 200, paginaTeste({}, true));
  }

  // ----- admin -----
  if (rota === '/checkout/admin/login' && req.method === 'POST') {
    const b = await lerCorpo(req);
    if (limitar('login:' + ipDe(req)) || !senhaConfere(b.senha)) return enviar(res, 401, paginaLogin('Senha incorreta.'));
    return enviar(res, 303, '', 'text/plain', {
      Location: '/checkout/admin',
      'Set-Cookie': `zk_adm=${criarSessao()}; Path=/checkout; HttpOnly; Secure; SameSite=Strict; Max-Age=43200`,
    });
  }
  if (rota.startsWith('/checkout/admin')) {
    if (!sessaoValida(req)) return enviar(res, 200, paginaLogin());
    if (req.method === 'GET' && rota === '/checkout/admin') return enviar(res, 200, paginaAdmin(url.searchParams.get('ok') ? 'Configuração salva.' : '', await painelCanaisJogo().catch(() => '')));
    if (req.method === 'POST' && rota === '/checkout/admin/sair') {
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin', 'Set-Cookie': 'zk_adm=; Path=/checkout; Max-Age=0' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/monitor') {
      const b = await lerCorpo(req);
      const m = monitor();
      const contas = { ...m.contas };
      for (const k of Object.keys(b)) {
        if (!k.startsWith('u_')) continue;
        const n = k.slice(2);
        const usuario = String(b[k] || '').trim();
        const senha = String(b['p_' + n] || '').trim() || contas[n]?.senha || '';
        if (usuario) contas[n] = { usuario, senha }; else delete contas[n];
      }
      gravar(ARQ_MONITOR, { ...m, contas });
      verificarServidores(true);
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin?ok=1' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/avisos') {
      const b = await lerCorpo(req);
      const avisos = {};
      for (const k of Object.keys(b)) if (k.startsWith('a_') && String(b[k]).trim()) avisos[k.slice(2)] = String(b[k]).trim().slice(0, 200);
      gravar(ARQ_MONITOR, { ...monitor(), avisos });
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin?ok=1' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/monitor/aviso') {
      const b = await lerCorpo(req);
      gravar(ARQ_MONITOR, { ...monitor(), avisoApps: b.ligar === '1' });
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/monitor/clientes') {
      const b = await lerCorpo(req);
      gravar(ARQ_MONITOR, { ...monitor(), minimoClientes: Math.max(2, Math.min(100, Number(b.minimo) || 5)) });
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin?ok=1' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/monitor/telegram') {
      const b = await lerCorpo(req);
      const m = monitor();
      const token = String(b.tg_token || '').trim() || m.telegram?.token || '';
      const chatId = String(b.tg_chat || '').trim();
      gravar(ARQ_MONITOR, { ...m, telegram: chatId ? { token, chatId } : {} });
      if (chatId) await telegram('✅ ZarkTV Cloud: aviso de servidores ligado no Telegram.');
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin?ok=1' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/esportes') {
      const b = await lerCorpo(req);
      const ligar = b.ligar === '1';
      gravar(ARQ_CONFIG, { ...config(), motorEsportivo: ligar });
      if (motor) { if (ligar) motor.iniciar(); else motor.parar(); }
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin?ok=1' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/monitor/agora') {
      await verificarServidores(true);
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/telas') {
      const b = await lerCorpo(req);
      gravar(ARQ_CONFIG, { ...config(), telas: ['novo', 'primeiro', 'livre'].includes(b.telas) ? b.telas : 'novo' });
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin?ok=1' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/erros/limpar') {
      gravar(ARQ_ERROS, []);
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/pago') {
      const b = await lerCorpo(req);
      const p = acharPedido(String(b.id || ''));
      if (p) await marcarPago(p, 'manual');
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin' });
    }
    if (req.method === 'GET' && rota === '/checkout/admin/esportes') {
      if (!motor || !motorLigado()) return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin' });
      return enviar(res, 200, paginaControleEsportivo(url.searchParams));
    }
    if (req.method === 'POST' && rota === '/checkout/admin/esportes/manuais') {
      const b = await lerCorpo(req, 100_000);
      // Só guarda linhas válidas (as inválidas são descartadas) — no máximo 200.
      const linhas = String(b.linhas || '').split(/\r?\n/).map((l) => l.trim()).filter((l) => l && esportes.lerLinhaManual(l)).slice(0, 200);
      salvarExtras({ ...extras(), partidasManuais: linhas });
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin/esportes?ok=1' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/esportes/salvar') {
      const b = await lerCorpo(req, 300_000);
      const e = extras();
      const canaisJogo = { ...e.canaisJogo };
      let destaques = new Set(e.destaques || []);
      for (const k of Object.keys(b)) {
        if (k.startsWith('c_')) {
          const id = k.slice(2);
          const canais = String(b[k] || '').split(',').map((x) => x.trim()).filter(Boolean).slice(0, 8);
          if (canais.length) canaisJogo[id] = { canais, titulo: String(b['t_' + id] || '').slice(0, 80), em: agora() };
          else delete canaisJogo[id];
        }
        if (k.startsWith('v_')) { const id = k.slice(2); if (b['d_' + id] === 'on') destaques.add(id); else destaques.delete(id); }
      }
      // Limpeza: correções com mais de 3 dias saem; no máximo 20 destaques.
      for (const [id, v] of Object.entries(canaisJogo)) if (Date.now() - Date.parse(v.em || 0) > 3 * 86_400_000) delete canaisJogo[id];
      salvarExtras({ ...e, canaisJogo, destaques: [...destaques].slice(-20) });
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin/esportes?' + url.searchParams.toString() + '&ok=1' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/canais-jogo') {
      const b = await lerCorpo(req, 200_000);
      const e = extras();
      const canaisJogo = {};
      // Mantém as correções de jogos dos últimos 2 dias que não estão na tela; troca as que estão.
      for (const [id, v] of Object.entries(e.canaisJogo)) if (Date.now() - Date.parse(v.em || 0) < 2 * 86_400_000 && !(('c_' + id) in b)) canaisJogo[id] = v;
      for (const k of Object.keys(b)) {
        if (!k.startsWith('c_')) continue;
        const canais = String(b[k] || '').split(',').map((x) => x.trim()).filter(Boolean).slice(0, 6);
        if (canais.length) canaisJogo[k.slice(2)] = { canais, titulo: String(b['t_' + k.slice(2)] || '').slice(0, 80), em: agora() };
      }
      salvarExtras({ ...e, canaisJogo });
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin?ok=1' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/teste') {
      const b = await lerCorpo(req);
      const e = extras();
      const t = e.testes.find((x) => x.id === String(b.id || ''));
      if (t) {
        if (b.acao === 'liberado' || b.acao === 'cliente') t.status = b.acao;
        if (b.acao === 'bonus') t.bonusDado = true;
        salvarExtras(e);
      }
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/bonus') {
      const b = await lerCorpo(req);
      salvarExtras({ ...extras(), bonusDias: Math.max(1, Math.min(90, Number(b.bonusDias) || 7)) });
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin?ok=1' });
    }
    if (req.method === 'POST' && rota === '/checkout/admin/config') {
      const b = await lerCorpo(req);
      const atual = config();
      const planos = [];
      for (let i = 0; i < 30; i++) {
        const nome = String(b[`plano_nome_${i}`] || '').trim();
        if (!nome) continue;
        const id = nome.toLowerCase().normalize('NFD').replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || `plano${i}`;
        planos.push({ id, nome, dias: Math.max(1, Number(b[`plano_dias_${i}`]) || 30), valor: Math.max(1, Number(b[`plano_valor_${i}`]) || 30) });
      }
      gravar(ARQ_CONFIG, {
        ...atual,
        gateway: ['chave', 'infinitepay', 'mercadopago'].includes(b.gateway) ? b.gateway : 'chave',
        pixChave: String(b.pixChave || '').trim(),
        pixNome: String(b.pixNome || '').trim(),
        pixCidade: String(b.pixCidade || '').trim(),
        mpToken: String(b.mpToken || '').trim() || atual.mpToken,
        mpEmailPagador: String(b.mpEmailPagador || '').trim() || atual.mpEmailPagador,
        ipHandle: String(b.ipHandle || '').trim().replace(/^\$/, ''),
        planos: planos.length ? planos : atual.planos,
        servidores: String(b.servidores || '').split(',').map((s) => s.trim()).filter(Boolean),
        whats: {
          url: String(b.w_url || '').trim(),
          apikey: String(b.w_apikey || '').trim() || atual.whats.apikey,
          instancia: String(b.w_instancia || '').trim(),
          numeroAdmin: soDigitos(b.w_numero),
          avisarCliente: b.w_cliente === 'on',
        },
        urlPublica: String(b.urlPublica || '').trim().replace(/\/$/, '') || atual.urlPublica,
        suporte: String(b.suporte || '').trim() || atual.suporte,
        renovacaoUrl: String(b.renovacaoUrl || '').trim(),
      });
      return enviar(res, 303, '', 'text/plain', { Location: '/checkout/admin?ok=1' });
    }
  }

  enviar(res, 404, pagina('Não encontrado', '<div class="card"><p>Página não encontrada.</p></div>'));
}

http.createServer((req, res) => {
  rotas(req, res).catch((e) => {
    console.error('Erro:', e);
    if (!res.headersSent) enviar(res, 500, pagina('Erro', '<div class="card"><p class="erro">Erro interno. Tente de novo.</p></div>'));
  });
}).listen(PORTA, process.env.ENDERECO || '127.0.0.1', () => console.log(`Checkout ZarkTV rodando em http://${process.env.ENDERECO || '127.0.0.1'}:${PORTA}/checkout`));
