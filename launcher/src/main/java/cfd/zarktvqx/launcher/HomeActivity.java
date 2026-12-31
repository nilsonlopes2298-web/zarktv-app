package cfd.zarktvqx.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Tela inicial da box. Feita em 1920x1080 e ajustada ao tamanho real da TV. */
public class HomeActivity extends Activity {
    static final String[] YOUTUBE = {
            "com.google.android.youtube.tv", "com.google.android.youtube.googletv",
            "com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv", "com.teamsmart.videomanager.tv",
            "com.google.android.youtube"};
    static final String[] ZARKPLAY = {"cfd.zarktvqx.zarkplay", "cfd.zarktvqx.tv", "io.github.axon07.channelbox"};
    // UniTV = com.global.unitviptv (o APK que o Nilson usa). Uniplay (com.uplay.android.one) NÃO entra.
    static final String[] UNITV = {"com.global.unitviptv"};

    private final Handler relogio = new Handler();
    private FrameLayout raiz;
    private FrameLayout bannerBox;
    private android.widget.HorizontalScrollView fileiraRolar;
    private int idTopo = -1;
    private TextView hora, data, rodape, chip, avisoNet, chipAtualiza;
    private SinalView sinal;
    private ImageView bannerImg;
    private TextView bannerSelo, bannerTitulo, bannerSub, bannerQrTexto;
    private ImageView bannerQr;
    private LinearLayout bannerQrCaixa;
    private View bannerSombra;
    private LinearLayout bolinhas, fileira;
    private View telaPorCima;
    private JSONArray banners = new JSONArray();
    private int bannerAtual = 0;
    private String avisoVisto;
    private android.animation.ObjectAnimator zoomFundo; // leve zoom contínuo na arte (dá vida)
    private LinearLayout textosBanner;                   // bloco de textos para animar a entrada
    private boolean boxFraca;                            // box lenta (1 GB/poucos núcleos): desliga animações

    private final BroadcastReceiver mudou = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            atualizarRede();
            aplicarEstado();
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.iniciar(this);
        boxFraca = detectarBoxFraca();
        // Box simples (sem root/dona): pede o armazenamento na primeira vez
        if (android.os.Build.VERSION.SDK_INT >= 23 && !Controle.silencioso(this)) {
            try {
                if (checkSelfPermission("android.permission.WRITE_EXTERNAL_STORAGE") != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE", "android.permission.READ_EXTERNAL_STORAGE"}, 1);
            } catch (Exception ignored) {}
        }
        avisoVisto = Box.prefs(this).getString("aviso_visto", "");
        montar();
        Despertador.agendar(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter(SincronizarService.ATUALIZOU);
        f.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
        registerReceiver(mudou, f);
        aplicarEstado();
        atualizarRede();
        relogio.removeCallbacksAndMessages(null);
        relogio.post(tique);
        // Conversa com o painel no máximo a cada 2 minutos ao voltar para o início
        long ultimo = Box.prefs(this).getLong("ultimo_tentou", 0);
        if (System.currentTimeMillis() - ultimo > 2 * 60 * 1000L) {
            Box.prefs(this).edit().putLong("ultimo_tentou", System.currentTimeMillis()).apply();
            SincronizarService.agora(this);
        }
        // Fecha o que ficou rodando escondido (box de 1 GB agradece)
        new Thread(new Runnable() {
            @Override public void run() { Controle.aliviar(HomeActivity.this, new java.util.HashSet<String>()); }
        }).start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(mudou); } catch (Exception ignored) {}
        relogio.removeCallbacksAndMessages(null);
        if (zoomFundo != null) { zoomFundo.cancel(); zoomFundo = null; }
    }

    @Override
    public void onBackPressed() {
        if (telaPorCima != null && !estado().optBoolean("bloqueada")) fecharPorCima();
        // na tela inicial o "voltar" não faz nada
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (telaPorCima == null && fileira.getChildCount() > 0) fileira.getChildAt(Math.min(1, fileira.getChildCount() - 1)).requestFocus();
    }

    private JSONObject estado() { return SincronizarService.estado(this); }

    // ------------------------------------------------------------------ montar

    private void montar() {
        raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Ui.FUNDO);
        setContentView(raiz);

        // Barra de cima
        TextView marca = Ui.marca(this, 44);
        raiz.addView(marca, pos(Ui.px(72), Ui.px(36), -2, -2));

