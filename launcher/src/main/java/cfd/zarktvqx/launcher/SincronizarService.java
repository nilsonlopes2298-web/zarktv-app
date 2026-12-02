package cfd.zarktvqx.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Conversa com o painel: registra a box, manda a ficha, recebe banners/avisos/bloqueio
 * e executa os comandos (instalar, atualizar, desinstalar, esconder...).
 */
public class SincronizarService extends Service {
    public static final String ATUALIZOU = "cfd.zarktvqx.launcher.ATUALIZOU";
    private static final AtomicBoolean rodando = new AtomicBoolean(false);

    // Progresso mostrado na tela de atualização obrigatória
    public static volatile String trabalhoTexto = null;
    public static volatile int trabalhoPorcento = -1;

    public static void agora(Context c) {
        Intent i = new Intent(c, SincronizarService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {}
    }

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel("zark", "ZarkTV", NotificationManager.IMPORTANCE_MIN));
            Notification n = new Notification.Builder(this, "zark")
                    .setContentTitle("ZarkTV")
                    .setContentText("Conferindo atualizações")
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .build();
            startForeground(7, n);
        }
        if (!rodando.compareAndSet(false, true)) return START_NOT_STICKY;
        new Thread(new Runnable() {
            @Override public void run() {
                PowerManager.WakeLock wl = null;
                try {
                    PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                    wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zark:sync");
                    wl.acquire(10 * 60 * 1000L);
                    sincronizar(SincronizarService.this);
                } catch (Throwable ignored) {
                } finally {
                    if (wl != null && wl.isHeld()) wl.release();
                    trabalhoTexto = null;
                    trabalhoPorcento = -1;
                    rodando.set(false);
                    avisarTela(SincronizarService.this);
                    stopSelf();
                }
            }
        }, "zark-sync").start();
        return START_NOT_STICKY;
    }

    static void avisarTela(Context c) {
        c.sendBroadcast(new Intent(ATUALIZOU).setPackage(c.getPackageName()));
    }

    public static JSONObject estado(Context c) {
        try {
            return new JSONObject(Box.prefs(c).getString("estado", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    static File pastaApks(Context c) {
        File base = (Build.VERSION.SDK_INT < 24 && c.getExternalCacheDir() != null) ? c.getExternalCacheDir() : c.getCacheDir();
        File d = new File(base, "apks");
        d.mkdirs();
        if (Build.VERSION.SDK_INT < 24) { d.setReadable(true, false); d.setExecutable(true, false); }
        return d;
    }

    // ---------------------------------------------------------------------------------------

    static void sincronizar(Context c) throws Exception {
        Rede.preparar(c);
        SharedPreferences sp = Box.prefs(c);

        // 0) Box com root: desliga o Play Protect, acerta o relógio e concede o armazenamento
        Controle.desligarPlayProtect(c);
        Controle.ajustarRelogio(c);
        Controle.concederArmazenamento(c);

        // 1) Registra a box na primeira vez
        if (Box.token(c) == null) {
            JSONObject r = Rede.post("/registrar", Box.ficha(c));
            if (!r.has("token")) return;
            sp.edit().putString("token", r.getString("token")).putString("codigo", r.optString("codigo", "—")).apply();
        }

        // 2) Ficha + recebe o que o painel quer
        JSONObject r = Rede.post("/ping", Box.ficha(c));
        if (r.optBoolean("token_invalido")) {
            sp.edit().remove("token").apply();
            return;
        }
        if (r.has("erro") && !r.has("codigo")) return;
        // diferença entre a hora certa (servidor) e o relógio da box, para mostrar o horário do Brasil certo
        long offset = r.has("hora_servidor") ? (r.optLong("hora_servidor") - System.currentTimeMillis()) : sp.getLong("rel_offset", 0);
        sp.edit().putString("estado", r.toString())
                .putString("codigo", r.optString("codigo", Box.codigo(c)))
                .putString("cliente", r.optString("cliente", null))
                .putLong("rel_offset", offset)
                .putLong("ultimo_ok", System.currentTimeMillis())
                .apply();
        avisarTela(c);

        // 2b) Box minha com root: tenta virar "dona" sozinha (controle total sem o PC)
        if (r.optBoolean("controle_total")) Controle.virarDonaComRoot(c);

        // 3) Box minha: tela inicial fixa, nada de instalar por fora, sem atualização do fabricante.
        //    Box do cliente: libera tudo.
        Controle.proteger(c, r.optBoolean("controle_total"), r.optBoolean("bloquear_fora"));
        if (r.optBoolean("controle_total") && r.optBoolean("dns_fixo", true)) {
            Controle.definirDns(r.optString("dns1", "8.8.8.8"), r.optString("dns2", "1.1.1.1"));
        }

        // 4) Limpa os apps marcados como lixo (TV Express, Netflix, Kodi...).
        //    Box minha (controle total): DESINSTALA. Box do cliente: só esconde (reversível).
        JSONArray lixo = r.optJSONArray("lixo");
        if (lixo != null && Controle.silencioso(c)) {
            boolean minha = r.optBoolean("controle_total");
            for (int i = 0; i < lixo.length(); i++) {
                String p = lixo.optString(i);
                if (p.length() == 0 || !Box.instalado(c, p)) continue;
                if (minha) {
                    String e = Controle.desinstalar(c, p);
                    if (e != null) Controle.esconder(c, p, true); // app do sistema: não dá pra desinstalar, então esconde
                } else {
                    Controle.esconder(c, p, true);
                }
            }
        }

        // 5) Apps que toda box tem que ter (ZarkPlay, UniTV...).
        //    Só instala sozinho nas boxes MINHAS (controle total). Na box do cliente fica off:
        //    o app aparece na fileira e só instala quando a pessoa aperta nele.
        JSONArray iniciais = r.optJSONArray("iniciais");
        if (iniciais != null && r.optBoolean("controle_total") && Controle.silencioso(c)) {
            for (int i = 0; i < iniciais.length(); i++) {
                JSONObject a = iniciais.optJSONObject(i);
                if (a == null) continue;
                String p = a.optString("pacote");
                String url = a.optString("url");
                if (p.length() == 0 || url.length() == 0 || Box.instalado(c, p)) continue;
                long falhou = sp.getLong("falhou_" + p, 0);
                if (System.currentTimeMillis() - falhou < 6 * 3600 * 1000L) continue;
                String erro = baixarEInstalar(c, url, a.optString("sha256"), a.optString("nome", p), false);
                if (erro != null) sp.edit().putLong("falhou_" + p, System.currentTimeMillis()).apply();
            }
        }

        // 6) Comandos mandados pelo painel
        JSONArray cmds = r.optJSONArray("comandos");
        if (cmds != null) {
            for (int i = 0; i < cmds.length(); i++) {
                JSONObject cmd = cmds.optJSONObject(i);
                if (cmd != null) executar(c, cmd);
            }
        }

        // 6b) Box minha com limpeza ligada: só fica o que você quer (nossos apps, YouTube, permitidos)
        if (r.optBoolean("controle_total") && r.optBoolean("limpeza") && Controle.silencioso(c)) {
            java.util.Set<String> manter = new java.util.HashSet<>();
            manter.add(c.getPackageName());
            for (String p : HomeActivity.YOUTUBE) manter.add(p);
            for (String p : HomeActivity.ZARKPLAY) manter.add(p);
            manter.addAll(HomeActivity.fixados(c));
            String[] listas = {"iniciais", "loja"};
            for (String nome : listas) {
                JSONArray l = r.optJSONArray(nome);
                if (l != null) for (int i = 0; i < l.length(); i++) {
                    JSONObject a = l.optJSONObject(i);
                    if (a != null && a.optString("pacote").length() > 0) manter.add(a.optString("pacote"));
                }
            }
            JSONArray perm = r.optJSONArray("permitidos");
            if (perm != null) for (int i = 0; i < perm.length(); i++) manter.add(perm.optString(i));
            Controle.limpar(c, manter);
        }

        // 6c) Colher APKs novos: o painel pediu o APK de apps que já atualizaram nesta box
        JSONArray coletar = r.optJSONArray("coletar");
        if (coletar != null) {
            for (int i = 0; i < coletar.length(); i++) colher(c, coletar.optString(i));
        }

        // 7) Alivia a memória
        java.util.Set<String> manter = new java.util.HashSet<>();
        Controle.aliviar(c, manter);
    }

    /** Baixa a nova launcher e instala de forma que sobreviva ao app ser fechado. */
    static void atualizarLauncher(Context c, String url, String sha256) {
        if (url == null || !url.startsWith("https://")) return;
        // Progresso discreto no canto da tela inicial (sem tela cheia), igual ao UniTV.
        trabalhoTexto = "Atualizando ZarkTV";
        trabalhoPorcento = 0;
        avisarTela(c);
        File apk = new File(pastaApks(c), "launcher_novo.apk");
        try {
            String hash = Rede.baixarArquivo(url, apk, new Rede.Progresso() {
                @Override public void agora(int pc) { trabalhoPorcento = pc; }
            });
            if (sha256 != null && sha256.length() == 64 && !sha256.equalsIgnoreCase(hash)) { apk.delete(); return; }
            trabalhoPorcento = 100;
            if (Root.tem()) {
                // instala solto: mesmo matando a launcher, o pm termina sozinho
                String tmp = "/data/local/tmp/zark_launcher.apk";
                Root.rodar("cat " + Root.aspas(apk.getAbsolutePath()) + " > " + tmp + " && chmod 644 " + tmp
                        + " && (nohup sh -c 'sleep 2; pm install -r " + tmp + "; rm -f " + tmp
                        + "; am start -n " + c.getPackageName() + "/.HomeActivity' >/dev/null 2>&1 &)");
            } else if (Box.ehDona(c)) {
                Controle.instalar(c, apk); // PackageInstaller do sistema aguenta a troca
            } else {
                Controle.instalar(c, apk); // modo simples: abre o instalador
            }
        } catch (Exception ignored) {
            apk.delete();
        }
    }

    /** O cliente pediu suporte na própria box: avisa o painel (fica marcada "pediu ajuda"). */
    static void suporte(final Context c, final Runnable feito) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Rede.preparar(c);
                    JSONObject j = new JSONObject();
                    j.put("token", Box.token(c));
                    Rede.post("/suporte", j);
                } catch (Exception ignored) {}
                if (feito != null) Ui.rodarNaTela(feito);
            }
        }).start();
    }

    /** O cliente pediu pra instalar um app: avisa o painel (fica marcada "pediu app").
     *  Depois que o ZarkTV liberar, o bloqueio de instalar fora sai por uma janela de tempo. */
    static void pedirApp(final Context c, final Runnable feito) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Rede.preparar(c);
                    JSONObject j = new JSONObject();
                    j.put("token", Box.token(c));
                    Rede.post("/pedir-app", j);
                } catch (Exception ignored) {}
                if (feito != null) Ui.rodarNaTela(feito);
            }
        }).start();
    }

    /** O cliente aceitou "melhorar o sistema": marca a box como controle total no painel e sincroniza
     *  (aí a limpeza, o bloqueio de instalar fora e a trava da launcher entram sozinhos). */
    static void otimizar(final Context c) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Rede.preparar(c);
                    JSONObject j = new JSONObject();
                    j.put("token", Box.token(c));
                    Rede.post("/otimizar", j);
                } catch (Exception ignored) {}
                agora(c);
            }
        }).start();
    }

    /** Confere no GitHub se há launcher mais nova e, se houver, mostra "Atualizar agora / Depois". */
    static void buscarAtualizacaoLauncher(final Context c, final Runnable jaAtual) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Rede.preparar(c);
                    byte[] b = Rede.baixarBytes("https://github.com/nilsonlopes2298-web/zarktv-app/releases/download/launcher/version-launcher.json");
                    JSONObject j = new JSONObject(new String(b, "UTF-8"));
                    if (j.optInt("codigo") > BuildConfig.VERSION_CODE) {
                        JSONObject cmd = new JSONObject();
                        cmd.put("tipo", "instalar");
                        cmd.put("pacote", c.getPackageName());
                        cmd.put("url", j.optString("url"));
                        cmd.put("sha256", j.optString("sha256"));
                        cmd.put("nome", "ZarkTV Launcher " + j.optString("version"));
                        Box.prefs(c).edit().putString("pendente", cmd.toString()).apply();
                        avisarTela(c);
                    } else if (jaAtual != null) {
                        Ui.rodarNaTela(jaAtual);
                    }
                } catch (Exception e) {
                    if (jaAtual != null) Ui.rodarNaTela(jaAtual);
                }
            }
        }).start();
    }

    /** Lê o APK instalado deste pacote e manda para o painel (para espalhar a versão nova). */
    static void colher(Context c, String pacote) {
        if (pacote == null || pacote.length() == 0) return;
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(pacote, 0);
            int codigo = pi.versionCode;
            if (Box.prefs(c).getInt("colhido_" + pacote, 0) >= codigo) return; // já mandei esta versão
            String caminho = pi.applicationInfo.sourceDir;
            if (caminho == null) return;
            File apk = new File(caminho);
            if (!apk.canRead() || apk.length() < 1000) {
                // base.apk pode não ser legível direto; com root, copia para o cache
                if (!Root.tem()) return;
                File copia = new File(pastaApks(c), "colher_" + pacote + ".apk");
                Root.rodar("cat " + Root.aspas(caminho) + " > " + Root.aspas(copia.getAbsolutePath()) + " && chmod 644 " + Root.aspas(copia.getAbsolutePath()));
                if (!copia.exists() || copia.length() < 1000) return;
                apk = copia;
            }
            JSONObject rr = Rede.enviarArquivo("/subir-apk?token=" + Box.token(c) + "&pacote=" + pacote, apk);
            if (rr.optBoolean("ok")) Box.prefs(c).edit().putInt("colhido_" + pacote, codigo).apply();
            if (apk.getName().startsWith("colher_")) apk.delete();
        } catch (Exception ignored) {}
    }

    private static void responder(Context c, JSONObject cmd, String erro) {
        try {
            JSONObject j = new JSONObject();
            j.put("token", Box.token(c));
            j.put("id", cmd.optString("id"));
            j.put("ok", erro == null);
            if (erro != null) j.put("erro", erro);
            Rede.post("/comando", j);
        } catch (Exception ignored) {}
    }

    private static void executar(Context c, JSONObject cmd) {
        String tipo = cmd.optString("tipo");
        String pacote = cmd.optString("pacote");
        String erro;
        switch (tipo) {
            case "instalar": {
                boolean obrigatoria = cmd.optBoolean("obrigatoria");
                boolean eAMinha = c.getPackageName().equals(pacote);
                // Atualização da própria launcher (não obrigatória): SEMPRE pergunta "Atualizar agora / Depois",
                // mesmo com root, porque atualizar a launcher reinicia a tela inicial.
                // Em modo simples, qualquer app não obrigatório também pergunta.
                if ((!obrigatoria && eAMinha) || (!Controle.silencioso(c) && !obrigatoria)) {
                    Box.prefs(c).edit().putString("pendente", cmd.toString()).apply();
                    avisarTela(c);
                    responder(c, cmd, "Aguardando o cliente aceitar");
                    return;
                }
                if (eAMinha) {
                    // Atualizar a própria launcher: baixa e instala "solto" (nohup), porque o Android
                    // mata o app no meio da troca. Assim a instalação termina mesmo a tela fechando.
                    responder(c, cmd, null);
                    atualizarLauncher(c, cmd.optString("url"), cmd.optString("sha256"));
                    return;
                }
                erro = baixarEInstalar(c, cmd.optString("url"), cmd.optString("sha256"), cmd.optString("nome", "atualização"), obrigatoria);
                break;
            }
            case "desinstalar":
                erro = Controle.desinstalar(c, pacote);
                break;
            case "esconder":
                erro = Controle.esconder(c, pacote, true);
                break;
            case "mostrar":
                erro = Controle.esconder(c, pacote, false);
                break;
            case "limpar":
                Controle.aliviar(c, new java.util.HashSet<String>());
                erro = null;
                break;
            case "reiniciar":
                responder(c, cmd, Controle.reiniciar(c) ? null : "Box no modo simples: não dá para reiniciar");
                return;
            case "esquecer":
                Box.prefs(c).edit().remove("token").remove("estado").remove("cliente").apply();
                erro = null;
                break;
            case "login":
                loginRemoto(c, cmd);
                return;
            default:
                erro = "Comando desconhecido: " + tipo;
        }
        responder(c, cmd, erro);
    }

    /** Suporte remoto: abre um app na box e digita usuário e senha sozinho. Precisa de root.
     *  Depois manda uma foto da tela pro painel, pra conferir o resultado à distância. */
    private static void loginRemoto(Context c, JSONObject cmd) {
        String pacote = cmd.optString("pacote");
        String usuario = cmd.optString("usuario");
        String senha = cmd.optString("senha");
        int espera = cmd.optInt("espera_ms", 9000);
        int teclaCampo = cmd.optInt("tecla_campo", 20);    // DPAD_DOWN entre usuário e senha
        int teclaEnviar = cmd.optInt("tecla_enviar", 23);  // DPAD_CENTER para confirmar
        if (pacote.length() == 0) { responder(c, cmd, "Sem o pacote do app"); return; }
        if (!Root.tem()) { responder(c, cmd, "A box precisa de root para digitar o login"); return; }
        StringBuilder sb = new StringBuilder();
        sb.append("am force-stop ").append(pacote).append("; ");
        sb.append("monkey -p ").append(pacote).append(" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; ");
        sb.append("sleep ").append(Math.max(1, espera / 1000)).append("; ");
        if (usuario.length() > 0) sb.append("input text ").append(Root.aspas(usuario.replace(" ", "%s"))).append("; sleep 1; ");
        sb.append("input keyevent ").append(teclaCampo).append("; sleep 1; ");
        if (senha.length() > 0) sb.append("input text ").append(Root.aspas(senha.replace(" ", "%s"))).append("; sleep 1; ");
        sb.append("input keyevent ").append(teclaEnviar).append("; ");
        Root.Resultado r = Root.rodar(sb.toString());
        enviarFoto(c);
        responder(c, cmd, r.ok ? null : ("Não consegui digitar: " + r.saida));
    }

    /** Tira um print da tela e manda pro painel (pra conferir o login remoto). Silencioso se não der. */
    private static void enviarFoto(Context c) {
        try {
            if (!Root.tem()) return;
            Thread.sleep(2500);
            Root.Resultado r = Root.rodar(
                "screencap -p /data/local/tmp/ztela.png >/dev/null 2>&1; base64 /data/local/tmp/ztela.png; rm -f /data/local/tmp/ztela.png");
            if (!r.ok) return;
            String b64 = r.saida.replaceAll("\\s", "");
            if (b64.length() < 100 || b64.length() > 8_000_000) return;
            JSONObject j = new JSONObject();
            j.put("token", Box.token(c));
            j.put("foto", b64);
            Rede.post("/foto", j);
        } catch (Exception ignored) {}
    }

    /** Baixa, confere e instala. obrigatoria = mostra a tela "Instalando atualização" por cima de tudo. */
    static String baixarEInstalar(Context c, String url, String sha256, String nome, boolean obrigatoria) {
        if (url == null || url.length() == 0) return "Sem endereço do APK";
        if (!url.startsWith("https://")) return "Só aceito APK por https";
        trabalhoTexto = "Instalando " + nome;
        trabalhoPorcento = 0;
        if (obrigatoria) {
            Intent i = new Intent(c, AtualizandoActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { c.startActivity(i); } catch (Exception ignored) {}
        }
        File apk = new File(pastaApks(c), "zark_" + Math.abs(url.hashCode()) + ".apk");
        try {
            String hash = Rede.baixarArquivo(url, apk, new Rede.Progresso() {
                @Override public void agora(int pc) { trabalhoPorcento = pc; }
            });
            if (sha256 != null && sha256.length() == 64 && !sha256.equalsIgnoreCase(hash)) {
                apk.delete();
                return "APK baixado diferente do enviado (conferência falhou)";
            }
            if (Build.VERSION.SDK_INT < 24) { apk.setReadable(true, false); }
            trabalhoPorcento = 100;
            String erro = Controle.instalar(c, apk);
            if (Controle.silencioso(c)) apk.delete();
            return erro;
        } catch (Exception e) {
            apk.delete();
            return "Erro ao baixar: " + e.getMessage();
        } finally {
            trabalhoTexto = null;
            trabalhoPorcento = -1;
        }
    }

    /** Usado pela tela inicial no modo simples ("Atualizar agora"). */
    static void instalarPendente(final Context c) {
        final String txt = Box.prefs(c).getString("pendente", null);
        if (txt == null) return;
        Box.prefs(c).edit().remove("pendente").apply();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Rede.preparar(c);
                    JSONObject cmd = new JSONObject(txt);
                    // Se o que está pendente é a PRÓPRIA launcher, instala "solto" e volta pra Home sozinho
                    // (senão o pm install mata o app no meio e fica na tela do sistema até apertar a casinha).
                    if (c.getPackageName().equals(cmd.optString("pacote"))) {
                        responder(c, cmd, null);
                        atualizarLauncher(c, cmd.optString("url"), cmd.optString("sha256"));
                    } else {
                        String erro = baixarEInstalar(c, cmd.optString("url"), cmd.optString("sha256"), cmd.optString("nome", "atualização"), true);
                        responder(c, cmd, erro);
                    }
                } catch (Exception ignored) {}
            }
        }).start();
    }

    /** Instalar um app escolhido na lojinha ou no cartão (YouTube/ZarkPlay que ainda não tem).
     *  pacote != null (lojinha): depois de instalar, já fixa o app na tela inicial. */
    static void instalarApp(final Context c, final String url, final String sha, final String nome) {
        instalarApp(c, url, sha, nome, null);
    }

    static void instalarApp(final Context c, final String url, final String sha, final String nome, final String pacote) {
        new Thread(new Runnable() {
            @Override public void run() {
                Rede.preparar(c);
                String erro = baixarEInstalar(c, url, sha, nome, true);
                if (erro == null && pacote != null && pacote.length() > 0 && !ehAppPrincipal(pacote)) {
                    HomeActivity.fixar(c, pacote, true); // já aparece na tela inicial
                }
                avisarTela(c);
            }
        }).start();
    }

    /** Apps que já têm cartão fixo na tela inicial (não precisam ser fixados de novo). */
    static boolean ehAppPrincipal(String p) {
        for (String x : HomeActivity.ZARKPLAY) if (x.equals(p)) return true;
        for (String x : HomeActivity.UNITV) if (x.equals(p)) return true;
        for (String x : HomeActivity.YOUTUBE) if (x.equals(p)) return true;
        return false;
    }
}
