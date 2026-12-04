// Testes do Zark Sports Engine (Fase 1). Rodar: node --test painel-checkout/test/
// Sem rede: a "ESPN" aqui é uma função falsa que devolve respostas no mesmo formato da real.
// Os jogos abaixo são DADOS DE TESTE (times e placares inventados), usados só para conferir a lógica.
'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const http = require('http');
const zlib = require('zlib');
const { criarMotor, rotasEsportes, dataLocal, somarDias, fusoValido } = require('../esportes');

const H = 3600_000, MIN = 60_000;

function evento(id, dataIso, estado = 'pre', extra = {}) {
  return {
    id, date: dataIso,
    status: { displayClock: extra.relogio || "0'", period: extra.periodo || 0, type: { state: estado, name: extra.codigo || (estado === 'in' ? 'STATUS_IN_PROGRESS' : estado === 'post' ? 'STATUS_FULL_TIME' : 'STATUS_SCHEDULED'), shortDetail: extra.texto || '', completed: estado === 'post' } },
    competitions: [{
      competitors: [
        { homeAway: 'home', score: extra.placarCasa ?? '0', team: { id: '1', shortDisplayName: 'Time Casa ' + id, logo: 'https://exemplo/a.png' } },
        { homeAway: 'away', score: extra.placarFora ?? '0', team: { id: '2', shortDisplayName: 'Time Fora ' + id, logo: 'https://exemplo/b.png' } },
      ],
      broadcasts: [{ names: ['Premiere'] }],
    }],
  };
}

/** "ESPN" falsa: cada liga devolve os eventos de `porLiga`; conta as chamadas e pode falhar. */
function espnFalsa(porLiga) {
  const f = async (url) => {
    f.chamadas.push(url);
    if (f.falhar) throw new Error('fonte fora do ar');
    if (url.includes('/summary')) {
      const corpo = f.resumo || { keyEvents: [{ type: { text: 'Goal' }, clock: { displayValue: "12'" }, participants: [{ athlete: { displayName: 'Jogador X' } }], team: { id: '1' } }], header: { competitions: [{ competitors: [{ homeAway: 'home', id: '1' }] }] } };
      return { ok: true, status: 200, json: async () => corpo };
    }
    const liga = url.split('/soccer/')[1].split('/')[0];
    return { ok: true, status: 200, json: async () => ({ leagues: [{ name: 'Liga ' + liga }], events: porLiga[liga] || [] }) };
  };
  f.chamadas = [];
  return f;
}

function novoMotor(porLiga, agoraMs, extra = {}) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'esportes-'));
  const relogio = { t: agoraMs };
  const fetch = espnFalsa(porLiga);
  const motor = criarMotor({ dadosDir: dir, fetch, agora: () => relogio.t, ligas: [{ id: 'bra.1', nome: 'A', peso: 100 }, { id: 'eng.1', nome: 'B', peso: 70 }], semGravar: true, log: () => {}, ...extra });
  return { motor, fetch, relogio, dir };
}

// ----------------------------------------------------------------- datas e fuso

test('virada de dia: 23:30 em Fortaleza ainda é o mesmo dia; 00:30 já é o dia seguinte', () => {
  assert.strictEqual(dataLocal(Date.parse('2026-12-05T02:30:00Z'), 'America/Fortaleza'), '2026-12-04');
  assert.strictEqual(dataLocal(Date.parse('2026-12-05T03:30:00Z'), 'America/Fortaleza'), '2026-12-05');
});

test('fusos diferentes: o mesmo jogo cai em dias diferentes conforme o fuso do cliente', () => {
  const t = Date.parse('2026-12-05T01:00:00Z'); // 22:00 em Fortaleza, 02:00 em Lisboa
  assert.strictEqual(dataLocal(t, 'America/Fortaleza'), '2026-12-04');
  assert.strictEqual(dataLocal(t, 'Europe/Lisbon'), '2026-12-05');
  assert.strictEqual(dataLocal(t, 'America/Manaus'), '2026-12-04');
});

test('somarDias atravessa mês e ano', () => {
  assert.strictEqual(somarDias('2026-12-31', 1), '2027-01-01');
  assert.strictEqual(somarDias('2026-03-01', -1), '2026-02-28');
});

