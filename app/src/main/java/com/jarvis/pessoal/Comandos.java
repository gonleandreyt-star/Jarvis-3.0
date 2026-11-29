package com.jarvis.pessoal;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.provider.ContactsContract;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Comandos rápidos que rodam no próprio celular, sem usar o Gemini
public class Comandos {

  private static final Locale BR = new Locale("pt", "BR");
  private static final String J = "^(?:jarvis[,\\s]+)?(?:por favor[,\\s]+)?";

  private static final Pattern NOTA = Pattern.compile(J + "(?:anota|anote|anotar|toma nota|tome nota|salva uma nota|salve uma nota)[:,]?\\s+(?:ai[:,]?\\s+)?(.+?)[.!]*$");
  private static final Pattern LER_NOTAS = Pattern.compile("\\b(le|leia|ler|quais sao|mostra|mostre|fala|diz)\\b.*\\b(anotacoes|notas)\\b");
  private static final Pattern APAGAR_NOTAS = Pattern.compile("\\b(apaga|apague|limpa|limpe|deleta|exclui)\\b.*\\b(anotacoes|notas)\\b");
  private static final Pattern HORAS = Pattern.compile("\\b(que horas sao|que hora e|me diz as horas|me fala as horas|horas agora)\\b");
  private static final Pattern DATA = Pattern.compile("\\b(que dia e hoje|qual (e )?a data|data de hoje|hoje e que dia|que dia da semana)\\b");
  private static final Pattern BATERIA = Pattern.compile("\\b(como (esta|ta)|quanto|nivel|carga|status|porcentagem)\\b.*\\bbateria\\b|^(e a |a )?bateria[?]*$");
  private static final Pattern LANTERNA = Pattern.compile("\\b(liga|ligue|acende|acenda|ativa|desliga|desligue|apaga|apague|desativa)\\b.*\\blanterna\\b");
  private static final Pattern VOLUME = Pattern.compile("\\b(aumenta|aumente|sobe|suba|abaixa|abaixe|diminui|diminua|baixa)\\b.*\\b(volume|som)\\b");
  private static final Pattern MODO = Pattern.compile("\\b(modo|coloca no|bota no|deixa no|deixa em|poe no)\\s+(vibrar|vibra|vibracao|silencioso|silencio|normal|com som)\\b");
  private static final Pattern LIGAR = Pattern.compile(J + "(?:liga|ligue|ligar|telefona|telefone)\\s+(?:para|pra|pro|pros|pras)\\s+(?:o |a )?(.+?)[.!?]*$");
  private static final Pattern YOUTUBE = Pattern.compile(J + "(?:toca|toque|tocar|bota|coloca|poe|ponha|pesquisa|procura|busca|abre)\\s+(?:no youtube\\s+)?(.+?)(?:\\s+no youtube)[.!?]*$|" + J + "(?:pesquisa|procura|busca)\\s+no youtube\\s+(.+?)[.!?]*$");
  private static final Pattern GOOGLE = Pattern.compile(J + "(?:pesquisa|pesquise|pesquisar|procura|procure|busca|busque|googla)\\s+(?:no google|na internet|na web)?\\s*(?:por |sobre )?(.+?)[.!?]*$");
  private static final Pattern MAPA = Pattern.compile(J + "(?:me leva|me leve|leva-me|navega|navegar|rota|tra[cç]a uma rota|como (?:eu )?chego|como faco para chegar)\\s+(?:ate|para|pra|pro|em|no|na|ao|a)\\s+(?:o |a )?(.+?)[.!?]*$");

