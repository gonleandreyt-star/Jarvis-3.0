package com.jarvis.pessoal;

import android.app.Notification;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Lê as mensagens em voz alta e responde o que você mandar (tudo no celular, sem Gemini)
public class AvisoService extends NotificationListenerService implements TextToSpeech.OnInitListener {
  static final String RESPONDER = "com.jarvis.pessoal.RESPONDER";

  private static final Map<String, String> APPS = new HashMap<>();
  static {
    APPS.put("com.whatsapp", "no WhatsApp");
    APPS.put("com.whatsapp.w4b", "no WhatsApp Business");
    APPS.put("org.telegram.messenger", "no Telegram");
    APPS.put("com.google.android.apps.messaging", "por SMS");
    APPS.put("com.samsung.android.messaging", "por SMS");
    APPS.put("com.android.mms", "por SMS");
    APPS.put("com.instagram.android", "no Instagram");
    APPS.put("com.facebook.orca", "no Messenger");
  }

  // quem pode ser respondido: nome (sem acento) -> botão "Responder" da notificação
  private static final Map<String, Notification.Action> RESPOSTAS = new LinkedHashMap<>();
  private static final Map<String, String> NOMES = new HashMap<>();
  private static final List<String> RECENTES = new ArrayList<>();
  private static String ultimo = null;

  private static final String V = "^(?:jarvis[,\\s]+)?(?:responde|responda|responder|manda|mande)";
  private static final Pattern COM_NOME = Pattern.compile(V + "\\s+(?:pro|pra|para|ao|a)\\s+(?:o |a )?(.+?)[:,]?\\s+(?:dizendo|falando|que)\\s+(.+)$");
  private static final Pattern SEM_NOME = Pattern.compile("^(?:jarvis[,\\s]+)?(?:responde|responda|responder)[:,]?\\s+(?:dizendo|falando|que)\\s+(.+)$");
  private static final Pattern LER = Pattern.compile("\\b(quem (me )?mandou mensage|le (as )?(minhas )?mensagens|ultimas mensagens|tem mensage|chegou mensage)");
  private static final Pattern MODO = Pattern.compile("\\b(ativar|ativa|ative|ligar|liga|ligue|desativar|desativa|desative|desligar|desliga|desligue)\\s+(?:as |a )?(?:respostas?|responder) (?:por|com|de) voz");
  private static final Pattern CANCELA = Pattern.compile("^(nada|nao|ignora|ignore|deixa|cancela|cancelar|depois|agora nao|nao responde)\\b.*");

  private TextToSpeech tts;
  private boolean pronto = false;
  private final Map<String, String> repetidas = new HashMap<>();