test('fuso inválido é recusado (cai no padrão America/Fortaleza na API)', () => {
  assert.strictEqual(fusoValido('America/Fortaleza'), true);
  assert.strictEqual(fusoValido('Lua/Base'), false);
  assert.strictEqual(fusoValido(''), false);
});

test('a consulta à fonte leva datas explícitas (ontem-1 até hoje+8)', async () => {
  const agora = Date.parse('2026-12-04T15:00:00Z');
  const { motor, fetch } = novoMotor({}, agora);
  await motor.atualizarLiga('bra.1');
  assert.match(fetch.chamadas[0], /dates=20261202-20261212/);
});

test('jogo de ontem não aparece em hoje; jogo às 00:30 de amanhã também não', async () => {
  const agora = Date.parse('2026-12-04T15:00:00Z'); // 12:00 em Fortaleza
  const { motor } = novoMotor({ 'bra.1': [
    evento('ontem', '2026-12-03T23:00Z', 'post'),        // 20:00 de ontem
    evento('hoje', '2026-12-04T22:00Z'),                 // 19:00 de hoje
    evento('noite', '2026-12-05T02:30Z'),                // 23:30 de hoje
    evento('madrugada', '2026-12-05T03:30Z'),            // 00:30 de amanhã
  ] }, agora);
  await motor.atualizarLiga('bra.1');
  const hoje = motor.jogosDoDia({}).map((j) => j.id);
  assert.deepStrictEqual(hoje.sort(), ['hoje', 'noite']);
  assert.deepStrictEqual(motor.jogosDoDia({ data: '2026-12-05' }).map((j) => j.id), ['madrugada']);
  assert.deepStrictEqual(motor.jogosDoDia({ data: '2026-12-03' }).map((j) => j.id), ['ontem']);
});

test('calendário traz ontem, hoje e os 7 dias seguintes com contagem', async () => {
  const agora = Date.parse('2026-12-04T15:00:00Z');
  const { motor } = novoMotor({ 'bra.1': [evento('a', '2026-12-04T22:00Z'), evento('b', '2026-12-06T22:00Z')] }, agora);
  await motor.atualizarLiga('bra.1');
  const c = motor.calendario();
  assert.strictEqual(c.hoje, '2026-12-04');
  assert.strictEqual(c.dias.length, 9);
  assert.strictEqual(c.dias.find((d) => d.data === '2026-12-04').jogos, 1);
  assert.strictEqual(c.dias.find((d) => d.data === '2026-12-06').jogos, 1);
});

// ----------------------------------------------------------------- cache, deduplicação e falhas

test('duas atualizações ao mesmo tempo viram UMA consulta (deduplicação)', async () => {
  const { motor, fetch } = novoMotor({ 'bra.1': [evento('a', '2026-12-04T22:00Z')] }, Date.parse('2026-12-04T15:00:00Z'));
  await Promise.all([motor.atualizarLiga('bra.1'), motor.atualizarLiga('bra.1'), motor.atualizarLiga('bra.1')]);
  assert.strictEqual(fetch.chamadas.length, 1);
  assert.strictEqual(motor._metricas.dedup, 2);
});

test('fonte fora do ar: mantém o último placar, faz backoff e marca desatualizado (nunca inventa)', async () => {
  const { motor, fetch, relogio } = novoMotor({ 'bra.1': [evento('a', '2026-12-04T14:00Z', 'in', { placarCasa: '2', placarFora: '1' })] }, Date.parse('2026-12-04T15:00:00Z'));
  await motor.passo();
  assert.strictEqual(motor.jogosDoDia({})[0].casa.placar, '2');
  fetch.falhar = true;
  const intervalos = [];
  for (let i = 0; i < 4; i++) {
    relogio.t = motor._porLiga['bra.1'].proxima + 1;
    await motor.passo();
    intervalos.push(motor._porLiga['bra.1'].intervalo);
  }
  assert.deepStrictEqual(intervalos, [60_000, 120_000, 240_000, 480_000]); // backoff exponencial
  const j = motor.jogosDoDia({})[0];
  assert.strictEqual(j.casa.placar, '2'); // o último dado bom continua
  assert.strictEqual(j.desatualizado, true);
});

