// ZarkTV — Zark Sports Engine (Fase 1)
// Motor esportivo central: busca os jogos UMA vez na fonte e entrega uma lista pronta para todos os apps.
//
//  - Provedores substituíveis (hoje só a ESPN pública; ver PROVEDORES).
//  - Datas pedidas explicitamente à fonte e filtradas no fuso do cliente (padrão America/Fortaleza).
//  - Atualização adaptativa por campeonato (ao vivo, perto do início, mais tarde, outros dias).
//  - Cache compartilhado + persistência em JSON (mesmo padrão do painel), deduplicação, timeout e backoff.
//  - Se a fonte falhar, mantém os últimos dados e marca "desatualizado". Nunca inventa placar.
//  - API: /checkout/api/sports/v1/{health,matches,matches/<id>,leagues,calendar} com ETag e gzip.
//
// Sem dependências externas: só Node 18+.

'use strict';
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');
const crypto = require('crypto');

const FUSO_PADRAO = 'America/Fortaleza';
const PREFIXO = '/checkout/api/sports/v1';

// ---------------------------------------------------------------------------------------------
// Datas e fusos
// ---------------------------------------------------------------------------------------------

const fusoValido = (tz) => {
  if (!tz || typeof tz !== 'string' || tz.length > 64) return false;
  try { new Intl.DateTimeFormat('en-CA', { timeZone: tz }); return true; } catch { return false; }
};

const formatos = new Map(); // um formatador por fuso (criar um a cada chamada é caro)
/** "AAAA-MM-DD" do instante `ms` no fuso `tz`. */
function dataLocal(ms, tz = FUSO_PADRAO) {
  try {
    let f = formatos.get(tz);
    if (!f) {
      f = new Intl.DateTimeFormat('en-CA', { timeZone: tz, year: 'numeric', month: '2-digit', day: '2-digit' });
      if (formatos.size < 200) formatos.set(tz, f);
    }
    return f.format(new Date(ms));
  } catch {
    // Sem ICU completo: Fortaleza é UTC-3 o ano todo.
    return new Date(ms - 3 * 3600_000).toISOString().slice(0, 10);
  }
}

/** Soma `n` dias a "AAAA-MM-DD" (sem fuso: conta no calendário). */
function somarDias(data, n) {
  const d = new Date(data + 'T12:00:00Z');
  d.setUTCDate(d.getUTCDate() + n);
  return d.toISOString().slice(0, 10);
}

const semHifen = (data) => data.replace(/-/g, '');
const dataValida = (s) => typeof s === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(s) && !Number.isNaN(Date.parse(s + 'T00:00:00Z'));

// ---------------------------------------------------------------------------------------------
// Provedores
// ---------------------------------------------------------------------------------------------

const LIGAS = [
  { id: 'bra.1', nome: 'Brasileirão Série A', peso: 100 },
  { id: 'conmebol.libertadores', nome: 'Libertadores', peso: 95 },
  { id: 'bra.copa_do_brazil', nome: 'Copa do Brasil', peso: 90 },
  { id: 'fifa.world', nome: 'Copa do Mundo', peso: 100 },
  { id: 'uefa.champions', nome: 'Champions League', peso: 85 },
  { id: 'conmebol.sudamericana', nome: 'Sul-Americana', peso: 75 },
  { id: 'bra.2', nome: 'Brasileirão Série B', peso: 60 },
  { id: 'eng.1', nome: 'Premier League', peso: 70 },
  { id: 'esp.1', nome: 'LaLiga', peso: 65 },
  { id: 'ita.1', nome: 'Serie A (Itália)', peso: 55 },
  { id: 'ger.1', nome: 'Bundesliga', peso: 50 },
  { id: 'fra.1', nome: 'Ligue 1', peso: 45 },
  { id: 'por.1', nome: 'Liga Portugal', peso: 45 },
  { id: 'uefa.europa', nome: 'Liga Europa', peso: 50 },
  { id: 'arg.1', nome: 'Liga Argentina', peso: 40 },
];

/**
 * Provedor ESPN (site.api.espn.com). Pública e sem chave, mas NÃO documentada nem garantida:
 * pode mudar de formato ou limitar o volume sem aviso. Por isso o motor consulta pouco e guarda o último dado bom.
 */
