#!/bin/bash
# Homologação do motor esportivo na VPS — ISOLADA da produção. Rode como root, de dentro desta pasta:
#   bash instalar-homolog.sh
# - Pasta própria: /opt/zarktv-esportes-homolog (dados em /opt/zarktv-esportes-homolog/dados)
# - Porta própria: 3190, só em 127.0.0.1 (não aparece na internet)
# - Serviço próprio: zarktv-esportes-homolog, com limite de 256 MB de memória e 25% de um núcleo
# - NÃO mexe em /opt/zarktv-checkout nem no serviço zarktv-checkout (produção)
set -e
PASTA=/opt/zarktv-esportes-homolog
ORIGEM="$(cd "$(dirname "$0")/.." && pwd)"

if systemctl is-active --quiet zarktv-checkout; then echo "==> Produção (zarktv-checkout) está rodando e NÃO será tocada."; fi
if ss -ltn 2>/dev/null | grep -q ':3190 ' && ! systemctl is-active --quiet zarktv-esportes-homolog; then
  echo "ERRO: a porta 3190 já está em uso por outro sistema. Nada foi instalado."; exit 1
fi
command -v node >/dev/null || { echo "ERRO: Node.js não encontrado."; exit 1; }
echo "==> Node $(node -v)"

mkdir -p "$PASTA/homologacao" "$PASTA/dados"
cp "$ORIGEM/esportes.js" "$PASTA/"
cp "$ORIGEM/homologacao/servidor-homolog.js" "$ORIGEM/homologacao/validar-fonte.js" "$ORIGEM/homologacao/medir.sh" "$PASTA/homologacao/"

cat > /etc/systemd/system/zarktv-esportes-homolog.service <<UNIT
[Unit]
Description=ZarkTV - motor esportivo (HOMOLOGACAO, isolado da producao)
After=network-online.target

[Service]
WorkingDirectory=$PASTA
Environment=PORTA=3190
Environment=DADOS=$PASTA/dados
ExecStart=$(command -v node) $PASTA/homologacao/servidor-homolog.js
Restart=on-failure
RestartSec=10
Nice=10
MemoryMax=256M
CPUQuota=25%

[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable --now zarktv-esportes-homolog
systemctl restart zarktv-esportes-homolog
sleep 3
systemctl --no-pager status zarktv-esportes-homolog | head -5
echo
echo "==> Pronto. Agora rode a validação com a fonte real (leva uns 30 s):"
echo "    node $PASTA/homologacao/validar-fonte.js"
echo "==> E a medição de consumo (padrão 30 min, um registro por minuto):"
echo "    bash $PASTA/homologacao/medir.sh 30"
echo "==> Para remover a homologação depois: systemctl disable --now zarktv-esportes-homolog && rm -rf $PASTA /etc/systemd/system/zarktv-esportes-homolog.service"