test('não volta no tempo: placar encerrado não é trocado por um "ao vivo" antigo da fonte', async () => {
  const agora = Date.parse('2026-12-04T17:00:00Z');
  const porLiga = { 'bra.1': [evento('a', '2026-12-04T14:00Z', 'post', { placarCasa: '3' })] };
  const { motor } = novoMotor(porLiga, agora);
  await motor.atualizarLiga('bra.1');
  porLiga['bra.1'] = [evento('a', '2026-12-04T14:00Z', 'in', { placarCasa: '2' })];
  await motor.atualizarLiga('bra.1');
  const j = motor.jogo('a');
  assert.strictEqual(j.status.estado, 'post');
  assert.strictEqual(j.casa.placar, '3');
});

test('jogo adiado pode voltar de "ao vivo" para "agendado" (exceção à regra acima)', async () => {
  const porLiga = { 'bra.1': [evento('a', '2026-12-04T14:00Z', 'in')] };
  const { motor } = novoMotor(porLiga, Date.parse('2026-12-04T15:00:00Z'));
  await motor.atualizarLiga('bra.1');
  porLiga['bra.1'] = [evento('a', '2026-12-04T14:00Z', 'pre', { codigo: 'STATUS_POSTPONED', texto: 'Adiado' })];
  await motor.atualizarLiga('bra.1');
  assert.strictEqual(motor.jogo('a').status.codigo, 'STATUS_POSTPONED');
});

test('jogo que sumiu da fonte fica marcado, não é apagado', async () => {
  const porLiga = { 'bra.1': [evento('a', '2026-12-04T22:00Z'), evento('b', '2026-12-04T23:00Z')] };
  const { motor } = novoMotor(porLiga, Date.parse('2026-12-04T15:00:00Z'));
  await motor.atualizarLiga('bra.1');
  porLiga['bra.1'] = [evento('a', '2026-12-04T22:00Z')];
  await motor.atualizarLiga('bra.1');
  assert.strictEqual(motor.jogo('b').sumiuDaFonte, true);
});

test('o cache sobrevive a reiniciar o painel (persistência em arquivo)', async () => {
  const { motor, dir } = novoMotor({ 'bra.1': [evento('a', '2026-12-04T22:00Z')] }, Date.parse('2026-12-04T15:00:00Z'), { semGravar: false });
  await motor.atualizarLiga('bra.1');
  motor.gravar();
  const outro = criarMotor({ dadosDir: dir, fetch: async () => { throw new Error('sem rede'); }, agora: () => Date.parse('2026-12-04T15:05:00Z'), ligas: [{ id: 'bra.1', nome: 'A' }], log: () => {} });
  assert.strictEqual(outro.jogo('a').casa.nome, 'Time Casa a');
});

// ----------------------------------------------------------------- atualização adaptativa

test('intervalos: ao vivo 45 s, intervalo 2 min, perto 3 min, mais tarde 12 min, só outros dias 45 min', async () => {
  const agora = Date.parse('2026-12-04T15:00:00Z'); // 12:00 em Fortaleza
  const casos = [
    [[evento('a', '2026-12-04T14:30Z', 'in')], 45_000],
    [[evento('a', '2026-12-04T14:00Z', 'in', { codigo: 'STATUS_HALFTIME' })], 120_000],
    [[evento('a', '2026-12-04T15:40Z')], 3 * MIN],
    [[evento('a', '2026-12-04T22:00Z')], 12 * MIN],
    [[evento('a', '2026-12-06T22:00Z')], 45 * MIN],
  ];
  for (const [evs, esperado] of casos) {
    const { motor } = novoMotor({ 'bra.1': evs }, agora);
    motor._porLiga['eng.1'].proxima = Infinity; // só a liga testada
    await motor.passo();
    assert.strictEqual(motor._porLiga['bra.1'].intervalo, esperado, JSON.stringify(evs[0].status.type));
  }
});

test('detalhes: segunda consulta vem do cache; ao vivo expira em 45 s; encerrado e final não consulta mais', async () => {
  const agora = Date.parse('2026-12-04T15:00:00Z');
  const { motor, fetch, relogio } = novoMotor({ 'bra.1': [evento('vivo', '2026-12-04T14:30Z', 'in'), evento('fim', '2026-12-04T09:00Z', 'post')] }, agora);
  await motor.atualizarLiga('bra.1');
  const antes = fetch.chamadas.length;
  const d1 = await motor.detalhes('vivo');
  await motor.detalhes('vivo');
  assert.strictEqual(fetch.chamadas.length, antes + 1);
  assert.strictEqual(d1.lances[0].tipo, 'gol');
  relogio.t += 46_000;
  await motor.detalhes('vivo');
  assert.strictEqual(fetch.chamadas.length, antes + 2);
  await motor.detalhes('fim'); // 6 h depois do início: vira versão final
  relogio.t += 24 * H;
  await motor.detalhes('fim');
  assert.strictEqual(fetch.chamadas.length, antes + 3);
});

