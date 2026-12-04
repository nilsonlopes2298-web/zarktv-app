// Validação REAL da fonte esportiva (ESPN pública), para rodar NA VPS de homologação.
//   node validar-fonte.js
// Faz cerca de 45 consultas, uma a cada 0,5 s (devagar de propósito), e confere:
//   1. Os 15 campeonatos respondem.
//   2. A consulta por intervalo de datas é respeitada (nenhum jogo fora do intervalo pedido).
//   3. O intervalo bate com a consulta de um dia só (consistência).
//   4. Horários e fuso: cada jogo convertido para Fortaleza; lista os jogos perto da meia-noite.
//   5. Estados encontrados: agendado, ao vivo, intervalo, encerrado, prorrogação, pênaltis, adiado, suspenso.
//   6. Detalhes (lances, escalações, estatísticas, classificação) de um jogo por campeonato.
//   7. Falha da fonte: uma liga que não existe precisa dar erro tratado, sem derrubar nada.
// Grava validacao-AAAA-MM-DD.json na pasta atual. Não grava nada no painel de produção.
'use strict';
const fs = require('fs');
const path = require('path');
const { LIGAS, PROVEDORES, dataLocal, somarDias } = require(fs.existsSync(path.join(__dirname, '../esportes.js')) ? '../esportes' : './esportes');

const espn = PROVEDORES.espn;
const FUSO = 'America/Fortaleza';
const espera = (ms) => new Promise((r) => setTimeout(r, ms));
const horaLocal = (ms) => new Intl.DateTimeFormat('pt-BR', { timeZone: FUSO, day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }).format(new Date(ms));

async function pegar(url) {
  const t = Date.now();
  try {
    const r = await fetch(url, { signal: AbortSignal.timeout(15000), headers: { 'User-Agent': 'ZarkTV-SportsEngine/1.0 (homologacao)', Accept: 'application/json' } });
    const txt = await r.text();
    let json = null;
    try { json = JSON.parse(txt); } catch { /* não é JSON */ }
    return { ok: r.ok, status: r.status, ms: Date.now() - t, bytes: txt.length, json, cab: { cache: r.headers.get('cache-control'), limite: r.headers.get('x-ratelimit-limit') || r.headers.get('ratelimit-limit') } };
  } catch (e) {
    return { ok: false, status: 0, ms: Date.now() - t, bytes: 0, erro: e.message };
  }
}

