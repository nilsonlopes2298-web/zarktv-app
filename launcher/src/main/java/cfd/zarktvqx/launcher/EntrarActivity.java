package cfd.zarktvqx.launcher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

/** Perfil / Minha conta: status do plano, pagar/renovar, suporte, limpar e atualizar. */
public class EntrarActivity extends Activity {
    private EditText usuario, senha;
    private TextView msg, entrar;
    private FrameLayout raiz;
    private View porCima;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.iniciar(this);
        raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Ui.FUNDO);
        setContentView(raiz);
        montar();
    }

    private JSONObject estado() { return SincronizarService.estado(this); }

    private void montar() {
        raiz.removeAllViews();
        porCima = null;
        JSONObject e = estado();
        String cliente = e.optString("cliente");
        boolean vinculada = cliente.length() > 0 && !"null".equals(cliente);
        int dias = e.optInt("vence_em_dias", -1);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(Ui.px(80), Ui.px(64), Ui.px(80), Ui.px(64));

        col.addView(Ui.marca(this, 64));
        TextView titulo = Ui.texto(this, "Minha conta", 40, Ui.BRANCO, true);
        LinearLayout.LayoutParams lti = new LinearLayout.LayoutParams(-2, -2);
        lti.topMargin = Ui.px(22);
        col.addView(titulo, lti);

        String statusTxt;
        if (vinculada) {
            if (dias < 0) statusTxt = "Conta " + cliente;
            else if (dias == 0) statusTxt = cliente + " · seu acesso vence hoje";
            else statusTxt = cliente + " · ativo, vence em " + dias + (dias == 1 ? " dia" : " dias");
        } else {
            statusTxt = "Entre com sua conta ZarkTV para ver seu plano e renovar.";
        }
        TextView status = Ui.texto(this, statusTxt, 26, dias == 0 ? Ui.VERMELHO : Ui.CINZA, false);
        LinearLayout.LayoutParams lst = new LinearLayout.LayoutParams(-2, -2);
        lst.topMargin = Ui.px(14);
        col.addView(status, lst);

        // Botões do hub: 2 por linha
        int bw = Ui.px(440);
        LinearLayout l1 = new LinearLayout(this);
        TextView pagar = botao("Pagar / Renovar", bw, true);
        TextView suporte = botao("Suporte", bw, false);
        l1.addView(pagar);
        l1.addView(espaco());
        l1.addView(suporte);
        LinearLayout.LayoutParams ll1 = new LinearLayout.LayoutParams(-2, -2);
        ll1.topMargin = Ui.px(44);
        col.addView(l1, ll1);

        LinearLayout l2 = new LinearLayout(this);
        TextView limpar = botao("Limpar e otimizar", bw, false);
        TextView atualizar = botao("Atualizar ZarkTV", bw, false);
        l2.addView(limpar);
        l2.addView(espaco());
        l2.addView(atualizar);
        LinearLayout.LayoutParams ll2 = new LinearLayout.LayoutParams(-2, -2);
        ll2.topMargin = Ui.px(20);
        col.addView(l2, ll2);

        LinearLayout l3 = new LinearLayout(this);
        TextView pedir = botao("Pedir pra instalar um app", bw, false);
        l3.addView(pedir);
        LinearLayout.LayoutParams ll3 = new LinearLayout.LayoutParams(-2, -2);
        ll3.topMargin = Ui.px(20);
        col.addView(l3, ll3);

        pedir.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Toast.makeText(EntrarActivity.this, "Enviando pedido…", Toast.LENGTH_SHORT).show();
                SincronizarService.pedirApp(EntrarActivity.this, new Runnable() {
                    @Override public void run() {
                        Toast.makeText(EntrarActivity.this, "Pedido enviado! Assim que o ZarkTV liberar, você poderá instalar o app.", Toast.LENGTH_LONG).show();
                    }
                });
            }
        });

        pagar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { mostrarPagar(); }
        });
        suporte.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Toast.makeText(EntrarActivity.this, "Pedindo suporte…", Toast.LENGTH_SHORT).show();
                SincronizarService.suporte(EntrarActivity.this, new Runnable() {
                    @Override public void run() {
                        String w = estado().optString("suporte", "");
                        Toast.makeText(EntrarActivity.this, "Suporte acionado! Já avisamos o ZarkTV" + (w.length() > 0 ? " · WhatsApp " + w : "") + ".", Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
        limpar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Toast.makeText(EntrarActivity.this, "Otimizando sua box…", Toast.LENGTH_LONG).show();
                SincronizarService.otimizar(EntrarActivity.this);
                finish();
            }
        });
        atualizar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Toast.makeText(EntrarActivity.this, "Procurando atualização…", Toast.LENGTH_SHORT).show();
                SincronizarService.buscarAtualizacaoLauncher(EntrarActivity.this, new Runnable() {
                    @Override public void run() { Toast.makeText(EntrarActivity.this, "O ZarkTV já está na versão mais nova.", Toast.LENGTH_LONG).show(); }
                });
                finish();
            }
        });

        // Entrar na conta (aparece quando ainda não está vinculada)
        if (!vinculada) {
            TextView sub = Ui.texto(this, "Entrar na sua conta (mesmo usuário e senha do app ZarkTV)", 22, Ui.CINZA_FRACO, false);
            LinearLayout.LayoutParams lsub = new LinearLayout.LayoutParams(-2, -2);
            lsub.topMargin = Ui.px(44);
            col.addView(sub, lsub);
            usuario = campo("Usuário", false);
            senha = campo("Senha", true);
            LinearLayout.LayoutParams lc = new LinearLayout.LayoutParams(Ui.px(760), Ui.px(84));
            lc.topMargin = Ui.px(20);
            col.addView(usuario, lc);
            LinearLayout.LayoutParams lc2 = new LinearLayout.LayoutParams(Ui.px(760), Ui.px(84));
            lc2.topMargin = Ui.px(16);
            col.addView(senha, lc2);
            msg = Ui.texto(this, "", 22, Ui.VERMELHO, false);
            LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(-2, -2);
            lm.topMargin = Ui.px(14);
            col.addView(msg, lm);
            entrar = botao("Entrar", Ui.px(320), true);
            LinearLayout.LayoutParams len = new LinearLayout.LayoutParams(-2, -2);
            len.topMargin = Ui.px(18);
            col.addView(entrar, len);
            entrar.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { enviar(); }
            });
        }

        TextView cod = Ui.texto(this, "Box " + Box.codigo(this) + " · v" + BuildConfig.VERSION_NAME, 17, Ui.CINZA_FRACO, false);
        LinearLayout.LayoutParams lcod = new LinearLayout.LayoutParams(-2, -2);
        lcod.topMargin = Ui.px(40);
        col.addView(cod, lcod);

        android.widget.ScrollView rolar = new android.widget.ScrollView(this);
        rolar.addView(col);
        raiz.addView(rolar, new FrameLayout.LayoutParams(-1, -1));
        pagar.requestFocus();
    }

    private View espaco() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(Ui.px(24), 1));
        return v;
    }

    private TextView botao(String txt, int largura, boolean principal) {
        TextView b = Ui.botao(this, txt, principal);
        b.setLayoutParams(new LinearLayout.LayoutParams(largura, -2));
        return b;
    }

    /** Tela por cima com o QR do checkout (o MESMO checkout do painel). */
    private void mostrarPagar() {
        String link = estado().optString("checkout_url");
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0xF20B0B0D);
        f.setClickable(true);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(Ui.texto(this, "Pagar / Renovar", 40, Ui.BRANCO, true));
        if (link.length() > 0) {
            ImageView iv = new ImageView(this);
            Bitmap qr = Ui.qr(link, Ui.px(360));
            if (qr != null) iv.setImageBitmap(qr);
            iv.setPadding(Ui.px(24), Ui.px(24), Ui.px(24), Ui.px(24));
            iv.setBackgroundDrawable(Ui.caixa(Ui.BRANCO, 24));
            LinearLayout.LayoutParams lq = new LinearLayout.LayoutParams(Ui.px(408), Ui.px(408));
            lq.topMargin = Ui.px(36);
            c.addView(iv, lq);
            TextView t = Ui.texto(this, "Aponte a câmera do celular para pagar com Pix", 26, Ui.CINZA, false);
            LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-2, -2);
            lt.topMargin = Ui.px(28);
            c.addView(t, lt);
        } else {
            TextView t = Ui.texto(this, "Fale com o seu revendedor para renovar.", 28, Ui.CINZA, false);
            LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-2, -2);
            lt.topMargin = Ui.px(36);
            c.addView(t, lt);
        }
        TextView voltar = botao("Conferir pagamento", Ui.px(420), true);
        LinearLayout.LayoutParams lv = new LinearLayout.LayoutParams(-2, -2);
        lv.topMargin = Ui.px(40);
        c.addView(voltar, lv);
        f.addView(c, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        raiz.addView(f, new FrameLayout.LayoutParams(-1, -1));
        porCima = f;
        voltar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                SincronizarService.agora(EntrarActivity.this);
                fecharPorCima();
            }
        });
        voltar.requestFocus();
    }

    private void fecharPorCima() {
        if (porCima != null) { raiz.removeView(porCima); porCima = null; }
    }

    @Override
    public void onBackPressed() {
        if (porCima != null) fecharPorCima(); else super.onBackPressed();
    }

    private EditText campo(String dica, boolean secreto) {
        EditText e = new EditText(this);
        e.setHint(dica);
        e.setHintTextColor(Ui.CINZA_FRACO);
        e.setTextColor(Ui.BRANCO);
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(30));
        e.setSingleLine(true);
        e.setPadding(Ui.px(28), 0, Ui.px(28), 0);
        e.setBackgroundDrawable(Ui.focavel(Ui.SUPERFICIE_1, 20));
        e.setInputType(secreto ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setImeOptions(secreto ? EditorInfo.IME_ACTION_DONE : EditorInfo.IME_ACTION_NEXT);
        return e;
    }

    private void enviar() {
        final String u = usuario.getText().toString().trim();
        final String s = senha.getText().toString();
        if (u.length() == 0 || s.length() == 0) { msg.setText("Preencha usuário e senha."); return; }
        msg.setTextColor(Ui.CINZA);
        msg.setText("Conferindo…");
        entrar.setEnabled(false);
        new Thread(new Runnable() {
            @Override public void run() {
                String erro;
                try {
                    Rede.preparar(EntrarActivity.this);
                    if (Box.token(EntrarActivity.this) == null) SincronizarService.sincronizar(EntrarActivity.this);
                    JSONObject j = new JSONObject();
                    j.put("token", Box.token(EntrarActivity.this));
                    j.put("usuario", u);
                    j.put("senha", s);
                    JSONObject r = Rede.post("/vincular", j);
                    erro = r.optBoolean("ok") ? null : r.optString("erro", "Não deu certo. Confira usuário e senha.");
                } catch (Exception e) {
                    erro = "Sem conexão com o painel. Confira a internet.";
                }
                final String fim = erro;
                Ui.rodarNaTela(new Runnable() {
                    @Override public void run() {
                        if (entrar != null) entrar.setEnabled(true);
                        if (fim == null) {
                            SincronizarService.agora(EntrarActivity.this);
                            montar(); // vira o hub com o status da conta
                        } else {
                            msg.setTextColor(Ui.VERMELHO);
                            msg.setText(fim);
                        }
                    }
                });
            }
        }).start();
    }
}
