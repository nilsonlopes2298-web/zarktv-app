#!/usr/bin/env python3
"""Usa o app como um cliente: abre, digita usuário e senha, entra, abre um canal e um filme.
Uso: robo_app.py nome pacote registro_do_servidor     (sai com erro 1 se algo essencial falhar)"""
import re, subprocess, sys, time, os
import xml.etree.ElementTree as ET
NOME, PAC, REG = sys.argv[1:4]
USUARIO = "simulado" + re.sub("[^a-z0-9]", "", NOME) + os.environ.get("GITHUB_RUN_ID", "")[-5:] # conta própria: o painel avisa "em uso em outro aparelho" quando se repete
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
def escreve(txt):
    """Letra por letra: digitando de uma vez o emulador perde letras."""
    for l in txt: sh(f"input text {l}"); time.sleep(0.2)
    time.sleep(1)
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
w = acha(tela(), r"^Wait$") # "a tela inicial do celular não responde": aviso do emulador, não do app
if w:
    toca(w[0])
    if not acha(tela(), r"^Entrar$"): sh(f"monkey -p {PAC} -c android.intent.category.LAUNCHER 1"); time.sleep(10)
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
    escreve(texto); foto("digitou-" + rotulo[:3].lower())
    if "mInputShown=true" in sh("dumpsys input_method"): sh("input keyevent 111"); time.sleep(2)
    return True
def tenta(rotulo, texto):
    for _ in range(3):
        if digita(rotulo, texto): return True
        time.sleep(8)
    return False
diz(tenta("Usuário", USUARIO), "digitou o usuário"); diz(tenta("Senha", "senha123"), "digitou a senha"); foto("preenchido")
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
def toca_serie(ns):
    """Na ficha da série: toca o episódio com o servidor mudo por 56 s no meio."""
    global ok
    adb("logcat", "-c"); a = acha(ns, "^(assistir|tela cheia|continuar)") or acha(ns, "Episodio 1")
    if a: toca(a[0])
    time.sleep(30); foto("serie-tocando"); time.sleep(80)
    ok &= diz(bool(registro("^[0-9]+ SERIE ")), "o episódio abriu")
    ok &= diz(not acha(tela(), "em uso em outro aparelho"), "nada interrompeu o episódio"); print("servidor:", *registro("SERIE"), sep="\n  "); m = re.findall("TRAVOU filme", adb("logcat", "-d", "-s", "ZarkTeste")); print(adb("logcat", "-d", "-s", "ZarkTeste")[-1500:]); foto("serie-servidor-voltou")
    ok &= diz(not m, f"série com o servidor mudo por 56 s: {len(m)} travada(s)")
def reabre():
    sh(f"am force-stop {PAC}"); time.sleep(2)
    sh(f"monkey -p {PAC} -c android.intent.category.LAUNCHER 1 || monkey -p {PAC} -c android.intent.category.LEANBACK_LAUNCHER 1"); time.sleep(20)
def teclado(): return "mInputShown=true" in sh("dumpsys input_method")
def fecha_teclado():
    if teclado(): sh("input keyevent " + ("4" if "celular" in NOME else "111")); time.sleep(3)
# ZarkPlay (busca dentro de Filmes) e Mobile (campo no alto da tela): também têm que achar a série.
if NOME.startswith(("zarkplay", "mobile")):
    for vez in (1, 2, 3):
        reabre()
        for _ in range(4):
            ns = tela(); c = acha(ns, "^Pesquisar pelo t.tulo$") if NOME.startswith("mobile") else ([n for n in ns if "Edit" in n["c"]] or acha(ns, "^Buscar$"))
            if c: break
            m = acha(ns, "^blocos$") or acha(ns, "^filmes$") or acha(ns, "^(in.cio|explorar)$")
            if m: toca(m[-1]); time.sleep(4)
        if c:
            n = c[0]; toca(n if NOME.startswith("mobile") or "Edit" in n["c"] else dict(n, y=n["y"] + int(2.4 * n["h"]))); time.sleep(3)
        escreve("Simula"); time.sleep(4); fecha_teclado(); ns = foto("busca-resultado")
        if acha(ns, r"S.ries \(1\)"): break
        print(f"busca, tentativa {vez}: na tela:", [n["t"] for n in ns if n["t"]][:40], flush=True)
    ok &= diz(bool(acha(ns, r"Filmes \(4\)")) and bool(acha(ns, r"S.ries \(1\)")), "a busca achou filmes e série")
    s = acha(ns, "^Serie Simulada$")
    if s: toca(min(s, key=lambda n: n["y"])); time.sleep(8)
    ns = foto("serie-ficha"); print("ficha:", [n["t"] for n in ns if n["t"]][:30], flush=True)
    ok &= diz(bool(s) and bool(acha(ns, "Temporada|Epis")) and not acha(ns, "Simula$"), "a série abriu com os episódios")
    toca_serie(ns)
