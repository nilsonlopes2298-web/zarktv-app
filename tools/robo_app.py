#!/usr/bin/env python3
"""Usa o app como um cliente: abre, digita usuário e senha, entra, abre um canal e um filme.
Uso: robo_app.py nome pacote registro_do_servidor     (sai com erro 1 se algo essencial falhar)"""
import re, subprocess, sys, time, os
import xml.etree.ElementTree as ET
NOME, PAC, REG = sys.argv[1:4]
OUT = "resultado"; os.makedirs(OUT, exist_ok=True); passo = 0; linhas = []
def adb(*a, bruto=False, t=60):
    try: r = subprocess.run(["adb", *a], capture_output=True, timeout=t).stdout
    except subprocess.TimeoutExpired: r = b""
    return r if bruto else r.decode("utf8", "ignore")
def sh(c, **k): return adb("shell", c, **k)
def diz(ok, txt):
    linhas.append(f"{NOME}: {'OK    ' if ok else 'FALHOU'} {txt}"); print(linhas[-1], flush=True); return ok
def tela():
    sh("rm -f /sdcard/t.xml; uiautomator dump /sdcard/t.xml"); x = sh("cat /sdcard/t.xml")
    r = []
    try:
        for n in ET.fromstring(x[x.index("<?xml"):]).iter("node"):
            m = list(map(int, re.findall(r"-?\d+", n.get("bounds", ""))))
            if len(m) == 4: r.append(dict(t=(n.get("text") or n.get("content-desc") or ""), c=n.get("class", ""), x=(m[0]+m[2])//2, y=(m[1]+m[3])//2, w=m[2]-m[0], h=m[3]-m[1]))
    except Exception: pass
    return r
def foto(rot):
    global passo; passo += 1; b = f"{OUT}/{NOME}-{passo:02d}-{rot}"
    open(b + ".png", "wb").write(adb("exec-out", "screencap", "-p", bruto=True)); ns = tela()
    open(b + ".txt", "w").write("\n".join(f"{n['x']},{n['y']} {n['w']}x{n['h']} {n['c'].split('.')[-1]} {n['t']!r}" for n in ns if n["t"] or "Edit" in n["c"])); return ns
def acha(ns, rx): return [n for n in ns if re.search(rx, n["t"], re.I)]
def espera(rx, seg, some=False):
    fim = time.time() + seg
    while time.time() < fim:
        ns = tela(); a = acha(ns, rx)
        if ns and bool(a) != some: return a or True
        time.sleep(2)
    return None
def toca(n): sh(f"input tap {n['x']} {n['y']}"); time.sleep(2)
def vivo(): return sh(f"pidof {PAC}").strip() != ""
def registro(rx): 
    try: return [l for l in open(REG) if re.search(rx, l)]
    except FileNotFoundError: return []
def fim(cod):
    c = adb("logcat", "-d", "-b", "crash"); n = len(re.findall(r"Process: " + re.escape(PAC) + ",", c))
    if n: open(f"{OUT}/{NOME}-travamentos.log", "w").write(c)
    diz(n == 0, f"{n} travamento(s)"); open(f"{OUT}/{NOME}-resumo.txt", "w").write("\n".join(linhas) + "\n"); sys.exit(1 if cod or n else 0)

adb("logcat", "-c"); sh(f"monkey -p {PAC} -c android.intent.category.LAUNCHER 1 || monkey -p {PAC} -c android.intent.category.LEANBACK_LAUNCHER 1"); time.sleep(20)
if not vivo(): sh(f"monkey -p {PAC} -c android.intent.category.LEANBACK_LAUNCHER 1"); time.sleep(20)
if not diz(vivo(), "abriu"): foto("nao-abriu"); fim(1)
espera(r"^Entrar$", 40); ns = foto("login")
def digita(rotulo, texto):
    """Toca no campo (caixa de texto, dica ou logo abaixo do rótulo) e digita."""
    ns = tela(); ordem = 0 if rotulo.startswith("Usu") else 1
    edit = [n for n in ns if "Edit" in n["c"]]
    dica = acha(ns, r"digite s(eu|ua) " + rotulo[:3]); rot = [n for n in ns if n["t"].strip().lower() == rotulo.lower()]
    if len(edit) > ordem: toca(edit[ordem])
    elif dica: toca(dica[0])
    elif rot: n = rot[0]; sh(f"input tap {n['x'] + 60} {n['y'] + 2 * n['h'] + 3}"); time.sleep(2)
    else: return False
    sh(f"input text {texto}"); time.sleep(1); foto("digitou-" + rotulo[:3].lower())
    if "mInputShown=true" in sh("dumpsys input_method"): sh("input keyevent 111"); time.sleep(2)
    return True
diz(digita("Usuário", "simulado"), "digitou o usuário"); diz(digita("Senha", "senha123"), "digitou a senha"); foto("preenchido")
a = acha(tela(), r"^Simulado$")
if a: toca(a[0])
a = acha(tela(), r"^Entrar$")
if a: toca(max(a, key=lambda n: n["y"]))
entrou = espera(r"^Usu.rio$|Lembrar de mim|digite s(eu|ua)|Conferindo", 60, some=True); time.sleep(12); ns = foto("dentro")
if not diz(bool(entrou) and bool(registro("API get_live_streams ok")), "entrou e carregou a lista de canais"): fim(1)
# Canal: abre a parte de TV ao vivo (se não estiver nela) e escolhe um canal.
for _ in range(4):
    if registro("CANAL_BYTES"): break
    ns = tela(); c = acha(ns, r"Canal Simulado")
    if c: toca(c[0]); time.sleep(6)
    else:
        m = acha(ns, r"^Blocos$") or acha(ns, r"^(tv ao vivo|canais ao vivo|ao vivo|canais)$") or acha(ns, r"ao vivo|canais") or [n for n in acha(ns, r"^tv$") if n["h"] < 60] or acha(ns, r"^(pular|agora não|depois|ok|entendi|fechar|continuar)$")
        if m: toca(m[0]); time.sleep(6)
        else: sh("input keyevent 23"); time.sleep(5)
    foto("canal")
if not registro("CANAL_BYTES"): sh("input keyevent 23"); time.sleep(15)
time.sleep(12); foto("canal-tocando"); time.sleep(6); foto("canal-tocando")
b = [int(l.split()[-1]) for l in registro("CANAL_BYTES")]; ok = diz(bool(b) and max(b) > 1_000_000, f"canal tocando ({max(b)//1024 if b else 0} KB de vídeo recebidos)")
# Filme (informativo).
for _ in range(3): sh("input keyevent 4"); time.sleep(3); 
if not vivo() or not acha(tela(), r"film|in[ií]cio"): sh(f"monkey -p {PAC} -c android.intent.category.LAUNCHER 1 || monkey -p {PAC} -c android.intent.category.LEANBACK_LAUNCHER 1"); time.sleep(12)
for _ in range(8):
    if registro("FILME "): break
    ns = tela(); f = acha(ns, r"^(assistir|reproduzir)") or acha(ns, r"Filme Simulado") or acha(ns, r"^filmes$") or acha(ns, r"filmes")
    if f: toca(f[0]); time.sleep(5)
    else:
        i = acha(ns, r"^(in[ií]cio|explorar|destaques)$")
        if i: toca(i[-1])
        else: sh("input keyevent 4")
        time.sleep(4)
    foto("filme")
time.sleep(12); foto("filme-tocando"); diz(bool(registro("FILME ")), "filme abriu (informativo)")
# Conta encerrada no servidor: tem que bloquear (e sobreviver a fechar e abrir); quando o servidor aceita de novo, liberar.
def abre():
    sh(f"am force-stop {PAC}"); time.sleep(2)
    sh(f"monkey -p {PAC} -c android.intent.category.LAUNCHER 1 || monkey -p {PAC} -c android.intent.category.LEANBACK_LAUNCHER 1"); time.sleep(12)
abre(); ok &= diz(not acha(tela(), "Seu acesso terminou"), "conta boa não é bloqueada")
open("conta_encerrada", "w").close(); t0 = time.time(); abre()
ok &= diz(not acha(tela(), "Seu acesso terminou"), "não bloqueia na primeira recusa")
ok &= diz(bool(espera("Seu acesso terminou", 240)), f"conta encerrada bloqueou em {int(time.time() - t0)} s"); foto("encerrada")
abre(); ok &= diz(bool(espera("Seu acesso terminou", 25)), "continua bloqueada ao fechar e abrir")
os.remove("conta_encerrada"); j = acha(tela(), "^Já paguei$")
if j: toca(j[0])
ok &= diz(bool(espera("Seu acesso terminou", 60, some=True)), "liberou quando o servidor aceitou de novo"); foto("liberada")
diz(vivo(), "continua aberto no fim"); fim(0 if ok and vivo() else 1)
