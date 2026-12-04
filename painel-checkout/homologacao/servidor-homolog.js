// Servidor de HOMOLOGAÇÃO do motor esportivo: só o motor + a API /checkout/api/sports/v1.
// Não tem checkout, monitor de servidores, WhatsApp nem nada do painel de produção.
// Roda em outra porta e com outra pasta de dados (ver instalar-homolog.sh).
'use strict';
const http = require('http');
const path = require('path');
const esportes = require('../esportes');

const PORTA = Number(process.env.PORTA || 3190);
const DADOS = process.env.DADOS || path.join(__dirname, 'dados-homolog');
const motor = esportes.criarMotor({ dadosDir: DADOS });
motor.iniciar();

http.createServer(async (req, res) => {
  try {
    const ip = (req.headers['x-forwarded-for'] || '').split(',')[0].trim() || req.socket.remoteAddress;
    if (await esportes.rotasEsportes(req, res, { motor, ativo: () => true, ip })) return;
    res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
    res.end('Homologação do motor esportivo: use /checkout/api/sports/v1/health');
  } catch (e) {
    console.error('Erro:', e);
    if (!res.headersSent) { res.writeHead(500); res.end(); }
  }
}).listen(PORTA, '127.0.0.1', () => console.log(`[homolog] motor esportivo em http://127.0.0.1:${PORTA}/checkout/api/sports/v1/health · dados em ${DADOS}`));

for (const s of ['SIGTERM', 'SIGINT']) process.once(s, () => { motor.parar(); process.exit(0); });