// ----------------------------------------------------------------- API HTTP

function servidor(motor, ligado = true) {
  return new Promise((ok) => {
    const s = http.createServer(async (req, res) => {
      if (!(await rotasEsportes(req, res, { motor, ativo: () => ligado, ip: req.socket.remoteAddress + Math.random(), canaisPainel: (id) => (id === 'a' ? ['SPORTV 2'] : []) }))) { res.writeHead(404); res.end(); }
    }).listen(0, '127.0.0.1', () => ok(s));
  });
}
function pedir(porta, caminho, cab = {}) {
  return new Promise((ok, erro) => {
    http.get({ host: '127.0.0.1', port: porta, path: caminho, headers: cab }, (r) => {
      const partes = [];
      r.on('data', (c) => partes.push(c));
      r.on('end', () => ok({ status: r.statusCode, cab: r.headers, corpo: Buffer.concat(partes) }));
    }).on('error', erro);
  });
}

test('API: lista do dia, ETag/304, gzip, data inválida e chave desligada', async () => {
  const { motor } = novoMotor({ 'bra.1': [evento('a', new Date(Date.now() + 2 * H).toISOString())] }, Date.now());
  await motor.atualizarLiga('bra.1');
  const s = await servidor(motor);
  const porta = s.address().port;
  try {
    const r1 = await pedir(porta, '/checkout/api/sports/v1/matches');
    assert.strictEqual(r1.status, 200);
    const corpo = JSON.parse(r1.corpo);
    assert.strictEqual(corpo.fuso, 'America/Fortaleza');
    assert.deepStrictEqual(corpo.jogos[0].canaisPainel, ['SPORTV 2']);
    const r2 = await pedir(porta, '/checkout/api/sports/v1/matches', { 'If-None-Match': r1.cab.etag });
    assert.strictEqual(r2.status, 304);
    assert.strictEqual(r2.corpo.length, 0);
    // Resposta grande (> 1 KB) vai compactada; pequena vai normal.
    for (let i = 0; i < 30; i++) await motor.atualizarLiga('bra.1');
    const r3 = await pedir(porta, '/checkout/api/sports/v1/matches?date=' + corpo.data, { 'Accept-Encoding': 'gzip' });
    const texto = r3.cab['content-encoding'] === 'gzip' ? zlib.gunzipSync(r3.corpo) : r3.corpo;
    assert.strictEqual(JSON.parse(texto).jogos.length, 1);
    const r4 = await pedir(porta, '/checkout/api/sports/v1/calendar', { 'Accept-Encoding': 'gzip' });
    assert.strictEqual(r4.cab['content-encoding'] === 'gzip' ? 'gzip' : 'normal', r4.corpo.length > 1024 ? 'gzip' : 'normal');
    assert.strictEqual((await pedir(porta, '/checkout/api/sports/v1/matches?date=amanha')).status, 400);
    const r5 = await pedir(porta, '/checkout/api/sports/v1/matches/a');
    assert.strictEqual(JSON.parse(r5.corpo).detalhes.lances.length, 1);
    assert.strictEqual((await pedir(porta, '/checkout/api/sports/v1/matches/naoexiste')).status, 404);
    assert.strictEqual((await pedir(porta, '/checkout/api/sports/v1/health')).status, 200);
  } finally { s.close(); }
  const desl = await servidor(motor, false);
  try {
    assert.strictEqual((await pedir(desl.address().port, '/checkout/api/sports/v1/matches')).status, 503);
    assert.strictEqual((await pedir(desl.address().port, '/checkout/api/sports/v1/health')).status, 200);
  } finally { desl.close(); }
});

test('rotas fora de /checkout/api/sports/v1 não são tocadas (o resto do painel segue igual)', async () => {
  const { motor } = novoMotor({}, Date.now());
  const res = { writeHead() { throw new Error('não devia responder'); }, end() {} };
  assert.strictEqual(await rotasEsportes({ method: 'GET', url: '/checkout/api/status', headers: {} }, res, { motor, ativo: () => true }), false);
});