(async () => {
  const agora = Date.now();
  const hoje = dataLocal(agora, FUSO);
  const de = somarDias(hoje, -2), ate = somarDias(hoje, 8);
  const relatorio = { geradoEm: new Date().toISOString(), hojeFortaleza: hoje, intervalo: [de, ate], ligas: [], criterios: {} };
  const estados = {};
  const meiaNoite = [];
  const hojeLista = [];
  let consultas = 0;

  console.log(`Validação da fonte — hoje em Fortaleza: ${hoje} · intervalo pedido: ${de} a ${ate}\n`);
  for (const lg of LIGAS) {
    const linha = { id: lg.id, nome: lg.nome };
    // 1 e 2: intervalo
    const r = await pegar(espn.urlPlacar(lg.id, de, ate)); consultas++;
    linha.status = r.status; linha.ms = r.ms; linha.kb = Math.round(r.bytes / 1024); linha.erro = r.erro || null;
    if (r.ok && r.json) {
      let jogos = [];
      try { jogos = espn.lerPlacar(lg.id, r.json).jogos; } catch (e) { linha.erro = 'formato: ' + e.message; }
      linha.jogos = jogos.length;
      const min = Date.parse(de + 'T00:00:00Z') - 86400_000, max = Date.parse(ate + 'T23:59:59Z') + 86400_000;
      linha.foraDoIntervalo = jogos.filter((j) => Date.parse(j.inicioUtc) < min || Date.parse(j.inicioUtc) > max).length;
      for (const j of jogos) {
        const chave = j.status.codigo || j.status.estado;
        estados[chave] = (estados[chave] || 0) + 1;
        const t = Date.parse(j.inicioUtc);
        const h = Number(new Intl.DateTimeFormat('en-GB', { timeZone: FUSO, hour: '2-digit', hour12: false }).format(new Date(t)));
        if (h >= 21 || h < 3) meiaNoite.push({ liga: lg.nome, jogo: `${j.casa.nome} x ${j.fora.nome}`, utc: j.inicioUtc, fortaleza: horaLocal(t), diaNoApp: dataLocal(t, FUSO) });
        if (dataLocal(t, FUSO) === hoje) hojeLista.push({ liga: lg.nome, hora: horaLocal(t), jogo: `${j.casa.nome} x ${j.fora.nome}`, estado: j.status.texto || j.status.estado, transmissao: j.transmissoes.join(', ') });
      }
      // 3: consistência com a consulta de um dia (hoje, no calendário UTC)
      await espera(500);
      const r1 = await pegar(`${espn.base}/${lg.id}/scoreboard?lang=pt&region=br&limit=300&dates=${hoje.replace(/-/g, '')}`); consultas++;
      if (r1.ok && r1.json) {
        const ids = new Set(jogos.map((j) => j.id));
        const doDia = espn.lerPlacar(lg.id, r1.json).jogos;
        linha.diaUnico = doDia.length;
        linha.faltandoNoIntervalo = doDia.filter((j) => !ids.has(j.id)).length;
      }
      // 6: detalhes de um jogo (ao vivo > encerrado mais recente > próximo)
      const alvo = jogos.find((j) => j.status.estado === 'in') || jogos.filter((j) => j.status.estado === 'post').sort((a, b) => b.inicioUtc.localeCompare(a.inicioUtc))[0] || jogos[0];
      if (alvo) {
        await espera(500);
        const rd = await pegar(espn.urlResumo(lg.id, alvo.id)); consultas++;
        if (rd.ok && rd.json) {
          const d = espn.lerResumo(rd.json);
          linha.detalhes = { jogo: `${alvo.casa.nome} x ${alvo.fora.nome}`, estado: alvo.status.estado, lances: d.lances.length, escalacao: !!(d.escalacoes.casa && d.escalacoes.casa.jogadores.length), estatisticas: d.estatisticas.length, classificacao: d.classificacao.length, kb: Math.round(rd.bytes / 1024) };
        } else linha.detalhes = { erro: rd.erro || 'HTTP ' + rd.status };
      }
    }
    relatorio.ligas.push(linha);
    console.log(`${(linha.status === 200 ? 'OK ' : 'ERRO')} ${lg.nome.padEnd(22)} ${String(linha.jogos ?? '-').padStart(3)} jogos · ${linha.ms} ms · ${linha.kb} KB${linha.foraDoIntervalo ? ' · ' + linha.foraDoIntervalo + ' FORA DO INTERVALO' : ''}${linha.faltandoNoIntervalo ? ' · ' + linha.faltandoNoIntervalo + ' faltando' : ''}${linha.erro ? ' · ' + linha.erro : ''}`);
    await espera(500);
  }

  // 7: falha tratada
  const rf = await pegar(espn.urlPlacar('liga.que.nao.existe', de, ate)); consultas++;
  relatorio.falhaTratada = { status: rf.status, erro: rf.erro || null };

  const ok = relatorio.ligas.filter((l) => l.status === 200);
  relatorio.criterios = {
    ligasRespondendo: `${ok.length}/15`,
    intervaloRespeitado: ok.every((l) => !l.foraDoIntervalo),
    intervaloConsistenteComDiaUnico: ok.every((l) => !l.faltandoNoIntervalo),
    detalhesDisponiveis: ok.filter((l) => l.detalhes && !l.detalhes.erro).length + '/' + ok.length,
    falhaDaFonteTratada: rf.status !== 200,
    consultasFeitas: consultas,
    tempoMedioMs: Math.round(ok.reduce((s, l) => s + l.ms, 0) / Math.max(1, ok.length)),
    tamanhoMedioKB: Math.round(ok.reduce((s, l) => s + l.kb, 0) / Math.max(1, ok.length)),
  };
  relatorio.estados = estados;
  relatorio.pertoDaMeiaNoite = meiaNoite;
  relatorio.jogosDeHoje = hojeLista;

  console.log('\nCritérios:', JSON.stringify(relatorio.criterios, null, 2));
  console.log('\nEstados encontrados (código da fonte → quantidade):', JSON.stringify(estados));
  console.log(`\nJogos perto da meia-noite (21h–3h em Fortaleza): ${meiaNoite.length}`);
  for (const m of meiaNoite.slice(0, 12)) console.log(`  ${m.fortaleza} (UTC ${m.utc.slice(0, 16)}) → dia no app ${m.diaNoApp} · ${m.jogo} · ${m.liga}`);
  console.log(`\nJogos de HOJE (${hoje}) para conferir com uma fonte confiável (ge.globo, site do campeonato):`);
  for (const j of hojeLista.sort((a, b) => a.hora.localeCompare(b.hora))) console.log(`  ${j.hora} · ${j.jogo} · ${j.liga} · ${j.estado}${j.transmissao ? ' · ' + j.transmissao : ''}`);
  const arq = `validacao-${hoje}.json`;
  fs.writeFileSync(arq, JSON.stringify(relatorio, null, 2));
  console.log(`\nRelatório completo: ${path.resolve(arq)}`);
})();