const espn = {
  id: 'espn',
  nome: 'ESPN (API pública, não oficial)',
  base: 'https://site.api.espn.com/apis/site/v2/sports/soccer',
  urlPlacar(liga, de, ate) {
    return `${this.base}/${liga}/scoreboard?lang=pt&region=br&limit=300&dates=${semHifen(de)}-${semHifen(ate)}`;
  },
  urlResumo(liga, id) {
    return `${this.base}/${liga}/summary?event=${encodeURIComponent(id)}&lang=pt&region=br`;
  },
  /** Converte a resposta do placar no formato do motor. Ignora o que não tiver id, data ou os dois times. */
  lerPlacar(liga, raiz) {
    const lg = (raiz && raiz.leagues && raiz.leagues[0]) || {};
    const ligaInfo = { id: liga, nome: lg.name || lg.abbreviation || liga, logo: (lg.logos && lg.logos[0] && lg.logos[0].href) || null };
    const jogos = [];
    const eventos = raiz && Array.isArray(raiz.events) ? raiz.events.slice(0, 1000) : [];
    if (raiz && raiz.events !== undefined && !Array.isArray(raiz.events)) throw new Error('resposta inválida da fonte (events)');
    const corta = (v, n = 120) => (typeof v === 'string' ? v.slice(0, n) : v);
    for (const e of eventos) {
      const comp = (e.competitions || [])[0];
      if (!e.id || !e.date || !comp) continue;
      const tipo = (e.status && e.status.type) || (comp.status && comp.status.type) || {};
      const lado = (h) => (comp.competitors || []).find((c) => c.homeAway === h);
      const time = (c) => c && c.team ? {
        id: String(c.team.id || '').slice(0, 20), nome: corta(c.team.shortDisplayName || c.team.displayName || '?', 60),
        abrev: c.team.abbreviation || '', logo: c.team.logo || (c.team.logos && c.team.logos[0] && c.team.logos[0].href) || null,
        placar: c.score === undefined || c.score === null || tipo.state === 'pre' ? null : String(c.score),
        // Disputa de pênaltis (quando a fonte informa): só o número, nunca inventado.
        penaltis: c.shootoutScore === undefined || c.shootoutScore === null ? null : String(c.shootoutScore).slice(0, 3),
      } : null;
      const casa = time(lado('home')), fora = time(lado('away'));
      const inicio = Date.parse(e.date);
      if (!casa || !fora || Number.isNaN(inicio) || !/^[A-Za-z0-9_-]{1,40}$/.test(String(e.id))) continue;
      const st = e.status || comp.status || {};
      jogos.push({
        id: String(e.id),
        liga: ligaInfo,
        inicioUtc: new Date(inicio).toISOString(),
        status: {
          estado: ['pre', 'in', 'post'].includes(tipo.state) ? tipo.state : 'pre',
          codigo: tipo.name || '',            // STATUS_SCHEDULED, STATUS_HALFTIME, STATUS_FULL_TIME, STATUS_POSTPONED…
          texto: tipo.shortDetail || tipo.detail || '',
          relogio: st.displayClock || '',
          periodo: Number(st.period) || 0,
          concluido: !!tipo.completed,
        },
        casa, fora,
        transmissoes: [...new Set((comp.broadcasts || []).flatMap((b) => b.names || []).filter(Boolean))],
        local: (comp.venue && comp.venue.fullName) || '',
        fonte: 'espn',
      });
    }
    return { liga: ligaInfo, jogos };
  },
  /** Resumo da partida: lances, escalações, estatísticas e classificação. */
  lerResumo(raiz) {
    const comp = raiz && raiz.header && raiz.header.competitions && raiz.header.competitions[0];
    const casaId = comp && (comp.competitors || []).find((c) => c.homeAway === 'home');
    const idCasa = casaId && String(casaId.id || (casaId.team && casaId.team.id) || '');
    const lances = ((raiz && raiz.keyEvents) || []).map((k) => {
      const t = ((k.type && (k.type.text || k.type.type)) || '').toLowerCase();
      const tipo = t.includes('goal') ? 'gol' : t.includes('red') ? 'vermelho' : t.includes('yellow') ? 'amarelo' : t.includes('substitution') ? 'substituicao' : null;
      if (!tipo) return null;
      return {
        minuto: (k.clock && k.clock.displayValue) || '', tipo,
        jogador: (k.participants || []).map((p) => p.athlete && p.athlete.displayName).filter(Boolean).join(' ↔ ') || k.text || '',
        casa: !!(k.team && String(k.team.id) === idCasa),
      };
    }).filter(Boolean);
    const escal = (r) => r ? { esquema: r.formation || '', jogadores: (r.roster || []).map((p) => ({
      numero: p.jersey || '', nome: (p.athlete && (p.athlete.shortName || p.athlete.displayName)) || '',
      titular: p.starter === true || p.starter === 'true', posicao: (p.position && p.position.abbreviation) || '',
    })) } : null;
    const rosters = (raiz && raiz.rosters) || [];
    const times = (raiz && raiz.boxscore && raiz.boxscore.teams) || [];
    const est = (lado) => (times.find((t) => t.homeAway === lado) || {}).statistics || [];
    const estat = est('home').map((s) => ({ nome: s.name, rotulo: s.label || s.name, casa: s.displayValue, fora: (est('away').find((x) => x.name === s.name) || {}).displayValue ?? null }));
    const entradas = ((raiz && raiz.standings && raiz.standings.groups) || []).flatMap((g) => (g.standings && g.standings.entries) || g.entries || []);
    const tabela = entradas.map((en, i) => {
      const s = (...k) => ((en.stats || []).find((x) => k.includes(x.name) || k.includes(x.abbreviation)) || {}).displayValue ?? null;
      return { pos: Number(s('rank')) || i + 1, time: (en.team && (en.team.displayName || en.team)) || '?', j: s('gamesPlayed', 'GP'), v: s('wins', 'W'), e: s('ties', 'D', 'T'), d: s('losses', 'L'), sg: s('pointDifferential', 'GD'), pts: s('points', 'P') };
    });
    return {
      lances,
      escalacoes: { casa: escal(rosters.find((r) => r.homeAway === 'home')), fora: escal(rosters.find((r) => r.homeAway === 'away')) },
      estatisticas: estat,
      classificacao: tabela,
    };
  },
};