// ----------------------------------------------------------------- cenário de economia (critério: -95%)

test('cenário 100 aparelhos x 60 min: consultas à fonte caem mais de 95%', async () => {
  // Hoje: cada aparelho com a aba aberta faz 15 consultas por minuto (uma por campeonato).
  const aparelhos = 100, minutos = 60, ligasReais = 15;
  const hoje = aparelhos * minutos * ligasReais; // 90.000
  // Motor: 15 ligas, uma delas com jogo ao vivo o tempo todo (pior caso), as outras com jogo mais tarde.
  const porLiga = {};
  const ligas = [];
  for (let i = 0; i < ligasReais; i++) {
    const id = 'l' + i;
    ligas.push({ id, nome: id, peso: 1 });
    porLiga[id] = [i === 0 ? evento(id + 'v', '2026-12-04T14:30Z', 'in') : evento(id + 'p', '2026-12-04T22:00Z')];
  }
  const relogio = { t: Date.parse('2026-12-04T15:00:00Z') };
  const fetch = async (url) => { fetch.n++; const id = url.split('/soccer/')[1].split('/')[0]; return { ok: true, json: async () => ({ events: porLiga[id] }) }; };
  fetch.n = 0;
  const motor = criarMotor({ dadosDir: fs.mkdtempSync(path.join(os.tmpdir(), 'esp-')), fetch, agora: () => relogio.t, ligas, semGravar: true, log: () => {} });
  for (let s = 0; s < minutos * 60; s += 15) { await motor.passo(); relogio.t += 15_000; }
  const reducao = 1 - fetch.n / hoje;
  console.log(`    consultas: hoje ${hoje} · com o motor ${fetch.n} · redução ${(reducao * 100).toFixed(2)}%`);
  assert.ok(reducao > 0.95);
});

// ----------------------------------------------------------------- Etapa 2: segurança do cache

test('arquivo corrompido: guarda uma cópia, usa o backup e não derruba o motor', async () => {
  const { motor, dir } = novoMotor({ 'bra.1': [evento('a', '2026-12-04T22:00Z')] }, Date.parse('2026-12-04T15:00:00Z'), { semGravar: false });
  await motor.atualizarLiga('bra.1');
  motor.gravar();                                   // 1ª gravação
  await motor.atualizarLiga('bra.1');
  motor.gravar();                                   // 2ª: a 1ª vira .bak
  fs.writeFileSync(path.join(dir, 'esportes.json'), '{"jogos": {"a": ');   // desligou no meio da gravação
  const outro = criarMotor({ dadosDir: dir, fetch: async () => { throw new Error('sem rede'); }, agora: () => Date.parse('2026-12-04T15:01:00Z'), ligas: [{ id: 'bra.1', nome: 'A' }], log: () => {} });
  assert.strictEqual(outro.jogo('a').casa.nome, 'Time Casa a');                    // veio do backup
  assert.ok(fs.readdirSync(dir).some((f) => f.startsWith('esportes.json.corrompido-')));
});

test('arquivo de outra versão da estrutura é ignorado (não mistura formatos)', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'esp-v-'));
  fs.writeFileSync(path.join(dir, 'esportes.json'), JSON.stringify({ versaoEstrutura: 99, jogos: { x: {} } }));
  const m = criarMotor({ dadosDir: dir, fetch: async () => ({}), ligas: [{ id: 'bra.1', nome: 'A' }], log: () => {} });
  assert.strictEqual(m.jogo('x'), null);
});

test('resposta inválida ou grande demais da fonte é recusada e o último dado bom continua', async () => {
  const agora = Date.parse('2026-12-04T15:00:00Z');
  let modo = 'ok';
  const fetch = async () => {
    if (modo === 'texto') return { ok: true, json: async () => 'oi' };
    if (modo === 'events') return { ok: true, json: async () => ({ events: { nao: 'lista' } }) };
    if (modo === 'grande') return { ok: true, headers: { get: () => String(50 * 1024 * 1024) }, json: async () => ({}) };
    return { ok: true, json: async () => ({ events: [evento('a', '2026-12-04T22:00Z')] }) };
  };
  const m = criarMotor({ dadosDir: fs.mkdtempSync(path.join(os.tmpdir(), 'esp-i-')), fetch, agora: () => agora, ligas: [{ id: 'bra.1', nome: 'A' }], semGravar: true, log: () => {} });
  await m.atualizarLiga('bra.1');
  for (modo of ['texto', 'events', 'grande']) await assert.rejects(m.atualizarLiga('bra.1'));
  assert.strictEqual(m.jogo('a').casa.nome, 'Time Casa a');
});

