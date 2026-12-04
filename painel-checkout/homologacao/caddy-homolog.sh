#!/bin/bash
# Liga o caminho público de HOMOLOGAÇÃO do motor esportivo no Caddy, com backup, validação e volta automática.
#   bash caddy-homolog.sh             -> só MOSTRA o que faria (não muda nada)
#   bash caddy-homolog.sh --aplicar   -> faz backup, aplica, valida e recarrega (se a validação falhar, volta sozinho)
#   bash caddy-homolog.sh --remover   -> tira o bloco de homologação (com backup e validação)
# Expõe SÓ a API de leitura do motor de teste (porta 3190): /homolog/checkout/api/sports/v1/...
# Nenhuma rota de administração existe no servidor de homologação.
set -e
CADDY=${CADDYFILE:-/etc/caddy/Caddyfile}
DOMINIO=${DOMINIO:-painel.zarktvqx.cfd}
INI="# >>> ZARKTV HOMOLOGACAO MOTOR ESPORTIVO >>>"
FIM="# <<< ZARKTV HOMOLOGACAO MOTOR ESPORTIVO <<<"
MODO=${1:-simular}

[ -f "$CADDY" ] || { echo "ERRO: não achei $CADDY (use CADDYFILE=/caminho)."; exit 1; }
grep -q "^[[:space:]]*$DOMINIO[[:space:]]*{" "$CADDY" || { echo "ERRO: não achei o bloco '$DOMINIO {' no Caddyfile. Nada foi alterado."; exit 1; }

BLOCO="    $INI
    handle_path /homolog/* {
        @leitura {
            method GET HEAD
            path /checkout/api/sports/v1/*
        }
        handle @leitura {
            reverse_proxy 127.0.0.1:3190
        }
        handle {
            respond \"Somente leitura da API de homologação\" 403
        }
    }
    $FIM"

NOVO=$(mktemp)
# Sempre parte de um arquivo sem o bloco (assim aplicar duas vezes não duplica).
awk -v ini="$INI" -v fim="$FIM" 'index($0,ini){p=1} !p{print} index($0,fim){p=0}' "$CADDY" > "$NOVO.base"
if [ "$MODO" = "--remover" ]; then
  cp "$NOVO.base" "$NOVO"
else
  awk -v dom="$DOMINIO" -v bloco="$BLOCO" '{print} !feito && $0 ~ "^[[:space:]]*"dom"[[:space:]]*\\{" {print bloco; feito=1}' "$NOVO.base" > "$NOVO"
fi

echo "==> Diferença que seria aplicada em $CADDY:"
diff -u "$CADDY" "$NOVO" || true
if [ "$MODO" != "--aplicar" ] && [ "$MODO" != "--remover" ]; then
  echo; echo "Só simulação: nada foi alterado. Para aplicar: bash caddy-homolog.sh --aplicar"; rm -f "$NOVO" "$NOVO.base"; exit 0
fi

command -v caddy >/dev/null || { echo "ERRO: comando caddy não encontrado. Nada foi alterado."; exit 1; }
BK="$CADDY.bak-$(date +%Y%m%d-%H%M%S)"
cp -a "$CADDY" "$BK" && echo "==> Backup: $BK"
cp "$NOVO" "$CADDY"
if caddy validate --config "$CADDY" --adapter caddyfile >/tmp/caddy-validacao.txt 2>&1; then
  systemctl reload caddy && echo "==> Caddy recarregado. Teste: curl -s https://$DOMINIO/homolog/checkout/api/sports/v1/health | head -c 200"
else
  echo "ERRO na validação: voltando o backup. Detalhes:"; tail -5 /tmp/caddy-validacao.txt
  cp -a "$BK" "$CADDY"; exit 1
fi
echo "==> Para desfazer: bash caddy-homolog.sh --remover   (ou: cp $BK $CADDY && systemctl reload caddy)"
rm -f "$NOVO" "$NOVO.base"