  /** Devolve a resposta falada se reconheceu um comando; senão, null. */
  static String tentar(Context c, String fala) {
    String orig = fala.trim();
    String t = Abridor.normalizar(orig);
    Matcher m;

    if ((m = NOTA.matcher(t)).find()) return anotar(c, trecho(orig, t, m, 1));
    if (APAGAR_NOTAS.matcher(t).find()) {
      notas(c).edit().remove("lista").apply();
      return "Todas as anotações foram apagadas, senhor.";
    }
    if (LER_NOTAS.matcher(t).find()) return lerNotas(c);
    if (HORAS.matcher(t).find() && !t.contains(" em ")) return horas();
    if (DATA.matcher(t).find()) return "Hoje é " + new SimpleDateFormat("EEEE, d 'de' MMMM 'de' yyyy", BR).format(new Date()) + ", senhor.";
    if (BATERIA.matcher(t).find()) return bateria(c);
    if ((m = LANTERNA.matcher(t)).find()) return lanterna(c, !m.group(1).matches("des.*|apag.*"));
    if ((m = VOLUME.matcher(t)).find()) return volume(c, m.group(1).matches("aument.*|sob.*|sub.*"));
    if ((m = MODO.matcher(t)).find()) return modo(c, m.group(2));
    if ((m = LIGAR.matcher(t)).find()) return ligar(c, m.group(1).trim());
    if ((m = YOUTUBE.matcher(t)).find()) {
      String q = m.group(1) != null ? trecho(orig, t, m, 1) : trecho(orig, t, m, 2);
      abrir(c, new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))));
      return "Procurando " + q + " no YouTube, senhor.";
    }
    if ((m = MAPA.matcher(t)).find()) {
      String q = trecho(orig, t, m, 1);
      abrir(c, new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=" + Uri.encode(q))));
      return "Traçando a rota até " + q + ", senhor.";
    }
    if ((m = GOOGLE.matcher(t)).find()) {
      String q = trecho(orig, t, m, 1);
      abrir(c, new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))));
      return "Pesquisando " + q + ", senhor.";
    }
    return null;
  }

  // Pega o trecho com os acentos originais, se der
  private static String trecho(String orig, String t, Matcher m, int g) {
    if (orig.length() == t.length()) return orig.substring(m.start(g), m.end(g)).trim();
    return m.group(g).trim();
  }

  private static void abrir(Context c, Intent i) {
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    c.startActivity(i);
  }

  // ---------- anotações ----------
  private static SharedPreferences notas(Context c) {
    return c.getSharedPreferences("notas", Context.MODE_PRIVATE);
  }

  private static String anotar(Context c, String texto) {
    String data = new SimpleDateFormat("dd/MM HH:mm", BR).format(new Date());
    String lista = notas(c).getString("lista", "");
    lista = lista + (lista.isEmpty() ? "" : "\n") + data + " | " + texto;
    notas(c).edit().putString("lista", lista).apply();
    return "Anotado, senhor: " + texto + ".";
  }

  private static String lerNotas(Context c) {
    String lista = notas(c).getString("lista", "");
    if (lista.isEmpty()) return "Você não tem anotações, senhor.";
    String[] linhas = lista.split("\n");
    StringBuilder sb = new StringBuilder(linhas.length == 1 ? "Você tem 1 anotação: " : "Você tem " + linhas.length + " anotações. ");
    int inicio = Math.max(0, linhas.length - 10);
    if (inicio > 0) sb.append("As 10 mais recentes: ");
    for (int i = inicio; i < linhas.length; i++) {
      String[] p = linhas[i].split(" \\| ", 2);
      sb.append(p.length == 2 ? p[1] : p[0]).append(i < linhas.length - 1 ? "; " : ".");
    }
    return sb.toString();
  }

  // ---------- hora e bateria ----------
  private static String horas() {
    Calendar k = Calendar.getInstance();
    int h = k.get(Calendar.HOUR_OF_DAY), m = k.get(Calendar.MINUTE);
    String s = "Agora são " + h + (h == 1 ? " hora" : " horas");
    s += m == 0 ? " em ponto" : " e " + m + (m == 1 ? " minuto" : " minutos");
    return s + ", senhor.";
  }

  private static String bateria(Context c) {
    BatteryManager bm = (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
    if (bm == null) return "Não consegui ver a bateria, senhor.";
    int nivel = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    String s = "A bateria está em " + nivel + " por cento";
    if (bm.isCharging()) s += ", carregando";
    else if (nivel <= 20) s += ". Recomendo carregar logo";
    return s + ", senhor.";
  }

  // ---------- lanterna, volume e modo ----------
  private static String lanterna(Context c, boolean ligar) {
    if (c.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
      if (c instanceof Activity) ((Activity) c).requestPermissions(new String[]{Manifest.permission.CAMERA}, 8);
      return "Preciso da permissão de câmera para usar a lanterna, senhor. Ela não liga a câmera, só a luz. Autorize e peça de novo.";
    }
    try {
      CameraManager cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
      String escolhida = null;
      for (String id : cm.getCameraIdList()) {
        CameraCharacteristics info = cm.getCameraCharacteristics(id);
        if (!Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) continue;
        Integer lado = info.get(CameraCharacteristics.LENS_FACING);
        if (lado != null && lado == CameraCharacteristics.LENS_FACING_BACK) {
          escolhida = id; // prefere a lanterna de trás
          break;
        }
        if (escolhida == null) escolhida = id;
      }
      if (escolhida == null) return "Este celular não tem lanterna, senhor.";
      cm.setTorchMode(escolhida, ligar);
      return ligar ? "Lanterna ligada, senhor." : "Lanterna desligada, senhor.";
    } catch (Exception e) {
      return "Não consegui mexer na lanterna, senhor. Se a câmera estiver aberta em outro app, feche e tente de novo.";
    }
  }

  private static String volume(Context c, boolean subir) {
    AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
    if (am == null) return "Não consegui mexer no volume, senhor.";
    int dir = subir ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
    for (int i = 0; i < 3; i++) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, i == 2 ? AudioManager.FLAG_SHOW_UI : 0);
    return subir ? "Volume aumentado, senhor." : "Volume diminuído, senhor.";
  }

  private static String modo(Context c, String qual) {
    AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
    if (am == null) return "Não consegui mudar o modo, senhor.";
    try {
      if (qual.startsWith("vibra")) {
        am.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
        return "Modo vibrar ativado, senhor.";
      }
      if (qual.startsWith("silenci")) {
        am.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
        return "Coloquei no vibrar, senhor. O silencioso total o Android só deixa mudar pelas configurações.";
      }
      am.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
      return "Som de volta ao normal, senhor.";
    } catch (Exception e) {
      return "O Android não me deixou mudar o modo, senhor.";
    }
  }

  // ---------- ligar para contato ----------
  private static String ligar(Context c, String nome) {
    if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
      if (c instanceof Activity) ((Activity) c).requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, 9);
      return "Preciso de permissão para ver seus contatos, senhor. Autorize e peça de novo.";
    }
    String alvo = nome.replace(" ", "");
    String melhorNome = null, melhorNumero = null;
    int nota = 0;
    String[] col = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER};
    try (Cursor cur = c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, col, null, null, null)) {
      while (cur != null && cur.moveToNext()) {
        String n = cur.getString(0);
        if (n == null) continue;
        String chave = Abridor.normalizar(n).replace(" ", "");
        int p = chave.equals(alvo) ? 3 : chave.startsWith(alvo) ? 2 : chave.contains(alvo) ? 1 : 0;
        if (p > nota) {
          nota = p;
          melhorNome = n;
          melhorNumero = cur.getString(1);
        }
      }
    } catch (Exception e) {
      return "Não consegui ler seus contatos, senhor.";
    }
    if (melhorNumero == null) return "Não encontrei " + nome + " nos seus contatos, senhor.";
    abrir(c, new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(melhorNumero))));
    return "Ligando para " + melhorNome + ". É só confirmar, senhor.";
  }
}