/**
 * Provedores substituíveis: cada um implementa urlPlacar/lerPlacar/urlDetalhes/lerDetalhes.
 * "nenhum": nenhuma fonte externa (ex.: sem autorização comercial). A Central continua com as partidas manuais
 * cadastradas no painel e com os últimos dados guardados; TV, filmes e séries não dependem disto.
 */
const nenhum = { id: 'nenhum', nome: 'Nenhuma fonte externa (desligada)' };
const PROVEDORES = { espn, nenhum };

/**
 * Partida manual, uma por linha no painel:  AAAA-MM-DD HH:MM | Campeonato | Casa x Fora | estado | placar
 * estado (opcional): pre, in ou post (padrão pre). placar (opcional): "2-1". Hora no fuso de Fortaleza.
 * Nunca inventa placar: sem placar informado, o jogo fica sem placar.
 */
function lerLinhaManual(linha, tz = FUSO_PADRAO) {
  const p = String(linha || '').split('|').map((x) => x.trim());
  if (p.length < 3) return null;
  const m = /^(\d{4}-\d{2}-\d{2})\s+(\d{1,2}):(\d{2})$/.exec(p[0]);
  const times = p[2].split(/\s+x\s+/i).map((x) => x.trim()).filter(Boolean);
  if (!m || times.length !== 2 || !p[1]) return null;
  if (tz !== FUSO_PADRAO) return null;
  const inicio = Date.parse(`${m[1]}T${m[2].padStart(2, '0')}:${m[3]}:00-03:00`);
  if (Number.isNaN(inicio)) return null;
  const estado = ['pre', 'in', 'post'].includes((p[3] || '').toLowerCase()) ? p[3].toLowerCase() : 'pre';
  const pl = /^(\d{1,2})\s*[-x]\s*(\d{1,2})$/i.exec(p[4] || '');
  const corta = (v) => v.slice(0, 60);
  const id = 'm' + require('crypto').createHash('sha1').update(`${m[1]} ${m[2]}:${m[3]}|${times[0]}|${times[1]}`).digest('hex').slice(0, 12);
  return {
    id, manual: true,
    liga: { id: 'manual', nome: corta(p[1]), logo: null },
    inicioUtc: new Date(inicio).toISOString(),
    status: { estado, codigo: 'MANUAL', relogio: '', texto: '' },
    casa: { id: '', nome: corta(times[0]), abrev: '', logo: null, placar: estado !== 'pre' && pl ? pl[1] : null },
    fora: { id: '', nome: corta(times[1]), abrev: '', logo: null, placar: estado !== 'pre' && pl ? pl[2] : null },
    canais: [],
  };
}

// ---------------------------------------------------------------------------------------------
// Motor
// ---------------------------------------------------------------------------------------------

/** Intervalos (ms). Ajustáveis no motor: config.intervalos. */
const INTERVALOS_PADRAO = {
  aoVivo: 45_000,       // ligas com jogo rolando
  intervalo: 120_000,   // ligas cujos jogos ao vivo estão todos no intervalo
  perto: 3 * 60_000,    // jogo começando em até 60 min (ou que já devia ter começado)
  hoje: 12 * 60_000,    // jogos mais tarde, hoje
  agenda: 45 * 60_000,  // só jogos em outros dias (agenda da semana)
  maxBackoff: 30 * 60_000,
};

/**
 * Cria o motor. `opcoes.fetch` e `opcoes.agora` existem para os testes (sem rede e com relógio controlado).
 */
