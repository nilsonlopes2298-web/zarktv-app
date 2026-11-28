package cfd.zarktvqx.launcher;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** "Instalando atualização · Não desligue a box". Sem botão de cancelar. */
public class AtualizandoActivity extends Activity {
    private final Handler h = new Handler();
    private TextView texto, pc;
    private View barra;
    private int semTrabalho = 0;
    private boolean pulso = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.iniciar(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setBackgroundColor(Ui.FUNDO);
        col.addView(Ui.marca(this, 72));
        texto = Ui.texto(this, "Instalando", 40, Ui.BRANCO, true);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-2, -2);
        lt.topMargin = Ui.px(72);
        col.addView(texto, lt);
        // Barra fina e arredondada: trilho cinza translúcido + preenchimento vermelho
        FrameLayout trilho = new FrameLayout(this);
        trilho.setBackgroundDrawable(Ui.caixa(0x1AFFFFFF, 999));
        barra = new View(this);
        barra.setBackgroundDrawable(Ui.caixa(Ui.VERMELHO, 999));
        trilho.addView(barra, new FrameLayout.LayoutParams(0, -1));
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(Ui.px(680), Ui.px(8));
        lb.topMargin = Ui.px(44);
        col.addView(trilho, lb);
        pc = Ui.texto(this, "", 24, Ui.CINZA, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.px(22);
        col.addView(pc, lp);
        TextView aviso = Ui.texto(this, "Mantenha a box ligada", 22, Ui.CINZA_FRACO, false);
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(-2, -2);
        la.topMargin = Ui.px(72);
        col.addView(aviso, la);
        setContentView(col);
    }

    @Override
    protected void onResume() {
        super.onResume();
        h.post(passo);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(passo);
    }

    private final Runnable passo = new Runnable() {
        @Override public void run() {
            String t = SincronizarService.trabalhoTexto;
            int p = SincronizarService.trabalhoPorcento;
            if (t == null) {
                if (++semTrabalho > 4) { finish(); return; }
            } else {
                semTrabalho = 0;
                texto.setText(t);
            }
            if (p >= 0 && p < 100) {
                pc.setText("Baixando " + p + "%");
                FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) barra.getLayoutParams();
                l.width = Ui.px(680) * p / 100;
                barra.setLayoutParams(l);
            } else if (p >= 100) {
                // baixou: agora instala (esse passo não tem %, então mostra "aguarde" pulsando)
                pc.setText("Instalando, aguarde uns segundos…");
                FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) barra.getLayoutParams();
                l.width = Ui.px(680);
                barra.setLayoutParams(l);
                pulso = !pulso;
                barra.setAlpha(pulso ? 1f : 0.4f);
            }
            h.postDelayed(this, 400);
        }
    };

    @Override
    public void onBackPressed() { /* não deixa sair no meio */ }
}