        LinearLayout direita = new LinearLayout(this);
        direita.setGravity(Gravity.CENTER_VERTICAL);
        // Perfil e engrenagem perto do sinal (o cliente entra no nosso sistema ou abre as configurações)
        View perfil = topoIcone("perfil", new Runnable() {
            @Override public void run() { startActivity(new Intent(HomeActivity.this, EntrarActivity.class)); }
        });
        View engrenagem = topoIcone("config", new Runnable() {
            @Override public void run() { try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {} }
        });
        idTopo = engrenagem.getId();
        direita.addView(perfil, iconeTopo());
        direita.addView(engrenagem, iconeTopo());
        // O próprio sinal de rede é o atalho de Wi-Fi — um ícone só, sem repetir.
        final FrameLayout caixaSinal = new FrameLayout(this);
        caixaSinal.setFocusable(true);
        caixaSinal.setClickable(true);
        caixaSinal.setBackgroundDrawable(Ui.focavel(Ui.SUPERFICIE_2, 999));
        sinal = new SinalView(this);
        caixaSinal.addView(sinal, new FrameLayout.LayoutParams(Ui.px(42), Ui.px(32), Gravity.CENTER));
        caixaSinal.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean tem) {
                caixaSinal.animate().scaleX(tem ? 1.12f : 1f).scaleY(tem ? 1.12f : 1f).setDuration(150).start();
            }
        });
        caixaSinal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (estado().optBoolean("bloqueada")) return;
                try { startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); }
                catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)); } catch (Exception ignored) {}
                }
            }
        });
        LinearLayout.LayoutParams lsi = new LinearLayout.LayoutParams(Ui.px(64), Ui.px(64));
        lsi.leftMargin = Ui.px(14);
        direita.addView(caixaSinal, lsi);
        LinearLayout hd = new LinearLayout(this);
        hd.setOrientation(LinearLayout.VERTICAL);
        hd.setGravity(Gravity.RIGHT);
        hora = Ui.texto(this, "", 46, Ui.BRANCO, true);
        data = Ui.texto(this, "", 22, Ui.CINZA, false);
        hd.addView(hora);
        hd.addView(data);
        LinearLayout.LayoutParams lhd = new LinearLayout.LayoutParams(-2, -2);
        lhd.leftMargin = Ui.px(32);
        direita.addView(hd, lhd);
        FrameLayout.LayoutParams ld = new FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT | Gravity.TOP);
        ld.rightMargin = Ui.px(72);
        ld.topMargin = Ui.px(26);
        raiz.addView(direita, ld);

        // Aviso de internet no topo (aparece só quando a conexão cai ou está fraca)
        avisoNet = Ui.texto(this, "", 22, Ui.BRANCO, true);
        avisoNet.setPadding(Ui.px(24), Ui.px(10), Ui.px(24), Ui.px(10));
        avisoNet.setBackgroundDrawable(Ui.caixa(Ui.VERMELHO, 40));
        avisoNet.setVisibility(View.GONE);
        FrameLayout.LayoutParams lan = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        lan.topMargin = Ui.px(34);
        raiz.addView(avisoNet, lan);

        // Banner (anúncios do painel)
        // Anúncio em tela cheia, rodando por trás de tudo (topo e botões ficam por cima).
        FrameLayout banner = bannerBox = new FrameLayout(this);
        banner.setBackgroundColor(Ui.FUNDO);
        bannerImg = new ImageView(this);
        bannerImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        banner.addView(bannerImg, new FrameLayout.LayoutParams(-1, -1));
        View sombra = bannerSombra = new View(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xE6000000, 0x40000000, 0x00000000});
        sombra.setBackgroundDrawable(g);
        banner.addView(sombra, new FrameLayout.LayoutParams(-1, -1));
        // Escurece em cima (hora/sinal) e embaixo (botões dos apps) para tudo ficar legível sobre o anúncio.
        View sombraTopo = new View(this);
        sombraTopo.setBackgroundDrawable(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xB3000000, 0x00000000}));
        banner.addView(sombraTopo, new FrameLayout.LayoutParams(-1, Ui.px(220), Gravity.TOP));
        View sombraBaixo = new View(this);
        sombraBaixo.setBackgroundDrawable(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xF2000000, 0xB3000000, 0x00000000}));
        banner.addView(sombraBaixo, new FrameLayout.LayoutParams(-1, Ui.px(520), Gravity.BOTTOM));
        LinearLayout textos = textosBanner = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        bannerSelo = Ui.texto(this, "", 20, Ui.BRANCO, true);
        bannerSelo.setPadding(Ui.px(20), Ui.px(8), Ui.px(20), Ui.px(8));
        bannerSelo.setBackgroundDrawable(Ui.caixa(Ui.VERMELHO, 40));
        textos.addView(bannerSelo, new LinearLayout.LayoutParams(-2, -2));
        bannerTitulo = Ui.texto(this, "", 116, Ui.BRANCO, true);
        bannerTitulo.setLineSpacing(0, 0.98f);
        bannerTitulo.setShadowLayer(18f, 0f, Ui.px(4), 0xCC000000); // lê bem por cima de qualquer arte
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(Ui.px(1320), -2);
        lt.topMargin = Ui.px(20);
        textos.addView(bannerTitulo, lt);
        bannerSub = Ui.texto(this, "", 28, Ui.CINZA, false);
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(Ui.px(1000), -2);
        ls.topMargin = Ui.px(14);
        textos.addView(bannerSub, ls);
        FrameLayout.LayoutParams ltx = new FrameLayout.LayoutParams(-2, -2, Gravity.LEFT | Gravity.BOTTOM);
        ltx.leftMargin = Ui.px(72);
        ltx.bottomMargin = Ui.px(440);
        banner.addView(textos, ltx);
        // QR Code do anunciante (WhatsApp, cardápio, Instagram)
        bannerQrCaixa = new LinearLayout(this);
        bannerQrCaixa.setOrientation(LinearLayout.VERTICAL);
        bannerQrCaixa.setGravity(Gravity.CENTER_HORIZONTAL);
        bannerQrCaixa.setPadding(Ui.px(16), Ui.px(16), Ui.px(16), Ui.px(12));
        bannerQrCaixa.setBackgroundDrawable(Ui.caixa(Ui.BRANCO, 20));
        bannerQr = new ImageView(this);
        bannerQrCaixa.addView(bannerQr, new LinearLayout.LayoutParams(Ui.px(220), Ui.px(220)));
        bannerQrTexto = Ui.texto(this, "", 20, 0xFF111111, true);
        LinearLayout.LayoutParams lqt = new LinearLayout.LayoutParams(-2, -2);
        lqt.topMargin = Ui.px(8);
        bannerQrCaixa.addView(bannerQrTexto, lqt);
        FrameLayout.LayoutParams lq = new FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT | Gravity.TOP);
        lq.rightMargin = Ui.px(72);
        lq.topMargin = Ui.px(170);
        banner.addView(bannerQrCaixa, lq);
        bannerQrCaixa.setVisibility(View.GONE);
        bolinhas = new LinearLayout(this);
        FrameLayout.LayoutParams lb = new FrameLayout.LayoutParams(-2, -2, Gravity.LEFT | Gravity.BOTTOM);
        lb.leftMargin = Ui.px(72);
        lb.bottomMargin = Ui.px(400);
        banner.addView(bolinhas, lb);
        raiz.addView(banner, 0, new FrameLayout.LayoutParams(-1, -1));

        // Meus apps
        TextView titulo = Ui.texto(this, "Meus apps", 24, Ui.CINZA, true);
        FrameLayout.LayoutParams ltit = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        ltit.topMargin = Ui.px(804); // apps bem mais baixos, perto da base da TV
        raiz.addView(titulo, ltit);
        fileira = new LinearLayout(this);
        fileira.setGravity(Gravity.CENTER_HORIZONTAL); // apps centralizados
        fileira.setClipChildren(false);
        fileira.setClipToPadding(false);
        fileira.setPadding(Ui.px(20), Ui.px(16), Ui.px(20), Ui.px(8));
        raiz.setClipChildren(false);
        // rola para o lado quando tiver muitos apps fixados
        android.widget.HorizontalScrollView rolar = fileiraRolar = new android.widget.HorizontalScrollView(this);
        rolar.setId(View.generateViewId());
        rolar.setHorizontalScrollBarEnabled(false);
        rolar.setClipChildren(false);
        rolar.setClipToPadding(false);
        rolar.setFillViewport(true); // centraliza os apps quando cabem na tela
        rolar.addView(fileira);
        FrameLayout.LayoutParams lrol = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        lrol.topMargin = Ui.px(840);
        raiz.addView(rolar, lrol);
        montarCartoes();

        // Aviso de vencimento e rodapé
        chip = Ui.texto(this, "", 22, Ui.BRANCO, false);
        chip.setPadding(Ui.px(28), Ui.px(14), Ui.px(28), Ui.px(14));
        chip.setBackgroundDrawable(Ui.caixa(Ui.SUPERFICIE_1, 40));
        chip.setVisibility(View.GONE);
        FrameLayout.LayoutParams lc = new FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT | Gravity.BOTTOM);
        lc.rightMargin = Ui.px(72);
        lc.bottomMargin = Ui.px(52);
        raiz.addView(chip, lc);
        rodape = Ui.texto(this, "", 17, Ui.CINZA_FRACO, false);
        FrameLayout.LayoutParams lr = new FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT | Gravity.BOTTOM);
        lr.rightMargin = Ui.px(72);
        lr.bottomMargin = Ui.px(26);
        raiz.addView(rodape, lr);

        // Progresso discreto da atualização no canto inferior direito (igual ao UniTV)
        chipAtualiza = Ui.texto(this, "", 20, Ui.BRANCO, true);
        chipAtualiza.setPadding(Ui.px(24), Ui.px(12), Ui.px(24), Ui.px(12));
        chipAtualiza.setBackgroundDrawable(Ui.caixa(Ui.VERMELHO, 40));
        chipAtualiza.setVisibility(View.GONE);
        FrameLayout.LayoutParams lca = new FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT | Gravity.BOTTOM);
        lca.rightMargin = Ui.px(72);
        lca.bottomMargin = Ui.px(52);
        raiz.addView(chipAtualiza, lca);
    }

    private static FrameLayout.LayoutParams pos(int x, int y, int w, int h) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(w, h, Gravity.LEFT | Gravity.TOP);
        l.leftMargin = x;
        l.topMargin = y;
        return l;
    }

    private LinearLayout.LayoutParams iconeTopo() {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Ui.px(64), Ui.px(64));
        l.leftMargin = Ui.px(14);
        return l;
    }

    /** Botão redondo da barra de cima (engrenagem, perfil). */
    private View topoIcone(String tipo, final Runnable acao) {
        final FrameLayout q = new FrameLayout(this);
        q.setId(View.generateViewId());
        q.setFocusable(true);
        q.setClickable(true);
        q.setBackgroundDrawable(Ui.focavel(Ui.SUPERFICIE_2, 999));
        IconeView ic = new IconeView(this, tipo);
        int s = Ui.px(38);
        q.addView(ic, new FrameLayout.LayoutParams(s, s, Gravity.CENTER));
        q.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean tem) {
                q.animate().scaleX(tem ? 1.12f : 1f).scaleY(tem ? 1.12f : 1f).setDuration(150).start();
            }
        });
        q.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (!estado().optBoolean("bloqueada")) acao.run(); }
        });
        return q;
    }

    private String assinaturaCartoes = "";

    private void montarCartoes() {
        StringBuilder sb = new StringBuilder();
        sb.append(versaoDe(YOUTUBE)).append(versaoDe(ZARKPLAY)).append(versaoDe(UNITV));
        for (String p : YOUTUBE) if (Box.instalado(this, p)) sb.append(p).append(',');
        for (String p : ZARKPLAY) if (Box.instalado(this, p)) sb.append(p).append(',');
        for (String p : UNITV) if (Box.instalado(this, p)) sb.append(p).append(',');
        java.util.List<String> fixados = fixados();
        sb.append('|');
        for (String p : fixados) sb.append(p).append(',');
        org.json.JSONArray iniA = estado().optJSONArray("iniciais");
        if (iniA != null) for (int i = 0; i < iniA.length(); i++) {
            org.json.JSONObject x = iniA.optJSONObject(i);
            if (x != null && Box.instalado(this, x.optString("pacote"))) sb.append(x.optString("pacote")).append(';');
        }
        String nova = sb.toString();
        if (fileira.getChildCount() > 0 && nova.equals(assinaturaCartoes)) return;
        assinaturaCartoes = nova;
        int focado = -1;
        for (int i = 0; i < fileira.getChildCount(); i++) if (fileira.getChildAt(i).hasFocus()) focado = i;
        fileira.removeAllViews();
        // Ordem pedida: ZarkPlay, UniTV, YouTube, [outros do painel], [fixados], Lojinha, Adicionar, Todos os apps
        cartao("ZarkPlay", "zarkplay", ZARKPLAY, Ui.VERMELHO);
        cartao("UniTV", "unitv", UNITV, Ui.SUPERFICIE_3);
        boolean temYoutube = false;
        for (String p : YOUTUBE) if (Box.instalado(this, p)) { temYoutube = true; break; }
        if (temYoutube) cartao("YouTube", "youtube", YOUTUBE, 0xFFCC0000);
        // Outros apps que toda box tem (do painel) com ícone próprio
        org.json.JSONArray ini = estado().optJSONArray("iniciais");
        java.util.Set<String> jaTem = new java.util.HashSet<>(fixados);
        if (ini != null) {
            for (int i = 0; i < ini.length(); i++) {
                org.json.JSONObject a = ini.optJSONObject(i);
                if (a == null || !"outro".equals(a.optString("chave"))) continue;
                String p = a.optString("pacote");
                if (p.length() == 0 || jaTem.contains(p) || !Box.instalado(this, p)) continue;
                jaTem.add(p);
                cartao(a.optString("nome", p), "fixado:" + p, new String[]{p}, Ui.SUPERFICIE_2);
            }
        }
        // Apps que o cliente fixou com o "+"
        for (String p : fixados) {
            if (!Box.instalado(this, p)) continue;
            String nome = p;
            try { nome = String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(p, 0))); } catch (Exception ignored) {}
            cartao(nome, "fixado:" + p, new String[]{p}, Ui.SUPERFICIE_2);
        }
        cartao("Lojinha", "lojinha", null, Ui.SUPERFICIE_3);
        cartao("Adicionar", "mais", null, Ui.SUPERFICIE_1);
        cartao("Todos os apps", "todos", null, Ui.SUPERFICIE_2);
        int alvo = focado >= 0 ? Math.min(focado, fileira.getChildCount() - 1) : 0;
        fileira.getChildAt(alvo).requestFocus();
    }

    // ---------- apps fixados na tela inicial ----------

    static java.util.List<String> fixados(android.content.Context c) {
        java.util.List<String> l = new java.util.ArrayList<>();
        for (String p : Box.prefs(c).getString("fixados", "").split(",")) if (p.length() > 0 && !l.contains(p)) l.add(p);
        return l;
    }

    private java.util.List<String> fixados() { return fixados(this); }

    static void fixar(android.content.Context c, String pacote, boolean colocar) {
        java.util.List<String> l = fixados(c);
        l.remove(pacote);
        if (colocar) l.add(pacote);
        StringBuilder sb = new StringBuilder();
        for (String p : l) sb.append(p).append(',');
        Box.prefs(c).edit().putString("fixados", sb.toString()).apply();
    }

    private void perguntarTirar(final String pacote, String nome) {
        new android.app.AlertDialog.Builder(this)
                .setTitle(nome)
                .setMessage("Tirar este app da tela inicial? (ele continua instalado)")
                .setPositiveButton("Tirar", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        fixar(HomeActivity.this, pacote, false);
                        aplicarEstado();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void cartao(String nome, final String chave, final String[] pacotes, int cor) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setClipChildren(false);

        final FrameLayout quadro = new FrameLayout(this);
        quadro.setFocusable(true);
        quadro.setClickable(true);
        if (idTopo != -1) quadro.setNextFocusUpId(idTopo); // subir leva para a engrenagem/perfil
        // Todos os ícones no MESMO tamanho: tile quadrado arredondado uniforme (estilo ZarkTV).
        // Assim nenhum fica maior que o outro, mesmo que a arte do app tenha margem interna.
        quadro.setBackgroundDrawable(Ui.focavel(Ui.SUPERFICIE_2, 32));
        View icone = iconeDoCartao(chave, pacotes);
        int tam = Ui.px(120);
        quadro.addView(icone, new FrameLayout.LayoutParams(tam, tam, Gravity.CENTER));
        c.addView(quadro, new LinearLayout.LayoutParams(Ui.px(136), Ui.px(136)));

        final TextView rotulo = Ui.texto(this, nome, 22, Ui.CINZA, false);
        LinearLayout.LayoutParams lr = new LinearLayout.LayoutParams(-2, -2);
        lr.topMargin = Ui.px(12);
        c.addView(rotulo, lr);

        // (sem versão embaixo: só o nome do app; a versão aparece quando a pessoa abre o app)

        quadro.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean tem) {
                quadro.animate().scaleX(tem ? 1.18f : 1f).scaleY(tem ? 1.18f : 1f).setDuration(150).start();
                rotulo.setTextColor(tem ? Ui.BRANCO : Ui.CINZA);
            }
        });
        quadro.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { abrir(chave, pacotes); }
        });
        if (chave.startsWith("fixado:")) {
            final String nomeApp = nome;
            // segurar o OK do controle: tirar da tela inicial
            quadro.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    perguntarTirar(chave.substring(7), nomeApp);
                    return true;
                }
            });
        }

        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Ui.px(136), -2);
        l.rightMargin = Ui.px(40); // mais respiro entre os ícones (minimalista)
        fileira.addView(c, l);
    }

    /** Versão do app instalado (primeiro pacote que existir), ou null. */
    private String versaoDe(String[] pacotes) {
        if (pacotes == null) return null;
        for (String p : pacotes) {
            try {
                String v = getPackageManager().getPackageInfo(p, 0).versionName;
                if (v != null && v.length() > 0) return v;
            } catch (Exception ignored) {}
        }
        return null;
    }

    private boolean temIconeReal(String[] pacotes) {
        if (pacotes == null) return false;
        for (String p : pacotes) if (Ui.iconeDe(this, p) != null) return true;
        return false;
    }

    private View iconeDoCartao(String chave, String[] pacotes) {
        if (pacotes != null) {
            for (String p : pacotes) {
                Drawable d = Ui.iconeDe(this, p);
                if (d != null) {
                    ImageView iv = new ImageView(this);
                    iv.setImageDrawable(d);
                    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    return iv;
                }
            }
        }
        String tipo;
        switch (chave) {
            case "youtube": case "zarkplay": case "unitv": tipo = "play"; break;
            case "lojinha": tipo = "loja"; break;
            case "config": tipo = "config"; break;
            case "mais": tipo = "mais"; break;
            default: tipo = "todos";
        }
        return new IconeView(this, tipo);
    }

    private void abrir(String chave, String[] pacotes) {
        if (estado().optBoolean("bloqueada")) return;
        switch (chave) {
            case "lojinha":
                startActivity(new Intent(this, LojaActivity.class));
                return;
            case "todos":
                startActivity(new Intent(this, AppsActivity.class));
                return;
            case "mais":
                startActivity(new Intent(this, AppsActivity.class).putExtra("escolher", true));
                return;
            case "config":
                try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {}
                return;
        }
        if (pacotes != null) {
            for (String p : pacotes) if (Ui.abrirApp(this, p)) return;
        }
        // Ainda não tem: acha o app (nas listas do painel) e pergunta se quer instalar
        JSONObject app = acharApp(chave, pacotes);
        if (app != null) { confirmarInstalar(app); return; }
        startActivity(new Intent(this, LojaActivity.class));
    }

    /** Procura o app nas listas do painel (apps iniciais e lojinha), pela chave ou pelo pacote. */
    private JSONObject acharApp(String chave, String[] pacotes) {
        JSONObject e = estado();
        String[] listas = {"iniciais", "loja"};
        for (String nome : listas) {
            JSONArray l = e.optJSONArray(nome);
            if (l == null) continue;
            for (int i = 0; i < l.length(); i++) {
                JSONObject a = l.optJSONObject(i);
                if (a == null) continue;
                if (chave.equals(a.optString("chave"))) return a;
                if (pacotes != null) for (String p : pacotes) if (p.equals(a.optString("pacote"))) return a;
            }
        }
        return null;
    }

    private void confirmarInstalar(final JSONObject app) {
        final String nome = app.optString("nome", "este app");
        new android.app.AlertDialog.Builder(this)
                .setTitle("Instalar " + nome + "?")
                .setMessage(nome + " ainda não está instalado nesta box. Deseja instalar agora?")
                .setPositiveButton("Instalar agora", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        Toast.makeText(HomeActivity.this, "Instalando " + nome + "…", Toast.LENGTH_SHORT).show();
                        SincronizarService.instalarApp(HomeActivity.this, app.optString("url"), app.optString("sha256"), nome);
                    }
                })
                .setNegativeButton("Agora não", null)
                .show();
    }

    // ------------------------------------------------------------------ estado do painel

    private void aplicarEstado() {
        JSONObject e = estado();
        String cod = Box.codigo(this);
        String cli = Box.cliente(this);
        rodape.setText("Box " + cod + (cli != null && cli.length() > 0 && !"null".equals(cli) ? " · " + cli : "") + " · v" + BuildConfig.VERSION_NAME);

        banners = e.optJSONArray("banners");
        if (banners == null || banners.length() == 0) {
            banners = new JSONArray();
            try {
                banners.put(new JSONObject().put("selo", "✨ Bem-vindo").put("titulo", "Bem-vindo à ZarkTV").put("sub", "Filmes, séries e canais ao vivo — tudo em um só lugar.").put("grad", 0));
                banners.put(new JSONObject().put("selo", "🎬 Novidades").put("titulo", "Filmes e séries toda semana").put("sub", "Os maiores lançamentos chegando sempre pra você.").put("grad", 1));
                banners.put(new JSONObject().put("selo", "⚽ Ao vivo").put("titulo", "Bom jogo!").put("sub", "Futebol e esportes ao vivo, do seu jeito.").put("grad", 2));
            } catch (Exception ignored) {}
        }
        if (bannerAtual >= banners.length()) bannerAtual = 0;
        mostrarBanner();
        montarCartoes();

        // Vencimento
        int dias = e.optInt("vence_em_dias", 999);
        if (dias >= 0 && dias <= 5) {
            chip.setText(dias == 0 ? "Seu acesso vence hoje · renove agora ou fale com seu revendedor"
                    : "Seu acesso vence em " + dias + (dias == 1 ? " dia" : " dias") + " · renove agora ou fale com seu revendedor");
            piscarChip();
        }

        // Telas por cima: bloqueio > aviso > atualização pendente
        // (a tela de login NÃO aparece sozinha: cliente de UniTV não tem login do ZarkTV.
        //  A box é ligada ao cliente pelo painel, ou pela opção "Entrar" nas configurações.)
        if (e.optBoolean("bloqueada")) { mostrarBloqueio(e); return; }
        if (telaPorCima != null && "bloqueio".equals(telaPorCima.getTag())) fecharPorCima();
        JSONObject aviso = e.optJSONObject("aviso");
        if (aviso != null && telaPorCima == null && !aviso.optString("id").equals(avisoVisto)) { mostrarAviso(aviso); return; }
        if (telaPorCima == null && Box.prefs(this).getString("pendente", null) != null) { mostrarAtualizacaoDisponivel(); return; }
        // Primeira vez numa box com root que ainda não é controle total: oferece a otimização.
        if (telaPorCima == null && !e.optBoolean("controle_total") && Controle.silencioso(this)
                && !Box.prefs(this).getBoolean("perguntou_otimizar", false)) {
            mostrarMelhoria();
        }
    }

    /** Pergunta na 1ª vez se quer otimizar (limpar junk, travar como padrão, ficar mais rápido). */
    private void mostrarMelhoria() {
        Box.prefs(this).edit().putBoolean("perguntou_otimizar", true).apply();
        new android.app.AlertDialog.Builder(this)
                .setTitle("Melhoria do sistema disponível")
                .setMessage("A box fica mais leve, mas muda para o modo gerenciado:\n\n"
                        + "• os outros aplicativos instalados são removidos;\n"
                        + "• você não consegue instalar aplicativos por conta própria;\n"
                        + "• para voltar ao modo livre, é preciso falar com o suporte.\n\n"
                        + "Deseja mudar agora?")
                .setPositiveButton("Sim, melhorar", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        Toast.makeText(HomeActivity.this, "Otimizando sua box…", Toast.LENGTH_LONG).show();
                        SincronizarService.otimizar(HomeActivity.this);
                    }
                })
                .setNegativeButton("Agora não", null)
                .show();
    }

    private void mostrarBanner() {
        JSONObject b = banners.optJSONObject(bannerAtual);
        if (b == null) return;
        bannerSelo.setText(b.optString("selo"));
        bannerSelo.setVisibility(b.optString("selo").length() > 0 ? View.VISIBLE : View.GONE);
        bannerTitulo.setText(b.optString("titulo"));
        bannerSub.setText(b.optString("sub"));
        // arte pronta (só imagem): tira o escurecido
        bannerSombra.setVisibility(b.optString("titulo").length() > 0 || b.optString("imagem").length() == 0 ? View.VISIBLE : View.GONE);
        String link = b.optString("link");
        android.graphics.Bitmap qr = link.length() > 0 ? Ui.qr(link, Ui.px(220)) : null;
        if (qr != null) {
            bannerQr.setImageBitmap(qr);
            String tx = b.optString("link_texto");
            bannerQrTexto.setText(tx);
            bannerQrTexto.setVisibility(tx.length() > 0 ? View.VISIBLE : View.GONE);
            bannerQrCaixa.setVisibility(View.VISIBLE);
        } else {
            bannerQrCaixa.setVisibility(View.GONE);
        }
        String img = b.optString("imagem");
        bannerImg.setImageBitmap(null);
        // fundo bonito em degradê quando não tem imagem (boas-vindas)
        if (img.length() == 0 && b.has("grad")) {
            bannerBox.setBackgroundDrawable(gradBanner(b.optInt("grad")));
        } else {
            bannerBox.setBackgroundColor(Ui.FUNDO);
        }
        if (img.length() > 0) Ui.imagem(this, img, bannerImg, Ui.px(1920));
        bolinhas.removeAllViews();
        if (banners.length() > 1) {
            for (int i = 0; i < banners.length(); i++) {
                View d = new View(this);
                d.setBackgroundDrawable(Ui.caixa(i == bannerAtual ? Ui.BRANCO : Ui.SUPERFICIE_3, 10));
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(Ui.px(i == bannerAtual ? 36 : 10), Ui.px(10));
                l.rightMargin = Ui.px(12);
                bolinhas.addView(d, l);
            }
        }
        animarBanner(img.length() > 0);
    }

    /** Box fraca? (MXQ de 1 GB, poucos núcleos) — aí desligamos animação para deixar fluido. */
    private boolean detectarBoxFraca() {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            long totalMb = mi.totalMem / (1024L * 1024L); // API 16+
            int nucleos = Runtime.getRuntime().availableProcessors();
            return totalMb <= 1300 || nucleos <= 2; // 1 GB ou 1-2 núcleos = fraca
        } catch (Exception e) { return false; }
    }

    /** Dá vida ao anúncio: textos entram subindo com fade; a arte de fundo ganha um leve zoom contínuo. */
    private void animarBanner(boolean temImagem) {
        if (boxFraca) {
            // Box lenta: nada de animação. Tudo direto, no lugar, pra rodar liso.
            if (zoomFundo != null) { zoomFundo.cancel(); zoomFundo = null; }
            if (textosBanner != null) { textosBanner.setAlpha(1f); textosBanner.setTranslationY(0f); }
            if (bannerImg != null) { bannerImg.setScaleX(1f); bannerImg.setScaleY(1f); bannerImg.setAlpha(1f); }
            return;
        }
        if (textosBanner != null) {
            textosBanner.setAlpha(0f);
            textosBanner.setTranslationY(Ui.px(46));
            textosBanner.animate().alpha(1f).translationY(0f).setDuration(650).start();
        }
        if (zoomFundo != null) { zoomFundo.cancel(); zoomFundo = null; }
        if (bannerImg == null) return;
        bannerImg.setScaleX(1f);
        bannerImg.setScaleY(1f);
        if (!temImagem) return;
        // fade na troca da arte
        bannerImg.setAlpha(0f);
        bannerImg.animate().alpha(1f).setDuration(600).start();
        // zoom lento 1.0 -> 1.08 e volta, pra sempre (leve no compositor, ok pra box de 1 GB)
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofPropertyValuesHolder(
                bannerImg,
                android.animation.PropertyValuesHolder.ofFloat("scaleX", 1f, 1.08f),
                android.animation.PropertyValuesHolder.ofFloat("scaleY", 1f, 1.08f));
        a.setDuration(18000);
        a.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        a.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        a.start();
        zoomFundo = a;
    }

    /** Fundo em degradê para os banners de boas-vindas (leve, sem imagem). */
    private GradientDrawable gradBanner(int i) {
        int[][] cores = {
                {0xFF2A0A0C, 0xFF7A1419}, // vermelho ZarkTV
                {0xFF0A1430, 0xFF1C3A7A}, // azul
                {0xFF0A2A14, 0xFF1C7A3A}, // verde (jogo)
        };
        int[] c = cores[((i % cores.length) + cores.length) % cores.length];
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, c);
        g.setCornerRadius(0); // anúncio ocupa a tela toda
        return g;
    }

    private final java.util.TimeZone FUSO_BR = java.util.TimeZone.getTimeZone("America/Sao_Paulo");

    private int segundos = 0;
    private final Runnable tique = new Runnable() {
        @Override public void run() {
            // hora certa do Brasil: relógio da box + diferença que veio do servidor, no fuso de Brasília
            long offset = Box.prefs(HomeActivity.this).getLong("rel_offset", 0);
            Date agora = new Date(System.currentTimeMillis() + offset);
            Locale br = new Locale("pt", "BR");
            SimpleDateFormat fh = new SimpleDateFormat("HH:mm", br);
            SimpleDateFormat fd = new SimpleDateFormat("EEE, d MMM", br);
            fh.setTimeZone(FUSO_BR);
            fd.setTimeZone(FUSO_BR);
            hora.setText(fh.format(agora));
            data.setText(fd.format(agora).replace(".", ""));
            segundos++;
            if (segundos % 8 == 0 && banners.length() > 1 && telaPorCima == null) {
                bannerAtual = (bannerAtual + 1) % banners.length();
                mostrarBanner(); // entra com animação (textos sobem/fade, arte com zoom)
            }
            if (segundos % 15 == 0) atualizarRede();
            // progresso discreto da atualização no canto
            if (chipAtualiza != null) {
                String tt = SincronizarService.trabalhoTexto;
                int tp = SincronizarService.trabalhoPorcento;
                if (tt != null) {
                    chipAtualiza.setText(tp >= 0 && tp < 100 ? tt + " · " + tp + "%" : tt + " · instalando…");
                    chipAtualiza.setVisibility(View.VISIBLE);
                } else if (chipAtualiza.getVisibility() == View.VISIBLE) {
                    chipAtualiza.setVisibility(View.GONE);
                }
            }
            relogio.postDelayed(this, 1000);
        }
    };

    private void atualizarRede() {
        String t = Box.redeTipo(this);
        int nivel = "wifi".equals(t) ? Box.sinalWifi(this) : 4;
        sinal.mostrar(t, "wifi".equals(t) ? Math.max(1, nivel) : 4);
        if (avisoNet == null) return;
        if ("sem".equals(t)) {
            avisoNet.setText("Sem internet · verifique sua conexão");
            avisoNet.setVisibility(View.VISIBLE);
        } else if ("wifi".equals(t) && nivel <= 1) {
            avisoNet.setText("Internet fraca · o vídeo pode travar");
            avisoNet.setVisibility(View.VISIBLE);
        } else {
            avisoNet.setVisibility(View.GONE);
        }
    }

    private void piscarChip() {
        chip.setVisibility(View.VISIBLE);
        chip.removeCallbacks(esconderChip);
        chip.postDelayed(esconderChip, 8000);
    }

    private final Runnable esconderChip = new Runnable() {
        @Override public void run() { chip.setVisibility(View.GONE); }
    };

    // ------------------------------------------------------------------ telas por cima

    private FrameLayout novaPorCima(String tag) {
        fecharPorCima();
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(Ui.FUNDO);
        f.setClickable(true);
        f.setTag(tag);
        raiz.addView(f, new FrameLayout.LayoutParams(-1, -1));
        telaPorCima = f;
        fileira.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        return f;
    }

    private void fecharPorCima() {
        if (telaPorCima != null) {
            raiz.removeView(telaPorCima);
            telaPorCima = null;
            fileira.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            if (fileira.getChildCount() > 1) ((ViewGroup) fileira.getChildAt(1)).getChildAt(0).requestFocus();
        }
    }

    private void mostrarBloqueio(JSONObject e) {
        if (telaPorCima != null && "bloqueio".equals(telaPorCima.getTag())) return;
        FrameLayout f = novaPorCima("bloqueio");
        LinearLayout linha = new LinearLayout(this);
        linha.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.texto(this, "ACESSO BLOQUEADO", 24, Ui.VERMELHO, true));
        TextView t = Ui.texto(this, "Seu acesso está vencido", 60, Ui.BRANCO, true);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-2, -2);
        lt.topMargin = Ui.px(28);
        col.addView(t, lt);
        TextView s = Ui.texto(this, "Renove pelo Pix ou fale com o suporte.", 30, Ui.CINZA, false);
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-2, -2);
        ls.topMargin = Ui.px(18);
        col.addView(s, ls);
        TextView w = Ui.texto(this, "WhatsApp suporte: " + e.optString("suporte", "(85) 8789-0473"), 32, Ui.BRANCO, true);
        LinearLayout.LayoutParams lw = new LinearLayout.LayoutParams(-2, -2);
        lw.topMargin = Ui.px(48);
        col.addView(w, lw);
        TextView cod = Ui.texto(this, "Box " + Box.codigo(this), 20, Ui.CINZA_FRACO, false);
        LinearLayout.LayoutParams lcod = new LinearLayout.LayoutParams(-2, -2);
        lcod.topMargin = Ui.px(30);
        col.addView(cod, lcod);
        linha.addView(col);
        String link = e.optString("checkout_url");
        if (link.length() > 0) {
            LinearLayout q = new LinearLayout(this);
            q.setOrientation(LinearLayout.VERTICAL);
            q.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView iv = new ImageView(this);
            Bitmap bmp = Ui.qr(link, Ui.px(340));
            if (bmp != null) iv.setImageBitmap(bmp);
            iv.setPadding(Ui.px(24), Ui.px(24), Ui.px(24), Ui.px(24));
            iv.setBackgroundDrawable(Ui.caixa(Ui.BRANCO, 24));
            q.addView(iv, new LinearLayout.LayoutParams(Ui.px(388), Ui.px(388)));
            TextView qt = Ui.texto(this, "Aponte a câmera para pagar com Pix", 24, Ui.CINZA, false);
            LinearLayout.LayoutParams lq = new LinearLayout.LayoutParams(-2, -2);
            lq.topMargin = Ui.px(20);
            q.addView(qt, lq);
            LinearLayout.LayoutParams lql = new LinearLayout.LayoutParams(-2, -2);
            lql.leftMargin = Ui.px(120);
            linha.addView(q, lql);
        }
        f.addView(linha, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        // botão escondido para conferir de novo depois que pagar
        TextView conferir = Ui.botao(this, "Já paguei, conferir", false);
        FrameLayout.LayoutParams lc = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lc.bottomMargin = Ui.px(70);
        f.addView(conferir, lc);
        conferir.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Toast.makeText(HomeActivity.this, "Conferindo…", Toast.LENGTH_SHORT).show();
                SincronizarService.agora(HomeActivity.this);
            }
        });
        conferir.requestFocus();
    }

    private void mostrarAviso(final JSONObject a) {
        FrameLayout f = novaPorCima("aviso");
        LinearLayout linha = new LinearLayout(this);
        String img = a.optString("imagem");
        if (img.length() > 0) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Ui.imagem(this, img, iv, Ui.px(960));
            linha.addView(iv, new LinearLayout.LayoutParams(Ui.px(960), -1));
        }
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.setPadding(Ui.px(100), 0, Ui.px(100), 0);
        col.addView(Ui.texto(this, "AVISO", 22, Ui.VERMELHO, true));
        TextView t = Ui.texto(this, a.optString("titulo"), 58, Ui.BRANCO, true);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-2, -2);
        lt.topMargin = Ui.px(18);
        col.addView(t, lt);
        TextView s = Ui.texto(this, a.optString("texto"), 30, Ui.CINZA, false);
        s.setLineSpacing(0, 1.3f);
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(-2, -2);
        ls.topMargin = Ui.px(26);
        col.addView(s, ls);
        TextView ok = Ui.botao(this, "OK, entendi", true);
        LinearLayout.LayoutParams lo = new LinearLayout.LayoutParams(-2, -2);
        lo.topMargin = Ui.px(50);
        col.addView(ok, lo);
        linha.addView(col, new LinearLayout.LayoutParams(0, -1, 1));
        f.addView(linha, new FrameLayout.LayoutParams(-1, -1));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                avisoVisto = a.optString("id");
                Box.prefs(HomeActivity.this).edit().putString("aviso_visto", avisoVisto).apply();
                fecharPorCima();
                aplicarEstado();
            }
        });
        ok.requestFocus();
    }

    private void mostrarAtualizacaoDisponivel() {
        String nome = "nova versão";
        try { nome = new JSONObject(Box.prefs(this).getString("pendente", "{}")).optString("nome", nome); } catch (Exception ignored) {}
        FrameLayout f = novaPorCima("atualizacao");
        f.setBackgroundColor(0xE60A0A0C); // escurece a tela, foco total no card
        LinearLayout caixa = new LinearLayout(this);
        caixa.setOrientation(LinearLayout.VERTICAL);
        caixa.setGravity(Gravity.CENTER_HORIZONTAL);
        caixa.setPadding(Ui.px(84), Ui.px(76), Ui.px(84), Ui.px(68));
        caixa.setBackgroundDrawable(Ui.caixa(Ui.SUPERFICIE_1, 44));
        // título enxuto e centralizado
        TextView tit = Ui.texto(this, "Atualização disponível", 36, Ui.BRANCO, true);
        tit.setGravity(Gravity.CENTER_HORIZONTAL);
        caixa.addView(tit);
        TextView s = Ui.texto(this, nome + " traz melhorias e correções.", 24, Ui.CINZA, false);
        s.setGravity(Gravity.CENTER_HORIZONTAL);
        s.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(Ui.px(560), -2);
        ls.topMargin = Ui.px(18);
        caixa.addView(s, ls);
        LinearLayout bts = new LinearLayout(this);
        bts.setGravity(Gravity.CENTER);
        TextView sim = Ui.botao(this, "Atualizar agora", true);
        TextView depois = Ui.botao(this, "Depois", false);
        bts.addView(sim);
        LinearLayout.LayoutParams ld = new LinearLayout.LayoutParams(-2, -2);
        ld.leftMargin = Ui.px(20);
        bts.addView(depois, ld);
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-2, -2);
        lb.topMargin = Ui.px(52);
        caixa.addView(bts, lb);
        f.addView(caixa, new FrameLayout.LayoutParams(Ui.px(760), -2, Gravity.CENTER));
        sim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                fecharPorCima();
                SincronizarService.instalarPendente(HomeActivity.this);
            }
        });
        depois.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { fecharPorCima(); }
        });
        sim.requestFocus();
    }
}
