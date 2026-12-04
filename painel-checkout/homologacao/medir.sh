#!/bin/bash
# Mede o consumo REAL do motor de homologação na VPS: CPU, memória, disco, consultas à fonte.
# Uso: bash medir.sh [minutos]   (padrão 30). Grava medicoes.csv na pasta atual e mostra um resumo no fim.
MIN=${1:-30}
SAIDA=medicoes.csv
URL=http://127.0.0.1:3190/checkout/api/sports/v1/health
echo "hora,cpu_pct,mem_mb,disco_kb,consultas_fonte_total,erros_fonte,jogos,disjuntor_aberto" > "$SAIDA"
PID=$(systemctl show -p MainPID --value zarktv-esportes-homolog)
[ -z "$PID" ] || [ "$PID" = "0" ] && { echo "ERRO: serviço zarktv-esportes-homolog não está rodando."; exit 1; }
echo "==> Medindo por $MIN min (pid $PID). Pode deixar rodando."
for i in $(seq 1 "$MIN"); do
  CPU=$(ps -o %cpu= -p "$PID" | tr -d ' ')
  MEM=$(( $(ps -o rss= -p "$PID" | tr -d ' ') / 1024 ))
  DISCO=$(du -sk /opt/zarktv-esportes-homolog/dados | cut -f1)
  H=$(curl -s --max-time 5 "$URL")
  LIN=$(echo "$H" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{try{const h=JSON.parse(s);console.log([h.consultasExternas.total,h.consultasExternas.erros,h.jogosEmCache,h.disjuntor.aberto].join(","))}catch{console.log(",,,")}})')
  echo "$(date +%H:%M),$CPU,$MEM,$DISCO,$LIN" >> "$SAIDA"
  sleep 60
done
echo "==> Resumo ($SAIDA):"
node -e '
const l=require("fs").readFileSync(process.argv[1],"utf8").trim().split("\n").slice(1).map(x=>x.split(","));
const n=(i)=>l.map(r=>Number(r[i])).filter(x=>!isNaN(x));
const max=a=>Math.max(...a), med=a=>(a.reduce((x,y)=>x+y,0)/a.length).toFixed(1);
const c=n(4); console.log("CPU média",med(n(1)),"% · pico",max(n(1)),"%");
console.log("Memória média",med(n(2)),"MB · pico",max(n(2)),"MB");
console.log("Disco no fim",n(3).at(-1),"KB");
console.log("Consultas à fonte no período:",c.at(-1)-c[0],"(",((c.at(-1)-c[0])/(l.length/60)).toFixed(0),"por hora )");
console.log("Erros da fonte:",n(5).at(-1),"· jogos em cache:",n(6).at(-1));' "$SAIDA"
