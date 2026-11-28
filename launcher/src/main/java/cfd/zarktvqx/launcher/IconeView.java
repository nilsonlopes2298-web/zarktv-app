package cfd.zarktvqx.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Ícones simples desenhados na mão (funcionam em qualquer Android, sem fonte especial). */
public class IconeView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path caminho = new Path();
    private final String tipo;

    public IconeView(Context c, String tipo) {
        super(c);
        this.tipo = tipo;
        p.setColor(Ui.BRANCO);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), m = Math.min(w, h);
        float cx = w / 2, cy = h / 2;
        p.setStrokeWidth(m * 0.08f);
        p.setStrokeCap(Paint.Cap.ROUND);
        switch (tipo) {
            case "play": {
                p.setStyle(Paint.Style.FILL);
                caminho.reset();
                caminho.moveTo(cx - m * 0.22f, cy - m * 0.3f);
                caminho.lineTo(cx + m * 0.32f, cy);
                caminho.lineTo(cx - m * 0.22f, cy + m * 0.3f);
                caminho.close();
                c.drawPath(caminho, p);
                break;
            }
            case "loja": {
                // sacola de loja de apps: corpo vermelho + alças brancas
                p.setStyle(Paint.Style.FILL);
                p.setColor(Ui.VERMELHO);
                r.set(cx - m * 0.32f, cy - m * 0.1f, cx + m * 0.32f, cy + m * 0.42f);
                c.drawRoundRect(r, m * 0.1f, m * 0.1f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(m * 0.08f);
                p.setColor(Ui.BRANCO);
                r.set(cx - m * 0.18f, cy - m * 0.34f, cx + m * 0.18f, cy + m * 0.1f);
                c.drawArc(r, 180, 180, false, p); // alça
                // "sorriso" branco da sacola
                r.set(cx - m * 0.14f, cy - m * 0.02f, cx + m * 0.14f, cy + m * 0.22f);
                c.drawArc(r, 20, 140, false, p);
                p.setColor(Ui.BRANCO);
                break;
            }
            case "perfil": {
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy - m * 0.16f, m * 0.17f, p); // cabeça
                r.set(cx - m * 0.28f, cy + m * 0.05f, cx + m * 0.28f, cy + m * 0.5f); // ombros
                c.drawArc(r, 180, 180, true, p);
                break;
            }
            case "config": {
                p.setStyle(Paint.Style.STROKE);
                c.drawCircle(cx, cy, m * 0.24f, p);
                c.drawCircle(cx, cy, m * 0.08f, p);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * i / 4;
                    float x1 = (float) (cx + Math.cos(a) * m * 0.30f), y1 = (float) (cy + Math.sin(a) * m * 0.30f);
                    float x2 = (float) (cx + Math.cos(a) * m * 0.40f), y2 = (float) (cy + Math.sin(a) * m * 0.40f);
                    c.drawLine(x1, y1, x2, y2, p);
                }
                break;
            }
            case "mais": {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(m * 0.09f);
                c.drawLine(cx - m * 0.28f, cy, cx + m * 0.28f, cy, p);
                c.drawLine(cx, cy - m * 0.28f, cx, cy + m * 0.28f, p);
                break;
            }
            case "wifi": {
                // ondas de Wi-Fi + ponto embaixo
                p.setStyle(Paint.Style.STROKE);
                float baseY = cy + m * 0.26f;
                float[] raios = {0.40f, 0.27f, 0.14f};
                for (float rr : raios) {
                    r.set(cx - m * rr, baseY - m * rr, cx + m * rr, baseY + m * rr);
                    c.drawArc(r, 225, 90, false, p);
                }
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, baseY, m * 0.055f, p);
                break;
            }
            default: { // todos os apps: grade 3x3
                p.setStyle(Paint.Style.FILL);
                float t = m * 0.16f, g = m * 0.1f, ini = cx - (t * 3 + g * 2) / 2;
                for (int i = 0; i < 3; i++)
                    for (int j = 0; j < 3; j++) {
                        float x = ini + i * (t + g), y = cy - (t * 3 + g * 2) / 2 + j * (t + g);
                        r.set(x, y, x + t, y + t);
                        c.drawRoundRect(r, t * 0.25f, t * 0.25f, p);
                    }
            }
        }
    }
}
