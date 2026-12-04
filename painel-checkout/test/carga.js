// Teste de carga LOCAL do motor esportivo (nunca contra a produção).
// Rodar: node painel-checkout/test/carga.js
// Simula um dia cheio (120 jogos) e N aparelhos pedindo a lista ao mesmo tempo, com e sem ETag.
'use strict';
const http = require('http');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { criarMotor, rotasEsportes, LIGAS } = require('../esportes');

const agora = Date.now();
const porLiga = {};
LIGAS.forEach((l, i) => {
  porLiga[l.id] = Array.from({ length: 8 }, (_, k) => ({
    id: `${i}${k}`, date: new Date(agora + (k - 2) * 3600_000).toISOString(),
    status: { displayClock: "30'", period: 1, type: { state: k < 2 ? 'in' : 'pre', name: k < 2 ? 'STATUS_IN_PROGRESS' : 'STATUS_SCHEDULED', shortDetail: '' } },
    competitions: [{ competitors: [
      { homeAway: 'home', score: '1', team: { id: '1', shortDisplayName: 'Time de teste casa', logo: 'https://a.espncdn.com/i/teamlogos/soccer/500/0000.png' } },
      { homeAway: 'away', score: '0', team: { id: '2', shortDisplayName: 'Time de teste fora', logo: 'https://a.espncdn.com/i/teamlogos/soccer/500/0001.png' } },
    ], broadcasts: [{ names: ['Premiere'] }] }],
  }));
});
const fetch = async (url) => ({ ok: true, json: async () => ({ events: porLiga[url.split('/soccer/')[1].split('/')[0]] }) });

function pedir(porta, caminho, cab) {
  return new Promise((ok) => {
    const t = process.hrtime.bigint();
    http.get({ host: '127.0.0.1', port: porta, path: caminho, headers: cab, agent: false }, (r) => {
      let n = 0;
      r.on('data', (c) => { n += c.length; });
      r.on('end', () => ok({ ms: Number(process.hrtime.bigint() - t) / 1e6, status: r.statusCode, etag: r.headers.etag, bytes: n }));
    }).on('error', () => ok({ ms: NaN, status: 0, bytes: 0 }));
  });
}
const pct = (arr, p) => { const a = arr.filter((x) => !Number.isNaN(x)).sort((x, y) => x - y); return a[Math.min(a.length - 1, Math.floor(a.length * p))]; };

(async () => {
  const motor = criarMotor({ dadosDir: fs.mkdtempSync(path.join(os.tmpdir(), 'carga-')), fetch, semGravar: true, log: () => {} });
  for (const l of LIGAS) await motor.atualizarLiga(l.id);
  const srv = http.createServer(async (req, res) => {
    if (!(await rotasEsportes(req, res, { motor, ativo: () => true, ip: String(Math.random()) }))) { res.writeHead(404); res.end(); }
  }).listen(0, '127.0.0.1');
  await new Promise((r) => srv.once('listening', r));
  const porta = srv.address().port;
  const primeira = await pedir(porta, '/checkout/api/sports/v1/matches', { 'Accept-Encoding': 'gzip' });
  const semGzip = await pedir(porta, '/checkout/api/sports/v1/matches', {});
  console.log(`Lista do dia: ${motor.jogosDoDia({}).length} jogos · ${semGzip.bytes} bytes sem compactar · ${primeira.bytes} bytes com gzip`);

  for (const [nome, simultaneos, total, cab] of [
    ['100 aparelhos, lista nova (gzip)', 100, 2000, { 'Accept-Encoding': 'gzip' }],
    ['500 aparelhos, lista nova (gzip)', 500, 5000, { 'Accept-Encoding': 'gzip' }],
    ['1000 aparelhos, já com a lista (304)', 1000, 10000, { 'Accept-Encoding': 'gzip', 'If-None-Match': primeira.etag }],
  ]) {
    const tempos = [];
    let erros = 0, bytes = 0, n304 = 0, feitos = 0;
    const t0 = Date.now();
    await Promise.all(Array.from({ length: simultaneos }, async () => {
      while (feitos < total) {
        feitos++;
        const r = await pedir(porta, '/checkout/api/sports/v1/matches', cab);
        if (r.status !== 200 && r.status !== 304) erros++;
        if (r.status === 304) n304++;
        bytes += r.bytes;
        tempos.push(r.ms);
      }
    }));
    const seg = (Date.now() - t0) / 1000;
    console.log(`${nome}: ${tempos.length} pedidos em ${seg.toFixed(1)} s (${Math.round(tempos.length / seg)}/s) · p50 ${pct(tempos, 0.5).toFixed(1)} ms · p95 ${pct(tempos, 0.95).toFixed(1)} ms · erros ${erros} · 304: ${n304} · ${(bytes / 1024).toFixed(0)} KB enviados`);
  }
  const mem = process.memoryUsage();
  console.log(`Memória do processo no fim: ${(mem.rss / 1048576).toFixed(0)} MB (RSS) · consultas à "fonte" no teste: ${motor._metricas.externas}`);
  srv.close();
})();
