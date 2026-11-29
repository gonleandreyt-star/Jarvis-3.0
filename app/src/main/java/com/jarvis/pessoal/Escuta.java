package com.jarvis.pessoal;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.AssetManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

// Fica ouvindo a palavra "Jarvis" (Vosk, sem internet) e abre o JARVIS quando você chama
public class Escuta extends Service implements RecognitionListener {
  static final String ACORDAR = "com.jarvis.pessoal.ACORDAR";
  private static final String PAUSAR = "pausar", RETOMAR = "retomar", DESLIGAR = "desligar";
  // O modelo em português não conhece "Jarvis". Então ele só pode escolher entre estas palavras
  // parecidas (ou "[unk]" = outra coisa). Quando você fala "Jarvis", ele cai numa delas.
  private static final String GRAMATICA =
      "[\"jarvis\", \"jarbas\", \"jarra\", \"jarro\", \"já vi\", \"já vis\", \"ei jarbas\", \"[unk]\"]";
  private static final String[] PALAVRAS = {"jarvis", "jarbas", "jarra", "jarro", "ja vi", "ja vis", "javi", "jarves", "jarvas"};
  private static final Pattern LIGAR = Pattern.compile(
      "\\b(ativ|lig)\\w*\\s+(o |a )?(modo )?(escuta|escutar)\\b|\\bfica (me )?escutando\\b");
  private static final Pattern DESLIGA = Pattern.compile(
      "\\b(desativ|deslig|para|pare|parar)\\w*\\s+(o |a |de )?(modo )?(escuta|escutar)\\b");
  private static final Pattern OUVIU = Pattern.compile("\\bo que (voce )?(ouviu|escutou)\\b");

  private final Handler ui = new Handler(Looper.getMainLooper());
  private Model modelo;
  private SpeechService escuta;
  private boolean pausada = false;
  private long ultima = 0;