# Lupa da tela inicial (só ZarkTV e ZarkTV TV): tem que achar filmes E séries, e a série abrir sem travar.
if NOME.startswith(("tv-", "zarktv-")):
    sh(f"am force-stop {PAC}"); time.sleep(2)
    sh(f"monkey -p {PAC} -c android.intent.category.LAUNCHER 1 || monkey -p {PAC} -c android.intent.category.LEANBACK_LAUNCHER 1"); time.sleep(20)
    foto("busca-inicio")
    def teclado(): return "mInputShown=true" in sh("dumpsys input_method")
    for vez in (1, 2, 3):
        larg = max([n["x"] + n["w"] // 2 for n in tela()] or [0])
        # Os ícones do topo não têm texto: a lupa é o primeiro botão quadrado da esquerda para a direita.
        q = sorted([n for n in tela() if not n["t"] and n["y"] < 260 and 60 <= n["w"] <= 130 and abs(n["w"] - n["h"]) <= 6 and n["x"] > larg * 0.25], key=lambda n: n["x"])
        if q and not acha(tela(), "^Buscar$"): toca(q[0]); time.sleep(3)
        ns = foto("busca-aberta"); e = [n for n in ns if "Edit" in n["c"]]; d = acha(ns, "Filme, s.rie, canal")
        if e: toca(e[0])
        elif d: n = d[0]; sh(f"input tap {n['x']} {n['y'] + int(2.4 * n['h'])}"); time.sleep(3) # a caixa fica logo abaixo do rótulo
        escreve("Simula"); time.sleep(4)
        # Fecha o teclado.
        if teclado(): sh("input keyevent " + ("4" if "celular" in NOME else "111")); time.sleep(3)
        ns = foto("busca-resultado")
        if acha(ns, r"^S.ries \(1\)"): break
        print(f"busca, tentativa {vez}: na tela:", [n["t"] for n in ns if n["t"]][:40], "janela:", sh("dumpsys window | grep mCurrentFocus").strip(), flush=True)
        sh(f"am force-stop {PAC}"); time.sleep(2)
        sh(f"monkey -p {PAC} -c android.intent.category.LAUNCHER 1 || monkey -p {PAC} -c android.intent.category.LEANBACK_LAUNCHER 1"); time.sleep(20)
    ok &= diz(bool(acha(ns, r"^Filmes \(4\)")), "a lupa achou os filmes")
    ok &= diz(bool(acha(ns, r"^S.ries \(1\)")), "a lupa achou a série")
    s = acha(ns, r"^S.ries \(1\)"); c = acha(ns, "^Serie Simulada$")
    if c or s:
        for vez in (1, 2, 3):
            if "celular" in NOME: print("teclado:", teclado(), re.findall(r"mFrame=\S+|mHasSurface=\S+|isOnScreen=\S+|isVisible=\S+", sh("dumpsys window InputMethod"))[:6]); print("foco:", sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'").strip(), flush=True); sh("input swipe 1200 480 1200 130 500"); time.sleep(3) # tira a capa de perto da barra de gestos
            ns = foto("busca-serie"); c = acha(ns, "^Serie Simulada$"); s = acha(ns, r"^S.ries \(1\)")
            if c or s: # o nome aparece no meio da capa e embaixo dela
                n = min(c, key=lambda n: n["y"]) if c else dict(x=s[0]["x"], y=s[0]["y"] + 120)
                print(f"série, toque {vez} em", n["x"], n["y"], flush=True); toca(n)
            time.sleep(8); ns = foto("serie-ficha")
            if acha(ns, "Temporada 1"): break
            print("ficha: na tela:", [n["t"] for n in ns if n["t"]][:30], sh("dumpsys window | grep mCurrentFocus").strip(), flush=True)
        ok &= diz(bool(acha(ns, "Temporada 1")), "a série abriu com os episódios")
        toca_serie(ns)
        for _ in range(4):
            if acha(tela(), r"^Filmes \(4\)"): break
            sh("input keyevent 4"); time.sleep(3)
        ok &= diz(bool(acha(tela(), r"^Filmes \(4\)")), "Voltar da série retorna para a busca")
        sh("input keyevent 4"); time.sleep(3); ns = foto("busca-voltou")
        ok &= diz(vivo() and not acha(ns, r"^Filmes \(4\)"), "Voltar da busca retorna para o início")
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
