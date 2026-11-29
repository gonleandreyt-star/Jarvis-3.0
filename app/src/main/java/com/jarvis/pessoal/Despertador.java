package com.jarvis.pessoal;

import android.content.Context;
import android.content.Intent;
import android.provider.AlarmClock;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Entende "me acorda às 7 e meia" e "timer de 10 minutos"
public class Despertador {

  private static final String[] UNIDADES = {"zero", "um", "dois", "tres", "quatro", "cinco", "seis",
      "sete", "oito", "nove", "dez", "onze", "doze", "treze", "catorze", "quinze", "dezesseis",
      "dezessete", "dezoito", "dezenove"};
  private static final String[] DEZENAS = {"vinte", "trinta", "quarenta", "cinquenta"};

  private static final Pattern ALARME = Pattern.compile("\\b(alarme|despertador|me acord[ae]|me desperta)\\b");
  private static final Pattern TIMER = Pattern.compile(
      "\\b(timer|temporizador|cronometro|contagem regressiva|(avis[ae]|cham[ae]|lembr[ae])(-me| me)? (em|daqui))\\b");
  private static final Pattern ORDEM = Pattern.compile(
      "\\b(coloc[ae]|poe|ponha|bot[ae]|marc[ae]|marque|cri[ae]|defin[ae]|program[ae]|ativ[ae]|lig[ae]|me acord[ae]|me desperta|quero)\\b");
  private static final Pattern CANCELAR = Pattern.compile("\\b(cancel|deslig|apag|tir[ae]|remov)");
  private static final Pattern HORA = Pattern.compile(
      "\\b(\\d{1,2})(?:\\s*(?::|h(?![a-z])|horas?\\b)\\s*(?:e\\s+)?(\\d{1,2}|meia)?|\\s+e\\s+(\\d{1,2}|meia))?");
  private static final Pattern DURACAO = Pattern.compile(
      "(\\d{1,3})\\s*(horas?|h\\b|minutos?|min\\b|segundos?|seg\\b|s\\b)");

  /** Devolve a resposta falada se era pedido de alarme ou timer; senão, null. */
  static String tentar(Context c, String fala) {
    String t = numerais(Abridor.normalizar(fala).replace('-', ' '));
    if (TIMER.matcher(t).find()) return timer(c, t);
    if (ALARME.matcher(t).find()) return alarme(c, t);
    return null;
  }

  private static String timer(Context c, String t) {
    int segundos = 0;
    if (t.contains("meia hora")) segundos += 1800;
    if (t.matches(".*\\d+\\s*(horas?|h) e meia.*")) segundos += 1800;
    Matcher m = DURACAO.matcher(t);
    while (m.find()) {
      int n = Integer.parseInt(m.group(1));
      String u = m.group(2);
      if (u.startsWith("h")) segundos += n * 3600;
      else if (u.startsWith("m")) segundos += n * 60;
      else segundos += n;
    }
    if (segundos <= 0 || segundos > 86400)
      return "Por quanto tempo, senhor? Diga, por exemplo: timer de 10 minutos.";

    Intent i = new Intent(AlarmClock.ACTION_SET_TIMER);
    i.putExtra(AlarmClock.EXTRA_LENGTH, segundos);
    i.putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS");
    i.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
    if (!abrir(c, i)) return "Não encontrei um app de relógio para o timer, senhor.";
    return "Timer de " + duracao(segundos) + " ligado, senhor.";
  }

  private static String alarme(Context c, String t) {
    if (CANCELAR.matcher(t).find())
      return "Ainda não sei cancelar alarmes, senhor. Para isso, abra o app Relógio.";

    int h = -1, min = 0;
    if (t.contains("meio dia")) h = 12;
    else if (t.contains("meia noite")) h = 0;
    if (h >= 0) {
      if (t.matches(".*(meio dia|meia noite) e meia.*")) min = 30;
    } else {
      Matcher m = HORA.matcher(t);
      while (m.find()) {
        int hh = Integer.parseInt(m.group(1));
        String mm = m.group(2) != null ? m.group(2) : m.group(3);
        int mi = mm == null ? 0 : (mm.equals("meia") ? 30 : Integer.parseInt(mm));
        if (hh <= 23 && mi <= 59) {
          h = hh;
          min = mi;
          break;
        }
      }
    }
    if (h < 0) {
      if (ORDEM.matcher(t).find())
        return "Para que horas, senhor? Diga, por exemplo: me acorda às 7 e meia.";
      return null;
    }
    if ((t.contains("da tarde") || t.contains("da noite")) && h < 12) h += 12;
    if ((t.contains("da manha") || t.contains("da madrugada")) && h == 12) h = 0;

    Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
    i.putExtra(AlarmClock.EXTRA_HOUR, h);
    i.putExtra(AlarmClock.EXTRA_MINUTES, min);
    i.putExtra(AlarmClock.EXTRA_MESSAGE, "JARVIS");
    i.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
    if (!abrir(c, i)) return "Não encontrei um app de relógio para o alarme, senhor.";
    return String.format(Locale.ROOT, "Alarme marcado para %d:%02d, senhor.", h, min);
  }

  private static boolean abrir(Context c, Intent i) {
    try {
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      c.startActivity(i);
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  private static String duracao(int s) {
    int h = s / 3600, m = (s % 3600) / 60, seg = s % 60;
    StringBuilder sb = new StringBuilder();
    if (h > 0) sb.append(h).append(h == 1 ? " hora" : " horas");
    if (m > 0) sb.append(sb.length() > 0 ? " e " : "").append(m).append(m == 1 ? " minuto" : " minutos");
    if (seg > 0) sb.append(sb.length() > 0 ? " e " : "").append(seg).append(seg == 1 ? " segundo" : " segundos");
    return sb.toString();
  }

  /** Troca números falados por extenso ("sete e quinze") por algarismos ("7 e 15"). */
  static String numerais(String t) {
    t = t.replaceAll("\\b(um|uma) (alarme|timer|temporizador|despertador|cronometro)\\b", "$2");
    t = t.replaceAll("\\buma\\b", "um").replaceAll("\\bduas\\b", "dois").replaceAll("\\bquatorze\\b", "catorze");
    for (int d = 0; d < DEZENAS.length; d++) {
      for (int u = 1; u <= 9; u++) {
        t = t.replaceAll("\\b" + DEZENAS[d] + " e " + UNIDADES[u] + "\\b", String.valueOf((d + 2) * 10 + u));
      }
      t = t.replaceAll("\\b" + DEZENAS[d] + "\\b", String.valueOf((d + 2) * 10));
    }
    for (int u = UNIDADES.length - 1; u >= 0; u--) {
      t = t.replaceAll("\\b" + UNIDADES[u] + "\\b", String.valueOf(u));
    }
    return t;
  }
}
