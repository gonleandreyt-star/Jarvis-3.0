package com.jarvis.pessoal;

import static com.jarvis.pessoal.Tela.*;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

import java.util.Locale;

// Desenhos do painel: reator animado, medidores, régua e fundo quadriculado
// ---------- reator animado ----------
public class Reator extends View {
  static final int PARADO = 0, OUVINDO = 1, PENSANDO = 2, FALANDO = 3;
  private int estado = PARADO;
  private float giro = 0;
  private long antes = 0;
  private final long inicio = SystemClock.uptimeMillis();
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF r = new RectF();

  Reator(Context c) {
    super(c);
    setClickable(true);
  }

  void estado(int e) {
    estado = e;
    invalidate();
  }

  private void anel(float cx, float cy, float raio) {
    r.set(cx - raio, cy - raio, cx + raio, cy + raio);
  }

  @Override
  protected void onDraw(Canvas cv) {
    long agora = SystemClock.uptimeMillis();
    float dt = antes == 0 ? 0 : Math.min(0.1f, (agora - antes) / 1000f);
    antes = agora;
    float t = (agora - inicio) / 1000f;
    float vel = estado == PENSANDO ? 220 : estado == OUVINDO ? 90 : estado == FALANDO ? 45 : 10;
    giro = (giro + dt * vel) % 360;
    float cx = getWidth() / 2f, cy = getHeight() / 2f, R = Math.min(cx, cy);
    float d = getResources().getDisplayMetrics().density;

    // brilho de fundo
    p.setStyle(Paint.Style.FILL);
    p.setShader(new RadialGradient(cx, cy, R, new int[]{Color.argb(estado == PARADO ? 70 : 120, 79, 216, 255),
        Color.argb(0, 79, 216, 255)}, new float[]{0.35f, 1f}, Shader.TileMode.CLAMP));
    cv.drawCircle(cx, cy, R, p);
    p.setShader(null);

    // ondas quando está ouvindo, pensando ou falando
    if (estado != PARADO) {
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(2 * d);
      float ritmo = estado == FALANDO ? 0.9f : 0.5f;
      for (int k = 0; k < 3; k++) {
        float f = (t * ritmo + k / 3f) % 1f;
        p.setColor(Color.argb((int) (150 * (1 - f)), 79, 216, 255));
        cv.drawCircle(cx, cy, R * (0.34f + 0.64f * f), p);
      }
    }

    // escala com marcas
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(1.2f * d);
    p.setColor(Color.argb(140, 79, 216, 255));
    cv.save();
    cv.rotate(giro * 0.3f, cx, cy);
    for (int i = 0; i < 72; i++) {
      float tam = i % 6 == 0 ? 0.08f : 0.04f;
      cv.drawLine(cx, cy - R * 0.97f, cx, cy - R * (0.97f - tam), p);
      cv.rotate(5, cx, cy);
    }
    cv.restore();

    // anel tracejado
    p.setStrokeWidth(R * 0.05f);
    p.setColor(CIANO);
    anel(cx, cy, R * 0.78f);
    for (int i = 0; i < 12; i++) cv.drawArc(r, giro + i * 30, 20, false, p);

    // arcos grossos girando ao contrário
    p.setStrokeWidth(R * 0.09f);
    p.setColor(Color.argb(170, 29, 159, 214));
    anel(cx, cy, R * 0.64f);
    for (int i = 0; i < 3; i++) cv.drawArc(r, -giro * 1.4f + i * 120, 70, false, p);

    // bobinas
    for (int i = 0; i < 10; i++) {
      cv.save();
      cv.rotate(i * 36 + giro * 0.2f, cx, cy);
      r.set(cx - R * 0.045f, cy - R * 0.53f, cx + R * 0.045f, cy - R * 0.40f);
      p.setStyle(Paint.Style.FILL);
      p.setColor(BOBINA);
      cv.drawRoundRect(r, 3 * d, 3 * d, p);
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(1.2f * d);
      p.setColor(CIANO);
      cv.drawRoundRect(r, 3 * d, 3 * d, p);
      cv.restore();
    }

    // núcleo pulsante
    float pulso = estado == PENSANDO ? 0.08f * (float) Math.sin(t * 9)
        : estado == FALANDO ? 0.07f * (float) Math.abs(Math.sin(t * 7))
        : estado == OUVINDO ? 0.05f * (float) Math.sin(t * 5) : 0.025f * (float) Math.sin(t * 1.6);
    float nucleo = R * 0.25f * (1 + pulso);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(2 * d);
    p.setColor(CIANO);
    cv.drawCircle(cx, cy, R * 0.33f, p);
    p.setStyle(Paint.Style.FILL);
    p.setShader(new RadialGradient(cx, cy, nucleo, new int[]{Color.WHITE, CLARO, AZUL},
        new float[]{0f, 0.4f, 1f}, Shader.TileMode.CLAMP));
    cv.drawCircle(cx, cy, nucleo, p);
    p.setShader(null);

    postInvalidateDelayed(estado == PARADO ? 40 : 16);
  }
}