test('id estranho vindo da fonte é descartado (proteção da API)', async () => {
  const ev = evento('../../etc', '2026-12-04T22:00Z');
  const { motor } = novoMotor({ 'bra.1': [ev, evento('ok1', '2026-12-04T22:00Z')] }, Date.parse('2026-12-04T15:00:00Z'));
  await motor.atualizarLiga('bra.1');
  assert.deepStrictEqual(motor.jogosDoDia({}).map((j) => j.id), ['ok1']);
});

test('disjuntor: depois de 6 falhas seguidas para de consultar por 5 min e volta testando uma liga', async () => {
  const ligas = Array.from({ length: 8 }, (_, i) => ({ id: 'l' + i, nome: 'L' + i }));
  const relogio = { t: Date.parse('2026-12-04T15:00:00Z') };
  const fetch = async () => { fetch.n++; throw new Error('fora do ar'); };
  fetch.n = 0;
  const m = criarMotor({ dadosDir: fs.mkdtempSync(path.join(os.tmpdir(), 'esp-d-')), fetch, agora: () => relogio.t, ligas, semGravar: true, log: () => {} });
  await m.passo(); await m.passo();                 // 4 + 4 = 8 tentativas, abre depois da 6ª
  const antes = fetch.n;
  assert.strictEqual(m._disjuntor.aberturas >= 1, true);
  relogio.t += 2 * MIN; await m.passo();
  assert.strictEqual(fetch.n, antes);               // aberto: nenhuma consulta
  relogio.t += 4 * MIN;
  for (const l of ligas) m._porLiga[l.id].proxima = 0;
  await m.passo();
  assert.strictEqual(fetch.n, antes + 1);           // meio-aberto: só uma liga testada
});

test('trava: um segundo processo vivo na mesma pasta não grava por cima', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'esp-t-'));
  fs.writeFileSync(path.join(dir, 'esportes.trava'), String(process.ppid)); // outro processo vivo
  const m = criarMotor({ dadosDir: dir, fetch: async () => ({}), ligas: [{ id: 'bra.1', nome: 'A' }], log: () => {} });
  assert.strictEqual(m.saude().arquivo.gravando, false);
});

// ---- Provedores substituíveis e partidas manuais ----
const { lerLinhaManual } = require('../esportes');

test('partida manual: lê a linha, não inventa placar e recusa linha inválida', () => {
  const j = lerLinhaManual('2026-12-10 21:30 | Copa da Cidade | Time A x Time B');
  assert.equal(j.liga.nome, 'Copa da Cidade');
  assert.equal(j.status.estado, 'pre');
  assert.equal(j.casa.placar, null);
  assert.equal(j.inicioUtc, '2026-12-11T00:30:00.000Z');
  const fim = lerLinhaManual('2026-12-10 21:30 | Copa | Time A x Time B | post | 2-1');
  assert.equal(fim.casa.placar, '2'); assert.equal(fim.fora.placar, '1');
  assert.equal(lerLinhaManual('qualquer coisa'), null);
  assert.equal(lerLinhaManual('2026-12-10 21:30 | Copa | só um time'), null);
});

test('sem fonte externa (provedor nenhum): não consulta nada e mostra as partidas manuais', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'esp-'));
  let chamadas = 0;
  const motor = criarMotor({ dadosDir: dir, provedor: 'nenhum', semGravar: true, fetch: async () => { chamadas++; throw new Error('não devia consultar'); },
    agora: () => Date.parse('2026-12-10T15:00:00Z'), partidasManuais: () => ['2026-12-10 21:30 | Copa da Cidade | Time A x Time B'] });
  await motor.passo();
  assert.equal(chamadas, 0);
  const lista = motor.jogosDoDia({ data: '2026-12-10' });
  assert.equal(lista.length, 1); assert.equal(lista[0].manual, true); assert.equal(lista[0].desatualizado, false);
  assert.equal(await motor.detalhes('qualquer'), null);
  assert.equal(motor.calendario().dias.find((d) => d.data === '2026-12-10').jogos, 1);
});