function criarMotor(opcoes = {}) {
  const dir = opcoes.dadosDir || path.join(__dirname, 'data');
  const arquivo = path.join(dir, 'esportes.json');
  const buscar = opcoes.fetch || globalThis.fetch;
  const agora = opcoes.agora || (() => Date.now());
  const provedor = PROVEDORES[opcoes.provedor || 'espn'] || PROVEDORES.nenhum;
  // Partidas cadastradas à mão no painel (linhas de texto); somadas às da fonte externa, se houver.
  const linhasManuais = opcoes.partidasManuais || (() => []);
  function manuais() { return (linhasManuais() || []).map((l) => lerLinhaManual(l)).filter(Boolean); }
  const versaoManuais = () => require('crypto').createHash('sha1').update(JSON.stringify(linhasManuais() || [])).digest('hex').slice(0, 8);
  const ligas = opcoes.ligas || LIGAS;
  const iv = { ...INTERVALOS_PADRAO, ...(opcoes.intervalos || {}) };
  const timeoutMs = opcoes.timeoutMs || 10_000;
  const log = opcoes.log || ((...a) => console.log('[esportes]', ...a));

  const VERSAO_ESTRUTURA = 1;
  const LIMITE_ARQUIVO = opcoes.limiteArquivo || 20 * 1024 * 1024; // 20 MB
  const LIMITE_RESPOSTA = opcoes.limiteResposta || 8 * 1024 * 1024; // resposta da fonte acima disso é recusada
  const vazio = () => ({ versaoEstrutura: VERSAO_ESTRUTURA, jogos: {}, detalhes: {}, ligas: {}, salvoEm: null });

  // ---- trava: um só processo grava nesta pasta (homologação e produção usam pastas diferentes) ----
  let podeGravar = !opcoes.semGravar;
  const arqTrava = path.join(dir, 'esportes.trava');
  if (podeGravar) {
    try {
      fs.mkdirSync(dir, { recursive: true });
      let dono = null;
      try { dono = Number(fs.readFileSync(arqTrava, 'utf8')); } catch { /* sem trava */ }
      const vivo = (pid) => { try { process.kill(pid, 0); return true; } catch { return false; } };
      if (dono && dono !== process.pid && vivo(dono)) {
        podeGravar = false;
        log(`outro processo (pid ${dono}) já grava em ${dir}: este fica só com o cache na memória`);
      } else fs.writeFileSync(arqTrava, String(process.pid));
    } catch (e) { log('trava não criada:', e.message); }
  }

  /** Lê o arquivo; se estiver corrompido, guarda uma cópia, tenta o backup e, em último caso, começa vazio. */
  function carregar() {
    const tentar = (arq) => {
      const txt = fs.readFileSync(arq, 'utf8');
      const lido = JSON.parse(txt);
      if (!lido || typeof lido !== 'object' || typeof lido.jogos !== 'object') throw new Error('estrutura inválida');
      if (lido.versaoEstrutura !== VERSAO_ESTRUTURA) throw new Error('versão da estrutura ' + lido.versaoEstrutura + ' (esperada ' + VERSAO_ESTRUTURA + ')');
      return { ...vazio(), ...lido };
    };
    if (!fs.existsSync(arquivo)) return vazio();
    try { return tentar(arquivo); } catch (e) {
      log('cache ilegível (' + e.message + '): guardando cópia e tentando o backup');
      try { fs.renameSync(arquivo, arquivo + '.corrompido-' + Date.now()); } catch { /* segue */ }
      try { return tentar(arquivo + '.bak'); } catch { return vazio(); }
    }
  }
  let estado = carregar();
  const motivoCarga = Object.keys(estado.jogos).length ? 'cache' : 'vazio';

  // Métricas (memória)
  const m = { externas: 0, externasErro: 0, externasPorHora: [], cacheHit: 0, cacheMiss: 0, dedup: 0, servidas: 0, n304: 0, iniciadoEm: new Date(agora()).toISOString() };
  const porLiga = {}; // liga -> { proxima, falhas, ultimoOk, ultimoErro, erro, intervalo }
  for (const l of ligas) porLiga[l.id] = { proxima: 0, falhas: 0, ultimoOk: (estado.ligas[l.id] || {}).ultimoOk || null, ultimoErro: null, erro: null, intervalo: iv.agenda, intervaloNormal: iv.agenda };

  // ---- rede com deduplicação, timeout e contagem ----
  const emAndamento = new Map();
  function pegarJson(url) {
    if (emAndamento.has(url)) { m.dedup++; return emAndamento.get(url); }
    const p = (async () => {
      m.externas++;
      m.externasPorHora.push(agora());
      const ctl = new AbortController();
      const t = setTimeout(() => ctl.abort(), timeoutMs);
      try {
        const r = await buscar(url, { signal: ctl.signal, headers: { 'User-Agent': 'ZarkTV-SportsEngine/1.0', Accept: 'application/json' } });
        if (!r.ok) throw new Error('HTTP ' + r.status);
        const tam = Number(r.headers && r.headers.get ? r.headers.get('content-length') : 0);
        if (tam > LIMITE_RESPOSTA) throw new Error('resposta grande demais (' + tam + ' bytes)');
        let dados;
        if (r.body && r.body.getReader) {
          // Lê aos pedaços e para se passar do limite (protege a memória da VPS).
          const leitor = r.body.getReader();
          const partes = [];
          let total = 0;
          for (;;) {
            const { done, value } = await leitor.read();
            if (done) break;
            total += value.length;
            if (total > LIMITE_RESPOSTA) { await leitor.cancel(); throw new Error('resposta grande demais'); }
            partes.push(value);
          }
          dados = JSON.parse(Buffer.concat(partes.map((p) => Buffer.from(p))).toString('utf8'));
        } else dados = await r.json();
        if (!dados || typeof dados !== 'object' || Array.isArray(dados)) throw new Error('resposta inválida da fonte');
        return dados;
      } catch (e) {
        m.externasErro++;
        throw e.name === 'AbortError' ? new Error('não respondeu em ' + timeoutMs / 1000 + ' s') : e;
      } finally {
        clearTimeout(t);
        emAndamento.delete(url);
      }
    })();
    emAndamento.set(url, p);
    return p;
  }

  // ---- persistência (gravação atrasada, arquivo temporário + rename) ----
  let sujo = false;
  let timerGravar = null;
  let versao = 0; // muda a cada dado novo: a API usa para saber se a resposta pronta ainda vale
  function marcarSujo() {
    versao++;
    sujo = true;
    if (timerGravar || opcoes.semGravar) return;
    timerGravar = setTimeout(gravar, 10_000);
    if (timerGravar.unref) timerGravar.unref();
  }
  let bytesArquivo = 0;
  function gravar() {
    timerGravar = null;
    if (!sujo || !podeGravar) return;
    sujo = false;
    try {
      fs.mkdirSync(dir, { recursive: true });
      estado.versaoEstrutura = VERSAO_ESTRUTURA;
      estado.salvoEm = new Date(agora()).toISOString();
      for (const l of ligas) estado.ligas[l.id] = { ultimoOk: porLiga[l.id].ultimoOk };
      let txt = JSON.stringify(estado);
      // Limite de tamanho: passou, descarta os detalhes mais antigos (a lista de jogos fica).
      if (txt.length > LIMITE_ARQUIVO) {
        const ids = Object.keys(estado.detalhes);
        for (const id of ids.slice(0, Math.ceil(ids.length / 2))) delete estado.detalhes[id];
        txt = JSON.stringify(estado);
        log('cache passou do limite: detalhes antigos descartados');
      }
      // Gravação atômica: arquivo temporário + fsync + rename. O anterior vira .bak (recuperação).
      const tmp = arquivo + '.tmp';
      const fd = fs.openSync(tmp, 'w', 0o600);
      try { fs.writeSync(fd, txt); fs.fsyncSync(fd); } finally { fs.closeSync(fd); }
      if (fs.existsSync(arquivo)) { try { fs.copyFileSync(arquivo, arquivo + '.bak'); } catch { /* segue */ } }
      fs.renameSync(tmp, arquivo);
      bytesArquivo = txt.length;
    } catch (e) {
      sujo = true;
      log('não gravou o cache:', e.message);
    }
  }

  // ---- limpeza: guarda de 3 dias atrás até 8 dias à frente ----
  function limpar() {
    const min = agora() - 3 * 86400_000, max = agora() + 9 * 86400_000;
    for (const [id, j] of Object.entries(estado.jogos)) {
      const t = Date.parse(j.inicioUtc);
      if (t < min || t > max) { delete estado.jogos[id]; delete estado.detalhes[id]; }
    }
    const ids = Object.keys(estado.detalhes);
    if (ids.length > 400) for (const id of ids.slice(0, ids.length - 400)) delete estado.detalhes[id];
  }

  // ---- quanto esperar até consultar a liga de novo ----
  function intervaloDaLiga(ligaId) {
    const t = agora();
    const hoje = dataLocal(t);
    const dela = Object.values(estado.jogos).filter((j) => j.liga.id === ligaId);
    const aoVivo = dela.filter((j) => j.status.estado === 'in');
    if (aoVivo.length) return aoVivo.every((j) => /HALFTIME/i.test(j.status.codigo)) ? iv.intervalo : iv.aoVivo;
    // Começa em até 60 min, ou já devia ter começado (até 3 h) e ainda não virou "ao vivo"/"encerrado".
    if (dela.some((j) => j.status.estado === 'pre' && Date.parse(j.inicioUtc) - t < 60 * 60_000 && t - Date.parse(j.inicioUtc) < 3 * 3600_000)) return iv.perto;
    if (dela.some((j) => j.status.estado === 'pre' && dataLocal(Date.parse(j.inicioUtc)) === hoje)) return iv.hoje;
    return iv.agenda;
  }

  /** Consulta uma liga (de ontem até +7 dias no fuso padrão) e atualiza o cache. */
  async function atualizarLiga(ligaId) {
    const st = porLiga[ligaId];
    const hoje = dataLocal(agora());
    // Pede de ontem-1 a hoje+8 em UTC: cobre jogos perto da meia-noite em qualquer fuso de -12 a +14.
    const url = provedor.urlPlacar(ligaId, somarDias(hoje, -2), somarDias(hoje, 8));
    try {
      const raiz = await pegarJson(url);
      const { jogos } = provedor.lerPlacar(ligaId, raiz);
      const vistos = new Set();
      for (const j of jogos) {
        vistos.add(j.id);
        const antes = estado.jogos[j.id];
        // Não anda para trás: se a fonte devolver um estado mais antigo (cache dela), mantém o mais novo.
        const ordem = { pre: 0, in: 1, post: 2 };
        if (antes && ordem[antes.status.estado] > ordem[j.status.estado] && !/POSTPONED|CANCELED|SUSPENDED|DELAYED/i.test(j.status.codigo)) continue;
        estado.jogos[j.id] = { ...j, atualizadoEm: new Date(agora()).toISOString() };
      }
      // Jogo do período consultado que sumiu da fonte: marca como "não confirmado" em vez de apagar (pode ter sido adiado).
      const de = Date.parse(somarDias(hoje, -2) + 'T00:00:00Z'), ate = Date.parse(somarDias(hoje, 8) + 'T23:59:59Z');
      for (const j of Object.values(estado.jogos)) {
        const t = Date.parse(j.inicioUtc);
        if (j.liga.id === ligaId && t >= de && t <= ate && !vistos.has(j.id)) j.sumiuDaFonte = true;
        else if (vistos.has(j.id)) delete j.sumiuDaFonte;
      }
      st.falhas = 0; st.erro = null; st.ultimoOk = new Date(agora()).toISOString();
      marcarSujo();
    } catch (e) {
      st.falhas++; st.erro = e.message; st.ultimoErro = new Date(agora()).toISOString();
      throw e;
    }
  }

  // ---- disjuntor (circuit breaker): fonte caiu de vez → para de bater nela por um tempo ----
  // 6 falhas seguidas (em qualquer liga) abrem o disjuntor por 5 min; depois testa UMA liga (meio-aberto).
  const disjuntor = { falhasSeguidas: 0, abertoAte: 0, aberturas: 0 };
  const disjuntorAberto = () => agora() < disjuntor.abertoAte;

  let rodando = false;
  /** Um passo do agendador: consulta as ligas cujo prazo venceu (no máximo 4 por vez). */
  async function passo() {
    if (rodando || provedor.id === 'nenhum') return;
    rodando = true;
    try {
      const t = agora();
      if (disjuntorAberto()) return;
      const meioAberto = disjuntor.aberturas > 0 && disjuntor.falhasSeguidas >= 6;
      const vencidas = ligas.filter((l) => porLiga[l.id].proxima <= t).slice(0, meioAberto ? 1 : 4);
      await Promise.all(vencidas.map(async (l) => {
        const st = porLiga[l.id];
        try {
          await atualizarLiga(l.id);
          disjuntor.falhasSeguidas = 0;
          st.intervalo = st.intervaloNormal = intervaloDaLiga(l.id);
          st.proxima = agora() + st.intervalo;
        } catch {
          disjuntor.falhasSeguidas++;
          if (disjuntor.falhasSeguidas >= 6) {
            disjuntor.abertoAte = agora() + 5 * 60_000;
            disjuntor.aberturas++;
            log('fonte falhando: disjuntor aberto por 5 min');
          }
          // Backoff exponencial: 1, 2, 4, 8… min, até maxBackoff. Os dados antigos continuam servidos.
          const espera = Math.min(iv.maxBackoff, 60_000 * 2 ** Math.min(st.falhas - 1, 6));
          st.intervalo = espera;
          st.proxima = agora() + espera;
        }
      }));
      limpar();
      const hora = agora() - 3600_000;
      while (m.externasPorHora.length && m.externasPorHora[0] < hora) m.externasPorHora.shift();
    } finally {
      rodando = false;
    }
  }

  let timer = null;
  function iniciar(tickMs = 15_000) {
    if (timer) return;
    // Espalha a primeira rodada: não consulta as 15 ligas no mesmo segundo.
    ligas.forEach((l, i) => { porLiga[l.id].proxima = agora() + i * 2_000; });
    timer = setInterval(() => { passo().catch(() => {}); }, tickMs);
    if (timer.unref) timer.unref();
    passo().catch(() => {});
  }
  function parar() {
    if (timer) clearInterval(timer);
    timer = null;
    gravar();
    if (podeGravar) { try { fs.unlinkSync(arqTrava); } catch { /* segue */ } }
  }

  // ---- leitura ----
  const pesoLiga = Object.fromEntries(ligas.map((l) => [l.id, l.peso || 0]));
  const destaques = opcoes.destaques || (() => new Set());
  function relevancia(j) {
    let p = pesoLiga[j.liga.id] || 0;
    try { if (destaques().has(j.id)) p += 200; } catch { /* sem destaques */ }
    if (j.status.estado === 'in') p += 50;
    else if (j.status.estado === 'pre' && Date.parse(j.inicioUtc) - agora() < 2 * 3600_000) p += 20;
    else if (j.status.estado === 'post') p -= 40;
    return p;
  }

  function desatualizadoDaLiga(ligaId) {
    const st = porLiga[ligaId];
    if (!st || !st.ultimoOk) return true;
    // A fonte está falhando e passou mais de 3 intervalos normais (e pelo menos 3 min) sem atualizar.
    return !!st.erro && agora() - Date.parse(st.ultimoOk) > Math.max(3 * st.intervaloNormal, 3 * 60_000);
  }

  /** Jogos do dia `data` no fuso `tz`, ordenados: ao vivo, depois por horário; encerrados no fim. */
  function jogosDoDia({ data, tz = FUSO_PADRAO, liga = null, aoVivo = false } = {}) {
    const dia = data || dataLocal(agora(), tz);
    const ordem = { in: 0, pre: 1, post: 2 };
    const lista = [...Object.values(estado.jogos), ...manuais()]
      .filter((j) => dataLocal(Date.parse(j.inicioUtc), tz) === dia)
      .filter((j) => !liga || j.liga.id === liga)
      .filter((j) => !aoVivo || j.status.estado === 'in')
      .sort((a, b) => (ordem[a.status.estado] - ordem[b.status.estado]) || (Date.parse(a.inicioUtc) - Date.parse(b.inicioUtc)));
    return lista.map((j) => ({ ...j, relevancia: relevancia(j), desatualizado: j.manual ? false : desatualizadoDaLiga(j.liga.id) }));
  }

  function calendario(tz = FUSO_PADRAO) {
    const hoje = dataLocal(agora(), tz);
    const dias = [];
    for (let i = -1; i <= 7; i++) {
      const d = somarDias(hoje, i);
      const doDia = [...Object.values(estado.jogos), ...manuais()].filter((j) => dataLocal(Date.parse(j.inicioUtc), tz) === d);
      dias.push({ data: d, jogos: doDia.length, aoVivo: doDia.filter((j) => j.status.estado === 'in').length });
    }
    return { hoje, fuso: tz, dias };
  }

  /** Detalhes de uma partida, buscados só quando pedidos e com validade conforme o estado do jogo. */
  async function detalhes(id) {
    const j = estado.jogos[id];
    if (!j) return null;
    const d = estado.detalhes[id];
    const t = agora();
    const fim = Date.parse(j.inicioUtc) + 3 * 3600_000;
    const validade = j.status.estado === 'in' ? iv.aoVivo
      : j.status.estado === 'pre' ? 30 * 60_000
      : t - fim > 0 && d && d.final ? Infinity // encerrado e já com a versão final: não consulta mais
      : 10 * 60_000;
    if (d && t - Date.parse(d.atualizadoEm) < validade) { m.cacheHit++; return d; }
    // Sem fonte externa: devolve o último guardado (marcado como desatualizado) ou nada; nunca consulta.
    if (!provedor.urlResumo) return d ? { ...d, desatualizado: true } : null;
    m.cacheMiss++;
    try {
      const raiz = await pegarJson(provedor.urlResumo(j.liga.id, id));
      const novo = { ...provedor.lerResumo(raiz), atualizadoEm: new Date(agora()).toISOString(), final: j.status.estado === 'post' && agora() > fim };
      estado.detalhes[id] = novo;
      marcarSujo();
      return novo;
    } catch (e) {
      if (d) return { ...d, desatualizado: true, erro: e.message }; // devolve o último que tinha
      throw e;
    }
  }

  function saude() {
    const t = agora();
    return {
      provedor: { id: provedor.id, nome: provedor.nome },
      iniciadoEm: m.iniciadoEm,
      jogosEmCache: Object.keys(estado.jogos).length,
      arquivo: { bytes: bytesArquivo, limite: LIMITE_ARQUIVO, gravando: podeGravar, carregadoDe: motivoCarga },
      disjuntor: { aberto: disjuntorAberto(), aberturas: disjuntor.aberturas, falhasSeguidas: disjuntor.falhasSeguidas },
      memoriaMB: Math.round(process.memoryUsage().rss / 1048576),
      detalhesEmCache: Object.keys(estado.detalhes).length,
      consultasExternas: { total: m.externas, erros: m.externasErro, ultimaHora: m.externasPorHora.filter((x) => x > t - 3600_000).length, deduplicadas: m.dedup },
      cache: { hits: m.cacheHit, misses: m.cacheMiss },
      api: { respostas: m.servidas, naoModificado304: m.n304 },
      ligas: ligas.map((l) => {
        const st = porLiga[l.id];
        return { id: l.id, nome: l.nome, ultimoOk: st.ultimoOk, erro: st.erro, falhasSeguidas: st.falhas, proximaEmSeg: Math.max(0, Math.round((st.proxima - t) / 1000)), intervaloSeg: Math.round(st.intervalo / 1000) };
      }),
    };
  }

  return {
    versao: () => versao + '.' + versaoManuais(),
    _disjuntor: disjuntor,
    iniciar, parar, passo, atualizarLiga, jogosDoDia, calendario, detalhes, saude, gravar,
    jogo: (id) => estado.jogos[id] || null,
    ligas: () => ligas.map((l) => ({ id: l.id, nome: l.nome, peso: l.peso, logo: (Object.values(estado.jogos).find((j) => j.liga.id === l.id) || { liga: {} }).liga.logo || null })),
    _metricas: m, _porLiga: porLiga, _estado: () => estado,
  };
}