// ---------- medidor circular ----------
class Medidor extends View {
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF r = new RectF();
  private String valor = "--", baixo = "", cima = "";
  private float fracao = 0;
  private int cor = CIANO;

  Medidor(Context c) {
    super(c);
  }

  void mostrar(String valor, String baixo, String cima, float fracao, int cor) {
    this.valor = valor;
    this.baixo = baixo;
    this.cima = cima;
    this.fracao = fracao;
    this.cor = cor;
    invalidate();
  }

  private static String cortar(String s, int n) {
    return s.length() > n ? s.substring(0, n - 1) + "…" : s;
  }

  @Override
  protected void onDraw(Canvas cv) {
    float d = getResources().getDisplayMetrics().density;
    float cx = getWidth() / 2f, cy = getHeight() / 2f, R = Math.min(cx, cy) - 2 * d;
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(d);
    p.setColor(BORDA);
    cv.drawCircle(cx, cy, R, p);
    p.setColor(Color.argb(90, 79, 216, 255));
    for (int i = 0; i < 60; i++) {
      double ang = Math.toRadians(i * 6);
      float r1 = R - 3 * d, r2 = R - (i % 5 == 0 ? 7 : 5) * d;
      cv.drawLine(cx + (float) Math.cos(ang) * r1, cy + (float) Math.sin(ang) * r1,
          cx + (float) Math.cos(ang) * r2, cy + (float) Math.sin(ang) * r2, p);
    }
    p.setStrokeWidth(3.5f * d);
    p.setColor(cor);
    p.setStrokeCap(Paint.Cap.ROUND);
    r.set(cx - R + 10 * d, cy - R + 10 * d, cx + R - 10 * d, cy + R - 10 * d);
    cv.drawArc(r, -90, 360 * fracao, false, p);
    p.setStrokeCap(Paint.Cap.BUTT);

    p.setStyle(Paint.Style.FILL);
    p.setTextAlign(Paint.Align.CENTER);
    p.setTypeface(CONDENSADA);
    p.setColor(TEXTO);
    p.setTextSize(R * 0.42f);
    cv.drawText(valor, cx, cy + R * 0.14f, p);
    p.setTextSize(Math.max(R * 0.17f, 8 * d));
    p.setColor(cor);
    cv.drawText(cortar(cima, 12), cx, cy - R * 0.34f, p);
    p.setColor(APAGADO);
    cv.drawText(cortar(baixo, 13), cx, cy + R * 0.46f, p);
  }
}

// ---------- régua do topo ----------
class Regua extends View {
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

  Regua(Context c) {
    super(c);
  }

  @Override
  protected void onDraw(Canvas cv) {
    float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
    p.setColor(Color.argb(110, 79, 216, 255));
    p.setStrokeWidth(d);
    p.setTextSize(8 * d);
    p.setTypeface(CONDENSADA);
    p.setTextAlign(Paint.Align.CENTER);
    cv.drawLine(0, h - d, w, h - d, p);
    for (int i = 0; i <= 30; i++) {
      float x = w * i / 30f;
      cv.drawLine(x, h - d, x, h - (i % 5 == 0 ? 6 : 3) * d, p);
      if (i % 5 == 0 && i > 0 && i < 30) cv.drawText(String.format(Locale.ROOT, "%02d", i), x, 8 * d, p);
    }
  }
}

// ---------- fundo quadriculado ----------
class Fundo extends Drawable {
  private final Paint p = new Paint();
  private final int passo;

  Fundo(int passo) {
    this.passo = Math.max(passo, 8);
  }

  @Override
  public void draw(Canvas cv) {
    Rect b = getBounds();
    p.setShader(new RadialGradient(b.exactCenterX(), b.height() * 0.3f, Math.max(b.width(), b.height()) * 0.8f,
        Color.parseColor("#0B2238"), FUNDO, Shader.TileMode.CLAMP));
    cv.drawRect(b, p);
    p.setShader(null);
    p.setColor(Color.argb(14, 79, 216, 255));
    p.setStrokeWidth(1);
    for (int x = b.left; x < b.right; x += passo) cv.drawLine(x, b.top, x, b.bottom, p);
    for (int y = b.top; y < b.bottom; y += passo) cv.drawLine(b.left, y, b.right, y, p);
  }

  @Override
  public void setAlpha(int alpha) {
  }

  @Override
  public void setColorFilter(ColorFilter filtro) {
  }

  @Override
  public int getOpacity() {
    return PixelFormat.OPAQUE;
  }
}
