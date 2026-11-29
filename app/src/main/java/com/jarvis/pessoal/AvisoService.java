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

// Secretário do JARVIS: avisa mensagens, e-mails e entregas, guarda o resumo dos bancos
// e responde o que você mandar. Tudo no celular, sem Gemini.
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

  // e-mail e entregas: avisa na hora | banco: só no resumo
  private static final Map<String, String> CATEGORIA = new HashMap<>();
  private static final Map<String, String> NOME = new HashMap<>();
  private static void app(String pacote, String categoria, String nome) {
    if (categoria != null) CATEGORIA.put(pacote, categoria);
    NOME.put(pacote, nome);
  }
  static {
    app("com.whatsapp", null, "WhatsApp");
    app("com.whatsapp.w4b", null, "WhatsApp Business");
    app("org.telegram.messenger", null, "Telegram");
    app("com.instagram.android", null, "Instagram");
    app("com.facebook.orca", null, "Messenger");
    app("com.google.android.gm", "email", "Gmail");
    app("com.microsoft.office.outlook", "email", "Outlook");
    app("com.yahoo.mobile.client.android.mail", "email", "Yahoo Mail");
    app("com.samsung.android.email.provider", "email", "E-mail");
    app("com.mercadolibre", "entrega", "Mercado Livre");
    app("com.shopee.br", "entrega", "Shopee");
    app("com.amazon.mShop.android.shopping", "entrega", "Amazon");
    app("br.com.brainweb.ifood", "entrega", "iFood");
    app("com.luizalabs.mlapp", "entrega", "Magalu");
    app("com.alibaba.aliexpresshd", "entrega", "AliExpress");
    app("com.zzkko", "entrega", "Shein");
    app("com.grability.rappi", "entrega", "Rappi");
    app("br.com.intermedium", "banco", "Inter");
    app("br.gov.caixa.tem", "banco", "Caixa Tem");
    app("br.com.gabba.Caixa", "banco", "Caixa");
    app("com.nu.production", "banco", "Nubank");
    app("com.itau", "banco", "Itaú");
    app("br.com.bb.android", "banco", "Banco do Brasil");
    app("com.bradesco", "banco", "Bradesco");
    app("com.santander.app", "banco", "Santander");
    app("com.picpay", "banco", "PicPay");
    app("com.mercadopago.wallet", "banco", "Mercado Pago");
  }
  private static final Pattern ENTREGA = Pattern.compile("\\b(pedido|entrega|entregue|enviado|enviada|a caminho|saiu|chegou|chegando|rastre|pacote|despachad|transportadora|compra|pagamento|aprovad|coleta|retirada)");
  private static final Pattern RESUMO = Pattern.compile("\\b(o que (eu )?perdi|resumo|me atualiza|pendencias)\\b");
  private static final Pattern OLHO = Pattern.compile("\\b(?:fica de olho|fique de olho|acompanha|acompanhe|monitora|monitore|me avisa quando chegar|me avise quando chegar)\\s+(?:(?:em|no|na|nos|nas|o|a|os|as|um|uma|e-?mails?|pedidos?|mensagens?|do|da|de|dos|das)\\s+)*(.+?)[.!?]*$");
  private static final Pattern PARAR = Pattern.compile("\\b(?:para|pare|parar) de (?:acompanhar|monitorar|ficar de olho)\\s+(?:(?:em|no|na|o|a|os|as|e-?mails?|pedidos?|do|da|de)\\s+)*(.+?)[.!?]*$");
  private static final Pattern LISTA = Pattern.compile("\\b(o que (voce )?(esta|ta) acompanhando|quais (sao )?(os )?acompanhamentos|esta de olho em que)\\b");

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
    String pacote = sbn.getPackageName();
    if (sbn.isOngoing() || pacote.equals(getPackageName())) return;
    Notification n = sbn.getNotification();
    if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
    Bundle extras = n.extras;
    if (extras == null) return;
    CharSequence t = extras.getCharSequence(Notification.EXTRA_TITLE);
    CharSequence x = extras.getCharSequence(Notification.EXTRA_TEXT);
    if (t == null || x == null) return;
    String quem = t.toString().trim();
    String texto = x.toString().trim();
    String nomeApp = NOME.containsKey(pacote) ? NOME.get(pacote) : "";
    if (quem.isEmpty() || texto.isEmpty() || quem.equalsIgnoreCase(nomeApp)) return;

    String onde = APPS.get(pacote);
    String cat = CATEGORIA.get(pacote);
    boolean vigiado = vigiado(this, nomeApp + " " + quem + " " + texto);
    if (onde == null && cat == null && !vigiado) return;

    // evita repetir quando o app só atualiza a notificação
    String chave = pacote + "|" + quem;
    if (texto.equals(repetidas.get(chave))) return;
    repetidas.put(chave, texto);

    boolean importante = !"entrega".equals(cat) || ENTREGA.matcher(Abridor.normalizar(quem + " " + texto)).find();
    if (cat != null && importante) guardarResumo(this, cat, nomeApp, quem, texto);
    if (cat == null && vigiado) guardarResumo(this, "outro", nomeApp, quem, texto);

    Notification.Action acao = null;
    if (onde != null) {
      acao = acharResposta(n);
      if (acao != null) guardar(quem, acao);
      guardarResumo(this, "mensagem", nomeApp, quem, texto);
      synchronized (RECENTES) {
        RECENTES.add(quem + " " + onde + ": " + texto);
        while (RECENTES.size() > 10) RECENTES.remove(0);
      }
    }

    // fica quieto no silencioso, no vibrar e durante ligações
    AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
    if (!pronto || (am != null && (am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL
        || am.getMode() != AudioManager.MODE_NORMAL))) return;

    if (texto.length() > 200) texto = texto.substring(0, 200) + "...";
    String fala = null;
    String id = sbn.getKey();
    if (onde != null) {
      boolean porVoz = acao != null && prefs(this).getBoolean("responder_voz", false);
      fala = "Senhor, mensagem de " + quem + " " + onde + ": " + texto + (porVoz ? ". O que devo responder?" : "");
      if (porVoz) id = "resp|" + quem;
    } else if (vigiado) {
      fala = "Senhor, atenção. " + (nomeApp.isEmpty() ? "" : nomeApp + ": ") + quem + ". " + texto;
    } else if ("email".equals(cat)) {
      fala = "Senhor, e-mail de " + quem + ": " + texto;
    } else if ("entrega".equals(cat) && importante) {
      fala = "Senhor, atualização do " + nomeApp + ": " + quem + ". " + texto;
    }
    // bancos: não fala, fica só no resumo
    if (fala != null) tts.speak(fala, TextToSpeech.QUEUE_ADD, null, id);
  }

  // ---------- resumo e acompanhamentos (guardados no celular) ----------
  private static String limpo(String s) {
    return s.replace('\t', ' ').replace('\n', ' ').trim();
  }

  private static synchronized void guardarResumo(Context c, String cat, String app, String quem, String texto) {
    String hora = new java.text.SimpleDateFormat("HH:mm", Locale.ROOT).format(new java.util.Date());
    String linha = cat + "\t" + hora + "\t" + limpo(app) + "\t" + limpo(quem) + "\t" + limpo(texto);
    String atual = prefs(c).getString("resumo", "");
    List<String> linhas = new ArrayList<>();
    if (!atual.isEmpty()) for (String l : atual.split("\n")) linhas.add(l);
    linhas.add(linha);
    while (linhas.size() > 80) linhas.remove(0);
    prefs(c).edit().putString("resumo", String.join("\n", linhas)).apply();
  }

  private static synchronized String resumo(Context c, String filtro) {
    String atual = prefs(c).getString("resumo", "");
    String[][] grupos = {{"mensagem", "Mensagens"}, {"email", "E-mails"}, {"entrega", "Entregas"}, {"banco", "Bancos"}, {"outro", "Acompanhamentos"}};
    StringBuilder sb = new StringBuilder();
    List<String> sobra = new ArrayList<>();
    for (String[] g : grupos) {
      List<String> itens = new ArrayList<>();
      for (String l : atual.isEmpty() ? new String[0] : atual.split("\n")) {
        String[] p = l.split("\t", 5);
        if (p.length < 5 || !p[0].equals(g[0])) continue;
        if (filtro != null && !filtro.equals(g[0])) {
          continue;
        }
        String texto = p[4].length() > 120 ? p[4].substring(0, 120) + "..." : p[4];
        itens.add(g[0].equals("mensagem") ? p[3] + " no " + p[2]
            : g[0].equals("email") ? "de " + p[3] + ", " + texto
            : p[2] + ", " + p[3] + ": " + texto);
      }
      if (itens.isEmpty()) continue;
      sb.append(g[1]).append(": ").append(itens.size()).append(". ");
      int inicio = Math.max(0, itens.size() - 5);
      for (int i = inicio; i < itens.size(); i++) sb.append(itens.get(i)).append(". ");
    }
    // apaga o que já foi falado
    if (!atual.isEmpty()) for (String l : atual.split("\n")) if (filtro != null && !l.startsWith(filtro + "\t")) sobra.add(l);
    prefs(c).edit().putString("resumo", String.join("\n", sobra)).apply();
    if (sb.length() == 0) return "Nada novo desde o último resumo, senhor.";
    return "Resumo, senhor. " + sb.toString().trim();
  }

  private static List<String> vigias(Context c) {
    List<String> v = new ArrayList<>();
    String s = prefs(c).getString("vigias", "");
    if (!s.isEmpty()) for (String x : s.split("\n")) v.add(x);
    return v;
  }

  private static boolean vigiado(Context c, String onde) {
    String t = Abridor.normalizar(onde);
    for (String v : vigias(c)) if (!v.isEmpty() && Pattern.compile("\\b" + Pattern.quote(v) + "\\b").matcher(t).find()) return true;
    return false;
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
    if (LISTA.matcher(t).find()) {
      List<String> v = vigias(c);
      return v.isEmpty() ? "Não estou acompanhando nada em especial, senhor. Diga, por exemplo: fica de olho em e-mail do RH."
          : "Estou de olho em: " + String.join(", ", v) + ".";
    }
    if ((m = PARAR.matcher(t)).find()) {
      String alvo = m.group(1).trim();
      List<String> v = vigias(c);
      boolean tudo = alvo.matches("tudo|todos|todas|nada");
      if (tudo) v.clear();
      else v.remove(alvo);
      prefs(c).edit().putString("vigias", String.join("\n", v)).apply();
      return tudo ? "Parei de acompanhar tudo, senhor." : "Parei de acompanhar " + alvo + ", senhor.";
    }
    if ((m = OLHO.matcher(t)).find()) {
      String alvo = m.group(1).trim();
      List<String> v = vigias(c);
      if (!v.contains(alvo)) v.add(alvo);
      prefs(c).edit().putString("vigias", String.join("\n", v)).apply();
      return "Certo, senhor. Fico de olho em " + alvo + " e aviso assim que aparecer.";
    }
    if (RESUMO.matcher(t).find() && !t.contains("noticia")) {
      String filtro = t.contains("banco") ? "banco" : t.matches(".*\\be-?mails?\\b.*") ? "email"
          : t.matches(".*\\b(entregas?|pedidos?|compras?)\\b.*") ? "entrega" : null;
      return resumo(c, filtro);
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