  static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("jarvis", Context.MODE_PRIVATE);
  }

  @Override
  public void onListenerConnected() {
    if (tts == null) tts = new TextToSpeech(this, this);
  }

  @Override
  public void onListenerDisconnected() {
    desligar();
  }

  @Override
  public void onDestroy() {
    desligar();
    super.onDestroy();
  }

  private void desligar() {
    if (tts != null) {
      tts.shutdown();
      tts = null;
    }
    pronto = false;
  }

  @Override
  public void onInit(int s) {
    if (s != TextToSpeech.SUCCESS || tts == null) return;
    int r = tts.setLanguage(new Locale("pt", "BR"));
    pronto = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
    tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
      @Override
      public void onStart(String id) {
      }

      @Override
      public void onDone(String id) {
        if (id != null && id.startsWith("resp|")) abrirResposta(id.substring(5));
      }

      @Override
      public void onError(String id) {
      }
    });
  }

  @Override
  public void onNotificationPosted(StatusBarNotification sbn) {
    String onde = APPS.get(sbn.getPackageName());
    if (onde == null || sbn.isOngoing()) return;
    Notification n = sbn.getNotification();
    if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
    Bundle extras = n.extras;
    if (extras == null) return;
    CharSequence t = extras.getCharSequence(Notification.EXTRA_TITLE);
    CharSequence x = extras.getCharSequence(Notification.EXTRA_TEXT);
    if (t == null || x == null) return;
    String quem = t.toString().trim();
    String texto = x.toString().trim();
    if (quem.isEmpty() || texto.isEmpty() || onde.toLowerCase(Locale.ROOT).endsWith(quem.toLowerCase(Locale.ROOT))) return;

    // evita repetir quando o app só atualiza a notificação
    String chave = sbn.getPackageName() + "|" + quem;
    if (texto.equals(repetidas.get(chave))) return;
    repetidas.put(chave, texto);

    Notification.Action acao = acharResposta(n);
    if (acao != null) guardar(quem, acao);
    synchronized (RECENTES) {
      RECENTES.add(quem + " " + onde + ": " + texto);
      while (RECENTES.size() > 10) RECENTES.remove(0);
    }

    // fica quieto no silencioso, no vibrar e durante ligações
    AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
    if (!pronto || (am != null && (am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL
        || am.getMode() != AudioManager.MODE_NORMAL))) return;

    if (texto.length() > 200) texto = texto.substring(0, 200) + "...";
    boolean porVoz = acao != null && prefs(this).getBoolean("responder_voz", false);
    String fala = "Senhor, mensagem de " + quem + " " + onde + ": " + texto + (porVoz ? ". O que devo responder?" : "");
    tts.speak(fala, TextToSpeech.QUEUE_ADD, null, porVoz ? "resp|" + quem : sbn.getKey());
  }

  private void abrirResposta(String quem) {
    try {
      Intent i = new Intent(this, MainActivity.class);
      i.setAction(RESPONDER);
      i.putExtra("quem", quem);
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
      startActivity(i);
    } catch (Exception ignorado) {
      // o Android não deixou abrir; você ainda pode dizer "responde para ... dizendo ..."
    }
  }

  private static Notification.Action acharResposta(Notification n) {
    List<Notification.Action> todas = new ArrayList<>();
    if (n.actions != null) for (Notification.Action a : n.actions) todas.add(a);
    todas.addAll(new Notification.WearableExtender(n).getActions());
    for (Notification.Action a : todas) {
      RemoteInput[] ri = a.getRemoteInputs();
      if (ri != null && ri.length > 0) return a;
    }
    return null;
  }

  private static void guardar(String quem, Notification.Action acao) {
    synchronized (RESPOSTAS) {
      String k = Abridor.normalizar(quem);
      RESPOSTAS.remove(k);
      RESPOSTAS.put(k, acao);
      NOMES.put(k, quem);
      ultimo = k;
      while (RESPOSTAS.size() > 30) RESPOSTAS.remove(RESPOSTAS.keySet().iterator().next());
    }
  }

  private static String achar(String nome) {
    if (RESPOSTAS.containsKey(nome)) return nome;
    String achou = null;
    for (String k : RESPOSTAS.keySet()) if (k.contains(nome) || nome.contains(k)) achou = k; // fica o mais recente
    return achou;
  }

  /** Envia o texto pelo botão "Responder" da última mensagem dessa pessoa (ou da última de todas). */
  static String responder(Context c, String quem, String texto) {
    Notification.Action a;
    String nome;
    synchronized (RESPOSTAS) {
      String k = quem == null ? ultimo : achar(Abridor.normalizar(quem));
      if (k == null || !RESPOSTAS.containsKey(k)) {
        return quem == null ? "Ainda não chegou nenhuma mensagem que eu possa responder, senhor."
            : "Não achei mensagem recente de " + quem + " para responder, senhor.";
      }
      a = RESPOSTAS.get(k);
      nome = NOMES.get(k);
    }
    try {
      RemoteInput[] ri = a.getRemoteInputs();
      Bundle b = new Bundle();
      for (RemoteInput r : ri) b.putCharSequence(r.getResultKey(), texto);
      Intent i = new Intent();
      RemoteInput.addResultsToIntent(ri, i, b);
      a.actionIntent.send(c, 0, i);
      return "Respondido para " + nome + ": " + texto + ".";
    } catch (Exception e) {
      return "Não consegui responder " + nome + ", senhor. Talvez a notificação já tenha sido apagada.";
    }
  }

  static boolean cancelou(String fala) {
    return CANCELA.matcher(Abridor.normalizar(fala)).find();
  }

  /** Comandos falados: "responde pro João dizendo ...", "quem mandou mensagem?", "ativa respostas por voz". */
  static String comando(Context c, String fala) {
    String orig = fala.trim();
    String t = Abridor.normalizar(orig);
    Matcher m;
    if ((m = MODO.matcher(t)).find()) {
      boolean ligar = m.group(1).startsWith("ativ") || m.group(1).startsWith("lig");
      prefs(c).edit().putBoolean("responder_voz", ligar).apply();
      return ligar ? "Respostas por voz ativadas, senhor. Quando chegar mensagem, eu leio e pergunto o que responder."
          : "Respostas por voz desativadas, senhor. Continuo só avisando.";
    }
    if (LER.matcher(t).find()) {
      synchronized (RECENTES) {
        if (RECENTES.isEmpty()) return "Nenhuma mensagem nova por enquanto, senhor.";
        return "Últimas mensagens: " + String.join(". ", RECENTES) + ".";
      }
    }
    if (!t.matches("^(jarvis[,\\s]+)?(responde|responda|responder|manda|mande)\\b.*")) return null;
    synchronized (RESPOSTAS) {
      for (String k : RESPOSTAS.keySet()) {
        Matcher mk = Pattern.compile(V + "\\s+(?:pro|pra|para|ao|a)\\s+(?:o |a )?" + Pattern.quote(k)
            + "[:,]?\\s+(?:dizendo\\s+|falando\\s+|que\\s+)?(.+)$").matcher(t);
        if (mk.find()) return responder(c, NOMES.get(k), trecho(orig, t, mk, 1));
      }
    }
    if ((m = COM_NOME.matcher(t)).find()) return responder(c, trecho(orig, t, m, 1), trecho(orig, t, m, 2));
    if ((m = SEM_NOME.matcher(t)).find()) return responder(c, null, trecho(orig, t, m, 1));
    return null;
  }

  private static String trecho(String orig, String t, Matcher m, int g) {
    if (orig.length() == t.length()) return orig.substring(m.start(g), m.end(g)).trim();
    return m.group(g).trim();
  }
}