// ---------------------------------------------------------------------------------------------
// API HTTP
// ---------------------------------------------------------------------------------------------

/**
 * Responde JSON com ETag (304 quando o app já tem a mesma versão) e gzip quando o app aceita.
 */
function preparar(obj) {
  const corpo = Buffer.from(JSON.stringify(obj));
  return { corpo, etag: '"' + crypto.createHash('sha1').update(corpo).digest('base64url').slice(0, 20) + '"', gz: null };
}

function responder(req, res, motor, status, obj, maxAge = 15, pronto = null) {
  const p = pronto || preparar(obj);
  const corpo = p.corpo, etag = p.etag;
  const base = { 'Content-Type': 'application/json; charset=utf-8', ETag: etag, 'Cache-Control': `public, max-age=${maxAge}`, Vary: 'Accept-Encoding', 'X-Content-Type-Options': 'nosniff' };
  if (motor) motor._metricas.servidas++;
  if (status === 200 && req.headers['if-none-match'] === etag) {
    if (motor) motor._metricas.n304++;
    res.writeHead(304, base);
    return res.end();
  }
  if (/\bgzip\b/.test(req.headers['accept-encoding'] || '') && corpo.length > 1024) {
    if (!p.gz) p.gz = zlib.gzipSync(corpo, { level: 6 }); // compacta uma vez por versão, não a cada pedido
    res.writeHead(status, { ...base, 'Content-Encoding': 'gzip' });
    return res.end(p.gz);
  }
  res.writeHead(status, base);
  res.end(corpo);
}