  private static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("jarvis", Context.MODE_PRIVATE);
  }

  static boolean ligada(Context c) {
    return prefs(c).getBoolean("escuta", false);
  }

  private static void mandar(Context c, String acao) {
    if (!ligada(c)) return;
    try {
      c.startService(new Intent(c, Escuta.class).setAction(acao));
    } catch (Exception ignorado) {
      // o Android não deixou; ela volta quando o app abrir
    }
  }

  static void pausar(Context c) {
    mandar(c, PAUSAR);
  }

  static void retomar(Context c) {
    mandar(c, RETOMAR);
  }

  /** Liga a escuta de novo se ela estava ligada (rode com o app aberto). */
  static void garantir(Activity a) {
    if (!ligada(a) || a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return;
    try {
      a.startForegroundService(new Intent(a, Escuta.class));
    } catch (Exception ignorado) {
      // tenta na próxima vez
    }
  }

  /** "ativa a escuta", "desativa a escuta", "o que você ouviu?" */
  static String comando(Activity a, String fala) {
    String t = Abridor.normalizar(fala);
    if (OUVIU.matcher(t).find()) {
      String o = prefs(a).getString("escuta_ouviu", "");
      return o.isEmpty() ? "Ainda não ouvi nada no modo escuta, senhor." : "A última coisa que ouvi foi: " + o + ".";
    }
    if (DESLIGA.matcher(t).find()) {
      prefs(a).edit().putBoolean("escuta", false).apply();
      a.stopService(new Intent(a, Escuta.class));
      return "Modo escuta desativado, senhor.";
    }
    if (!LIGAR.matcher(t).find()) return null;
    List<String> falta = new ArrayList<>();
    if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
      falta.add(Manifest.permission.RECORD_AUDIO);
    if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
      falta.add(Manifest.permission.POST_NOTIFICATIONS);
    if (!falta.isEmpty()) {
      a.requestPermissions(falta.toArray(new String[0]), 6);
      return "Preciso da permissão do microfone e das notificações, senhor. Autorize e peça de novo.";
    }
    prefs(a).edit().putBoolean("escuta", true).apply();
    a.startForegroundService(new Intent(a, Escuta.class));
    return "Modo escuta ativado, senhor. Quando precisar, é só dizer Jarvis.";
  }

  // ---------- o serviço ----------
  @Override
  public void onCreate() {
    super.onCreate();
    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    nm.createNotificationChannel(new NotificationChannel("escuta", "Modo escuta", NotificationManager.IMPORTANCE_LOW));
    PendingIntent abrir = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    PendingIntent desligar = PendingIntent.getService(this, 1, new Intent(this, Escuta.class).setAction(DESLIGAR),
        PendingIntent.FLAG_IMMUTABLE);
    Notification n = new Notification.Builder(this, "escuta")
        .setContentTitle("JARVIS está ouvindo")
        .setContentText("Diga \"Jarvis\" para chamar.")
        .setSmallIcon(android.R.drawable.ic_btn_speak_now)
        .setOngoing(true)
        .setContentIntent(abrir)
        .addAction(new Notification.Action.Builder(null, "Desligar", desligar).build())
        .build();
    try {
      if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
      else startForeground(1, n);
    } catch (Exception e) {
      // o Android só deixa ligar o microfone com o app aberto; volta quando você abrir o JARVIS
      stopSelf();
      return;
    }
    new Thread(() -> {
      try {
        File pasta = copiarModelo();
        modelo = new Model(pasta.getAbsolutePath());
        ui.post(this::ouvir);
      } catch (Exception e) {
        ui.post(this::stopSelf);
      }
    }).start();
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    String acao = intent == null ? null : intent.getAction();
    if (DESLIGAR.equals(acao)) {
      prefs(this).edit().putBoolean("escuta", false).apply();
      stopSelf();
    } else if (PAUSAR.equals(acao)) {
      pausada = true;
      parar();
    } else if (RETOMAR.equals(acao)) {
      pausada = false;
      ui.postDelayed(this::ouvir, 1500);
    }
    return START_STICKY;
  }

  private void ouvir() {
    if (modelo == null || pausada || escuta != null) return;
    try {
      escuta = new SpeechService(new Recognizer(modelo, 16000.0f, GRAMATICA), 16000.0f);
      escuta.startListening(this);
    } catch (Exception e) {
      escuta = null;
      ui.postDelayed(this::ouvir, 5000);
    }
  }

  private void parar() {
    if (escuta != null) {
      escuta.stop();
      escuta.shutdown();
      escuta = null;
    }
  }

  private void verificar(String json) {
    String t = Abridor.normalizar(json.replaceAll("\"(partial|text)\"\\s*:", " ").replaceAll("[{}\"]", " ")
        .replace("[unk]", " ")).replaceAll("\\s+", " ").trim();
    if (t.isEmpty()) return;
    prefs(this).edit().putString("escuta_ouviu", t).apply();
    for (String p : PALAVRAS) {
      if (t.contains(p)) {
        acordar();
        return;
      }
    }
  }

  private void acordar() {
    long agora = System.currentTimeMillis();
    if (agora - ultima < 4000) return;
    ultima = agora;
    pausada = true;
    parar();
    try {
      Intent i = new Intent(this, MainActivity.class);
      i.setAction(ACORDAR);
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
      startActivity(i);
    } catch (Exception ignorado) {
      // o Android não deixou abrir
    }
    ui.postDelayed(() -> {
      // segurança: volta a ouvir mesmo se o app não avisar
      if (pausada) {
        pausada = false;
        ouvir();
      }
    }, 30000);
  }

  @Override
  public void onPartialResult(String hipotese) {
    verificar(hipotese);
  }

  @Override
  public void onResult(String hipotese) {
    verificar(hipotese);
  }

  @Override
  public void onFinalResult(String hipotese) {
    verificar(hipotese);
  }

  @Override
  public void onError(Exception e) {
    parar();
    ui.postDelayed(this::ouvir, 3000);
  }

  @Override
  public void onTimeout() {
    parar();
    ouvir();
  }

  @Override
  public void onDestroy() {
    parar();
    if (modelo != null) modelo.close();
    super.onDestroy();
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  // ---------- copia o modelo de voz para o celular (só na primeira vez) ----------
  private File copiarModelo() throws Exception {
    File destino = new File(getFilesDir(), "modelo-pt");
    File pronto = new File(destino, ".pronto");
    if (pronto.exists()) return destino;
    copiar(getAssets(), "modelo-pt", destino);
    pronto.createNewFile();
    return destino;
  }

  private static void copiar(AssetManager am, String caminho, File destino) throws Exception {
    String[] itens = am.list(caminho);
    if (itens == null || itens.length == 0) {
      destino.getParentFile().mkdirs();
      try (InputStream is = am.open(caminho); OutputStream os = new FileOutputStream(destino)) {
        byte[] b = new byte[16384];
        int n;
        while ((n = is.read(b)) > 0) os.write(b, 0, n);
      }
      return;
    }
    destino.mkdirs();
    for (String item : itens) copiar(am, caminho + "/" + item, new File(destino, item));
  }
}
