#!/usr/bin/env python3
"""Servidor IPTV de mentira (API Xtream) só para o teste automático: login, 6 canais, 4 filmes e 1 série."""
import http.server, json, os, sys, time, urllib.parse
PORTA, LOG = int(sys.argv[1]), sys.argv[2]
UTIL, SENHA = "simulado", "senha123"
def anota(*a):
    with open(LOG, "a") as f: f.write(" ".join(map(str, (int(time.time()),) + a)) + "\n")
class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    comeco = 0
    def log_message(self, *a): pass
    def corpo(self, dados, tipo="application/json", cod=200):
        self.send_response(cod); self.send_header("Content-Type", tipo); self.send_header("Content-Length", str(len(dados))); self.end_headers()
        if self.command != "HEAD": self.wfile.write(dados)
    def do_HEAD(self): self.do_GET()
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = {k: v[0] for k, v in urllib.parse.parse_qs(u.query).items()}
        try: self.rota(u, q)
        except (BrokenPipeError, ConnectionResetError): self.close_connection = True
    def rota(self, u, q):
        if u.path == "/player_api.php":
            ok = q.get("username", "").startswith(UTIL) and q.get("password") == SENHA; a = q.get("action", "")
            anota("API", a or "login", "ok" if ok else "recusado")
            # Conta encerrada: igual aos servidores de verdade, que respondem 404 (arquivo criado pelo robô).
            if os.path.exists("conta_encerrada"): anota("ENCERRADA", a or "login"); return self.corpo(b'{"error":"User not found"}', cod=404)
            if not ok: return self.corpo(b'{"user_info":{"auth":0}}')
            cat = [{"category_id": "1", "category_name": "ABERTOS"}, {"category_id": "2", "category_name": "ESPORTES"}]
            r = {"": {"user_info": {"username": q.get("username"), "auth": 1, "status": "Active", "exp_date": "4102444800", "active_cons": "0", "max_connections": "2"},
                      "server_info": {"url": "10.0.2.2", "port": str(PORTA), "server_protocol": "http", "timezone": "America/Fortaleza"}},
                 "get_live_categories": cat,
                 "get_live_streams": [{"num": i, "name": f"Canal Simulado {i}", "stream_type": "live", "stream_id": i, "stream_icon": "", "epg_channel_id": None, "category_id": "1" if i < 4 else "2", "tv_archive": 0} for i in range(1, 7)],
                 "get_vod_categories": [{"category_id": "10", "category_name": "FILMES DE TESTE"}],
                 "get_vod_streams": [{"num": i, "name": f"Filme Simulado {i}", "stream_type": "movie", "stream_id": 100 + i, "stream_icon": "", "rating": "7", "added": "1790000000", "category_id": "10", "container_extension": "mp4"} for i in range(1, 5)],
                 "get_series_categories": [{"category_id": "20", "category_name": "SERIES DE TESTE"}],
                 "get_series": [{"num": 1, "name": "Serie Simulada", "series_id": 200, "cover": "", "category_id": "20", "last_modified": "1790000000"}],
                 "get_vod_info": {"info": {"plot": "Filme de teste", "duration_secs": 120}, "movie_data": {"stream_id": 101, "name": "Filme Simulado 1", "container_extension": "mp4"}},
                 "get_series_info": {"info": {"name": "Serie Simulada", "plot": "Série de teste"}, "episodes": {"1": [{"id": str(300 + i), "episode_num": i, "title": f"Episodio {i}", "season": 1, "container_extension": "mp4", "info": {}} for i in range(1, 4)]}},
                 "get_short_epg": {"epg_listings": []}}.get(a, [])
            return self.corpo(json.dumps(r).encode())
        if os.path.exists("conta_encerrada"): anota("ENCERRADA", "video"); return self.corpo(b"", cod=404)
        if u.path == "/xmltv.php": return self.corpo(b'<?xml version="1.0"?><tv></tv>', "text/xml")
        if u.path.startswith(("/live/", f"/{UTIL}/")) or u.path.endswith(".ts"):
            if SENHA not in u.path: return self.corpo(b"", cod=403)
            anota("CANAL_ABRIU", u.path)
            self.send_response(200); self.send_header("Content-Type", "video/mp2t"); self.send_header("Connection", "close"); self.end_headers(); self.close_connection = True
            if self.command == "HEAD": return
            n, passo, prox = 0, 188 * 700, 5
            with open("canal.ts", "rb") as f:
                taxa = os.path.getsize("canal.ts") / 180 * 1.3
                while not os.path.exists("conta_encerrada") and (b := f.read(passo)):
                    self.wfile.write(b); n += len(b)
                    if n > 2_000_000: time.sleep(len(b) / taxa)
                    if n // 100_000 >= prox: anota("CANAL_BYTES", u.path, n); prox = n // 100_000 + 5
            return
        serie = u.path.startswith("/series/")
        if u.path.startswith("/movie/") or serie:
            arq = "serie.mp4" if serie and os.path.exists("serie.mp4") else "filme.mp4"
            tam = os.path.getsize(arq); ini, fim = 0, tam - 1; faixa = self.headers.get("Range")
            if faixa:
                a, _, b = faixa.split("=")[1].partition("-"); ini = int(a or 0); fim = int(b) if b else fim
            anota("SERIE" if serie else "FILME", u.path, faixa or "-")
            self.send_response(206 if faixa else 200); self.send_header("Content-Type", "video/mp4"); self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(fim - ini + 1))
            if faixa: self.send_header("Content-Range", f"bytes {ini}-{fim}/{tam}")
            self.end_headers()
            if self.command == "HEAD": return
            with open(arq, "rb") as f:
                f.seek(ini); r = fim - ini + 1
                while r > 0 and (b := f.read(min(65536, r))):
                    # Série: servidor instável. 40 s bom, depois 56 s mudo. Quem guarda só 40 s de vídeo trava aqui.
                    if serie:
                        H.comeco = H.comeco or time.time(); d = time.time() - H.comeco
                        if 40 < d < 96: anota("SERIE_MUDA", f.tell()); time.sleep(96 - d)
                    self.wfile.write(b); r -= len(b)
            return
        anota("404", self.path.replace(SENHA, "***")); self.corpo(b"", cod=404)
http.server.ThreadingHTTPServer(("0.0.0.0", PORTA), H).serve_forever()