const limites = new Map();
function limitar(ip, porMinuto = 120) {
  const t = Date.now();
  const l = (limites.get(ip) || []).filter((x) => t - x < 60_000);
  l.push(t);
  limites.set(ip, l);
  if (limites.size > 50_000) limites.clear();
  return l.length > porMinuto;
}

/**
 * Rotas do motor. Devolve true se a rota era dele (respondida), false para seguir para as outras rotas do painel.
 * `ativo()` = chave liga/desliga (feature flag). `canaisPainel(id)` = canais definidos no painel para o jogo.
 */
const respostasProntas = new Map();

async function rotasEsportes(req, res, { motor, ativo, ip, canaisPainel = () => [], versaoCanais = () => 0 }) {
  const url = new URL(req.url, 'http://x');
  const rota = url.pathname.replace(/\/+$/, '');
  if (!rota.startsWith(PREFIXO)) return false;
  if (req.method !== 'GET') { responder(req, res, null, 405, { erro: 'método não permitido' }, 0); return true; }
  if (limitar(ip || '')) { responder(req, res, null, 429, { erro: 'muitas requisições, tente em 1 minuto' }, 0); return true; }
  const sub = rota.slice(PREFIXO.length) || '/';

  if (sub === '/health') {
    responder(req, res, motor, 200, { ativo: !!ativo(), ...(motor ? motor.saude() : {}) }, 0);
    return true;
  }
  if (!ativo() || !motor) {
    responder(req, res, null, 503, { ativo: false, erro: 'motor esportivo desligado' }, 0);
    return true;
  }
  const tz = fusoValido(url.searchParams.get('tz')) ? url.searchParams.get('tz') : FUSO_PADRAO;

  if (sub === '/matches') {
    const data = url.searchParams.get('date');
    if (data && !dataValida(data)) { responder(req, res, motor, 400, { erro: 'date deve ser AAAA-MM-DD' }, 0); return true; }
    // Resposta pronta: só é refeita quando os jogos mudam, a cada minuto (relevância e "desatualizado" dependem
    // da hora) ou quando os canais do painel mudam. Assim mil aparelhos custam quase o mesmo que um.
    const chave = ['m', data || '', tz, url.searchParams.get('league') || '', url.searchParams.get('live') || '', motor.versao(), Math.floor(Date.now() / 60_000), versaoCanais()].join('|');
    let pronto = respostasProntas.get(chave);
    if (!pronto) {
      const jogos = motor.jogosDoDia({ data, tz, liga: url.searchParams.get('league'), aoVivo: url.searchParams.get('live') === '1' })
        .map((j) => ({ ...j, canaisPainel: canaisPainel(j.id) }));
      // Sem "gerado em" no corpo: a resposta só muda quando os jogos mudam (o ETag depende disso).
      // Situação da fonte, para o app dizer a verdade ("sem dados agora") em vez de mostrar lista vazia como se não houvesse jogos.
      const h = motor.saude();
      const falhando = h.ligas.filter((l) => l.erro).length;
      const fonte = h.jogosEmCache === 0 && falhando ? 'sem-dados' : falhando > h.ligas.length / 2 ? 'falhando' : 'ok';
      pronto = preparar({ data: data || dataLocal(Date.now(), tz), fuso: tz, fonte, jogos });
      pronto.maxAge = jogos.some((j) => j.status.estado === 'in') ? 10 : 60;
      if (respostasProntas.size > 300) respostasProntas.clear();
      respostasProntas.set(chave, pronto);
    }
    responder(req, res, motor, 200, null, pronto.maxAge, pronto);
    return true;
  }
  const mId = sub.match(/^\/matches\/([A-Za-z0-9_-]{1,40})$/);
  if (mId) {
    const j = motor.jogo(mId[1]);
    if (!j) { responder(req, res, motor, 404, { erro: 'jogo não encontrado' }, 30); return true; }
    let det = null, erro = null;
    if (url.searchParams.get('details') !== '0') {
      try { det = await motor.detalhes(mId[1]); } catch (e) { erro = 'detalhes indisponíveis agora: ' + e.message; }
    }
    responder(req, res, motor, 200, { jogo: { ...j, canaisPainel: canaisPainel(j.id) }, detalhes: det, erro }, j.status.estado === 'in' ? 10 : 60);
    return true;
  }
  if (sub === '/leagues') { responder(req, res, motor, 200, { ligas: motor.ligas() }, 3600); return true; }
  if (sub === '/calendar') { responder(req, res, motor, 200, motor.calendario(tz), 300); return true; }
  responder(req, res, motor, 404, { erro: 'rota não encontrada' }, 0);
  return true;
}

module.exports = { criarMotor, rotasEsportes, lerLinhaManual, dataLocal, somarDias, fusoValido, LIGAS, PROVEDORES, INTERVALOS_PADRAO, FUSO_PADRAO, PREFIXO };
