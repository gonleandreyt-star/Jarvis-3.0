package com.jarvis.pessoal;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Clima de qualquer cidade do mundo (Open-Meteo) e notícias (Google Notícias), sem chave e sem custo
public class Informacoes {

  private static final Pattern CLIMA = Pattern.compile(
      "\\b(como (esta|ta|vai estar|vai ficar|fica|sera) o (tempo|clima)|previsao|temperatura|vai chover|esta chovendo|ta chovendo|"
      + "(tempo|clima) (em|no|na|de|para|pra|hoje|amanha|agora)|faz (frio|calor)|quantos graus)\\b");
  private static final Pattern CIDADE = Pattern.compile("\\s(?:em|no|na|de|para|pra)\\s+([a-z][a-z .'-]*?)[?!.]*$");
  private static final Pattern MINHA_CIDADE = Pattern.compile("\\b(minha cidade e|eu moro em|moro em|eu sou de)\\s+(.+?)[.!]*$");
  private static final Pattern NOTICIAS = Pattern.compile("\\b(noticias|manchetes|o que esta acontecendo|novidades de hoje)\\b");
  private static final Pattern ASSUNTO = Pattern.compile("\\b(?:noticias|manchetes)\\s+(?:sobre|de|do|da|dos|das)\\s+(.+?)[?!.]*$");
  private static final String[] NAO_CIDADE = {"hoje", "amanha", "agora", "manha", "tarde", "noite", "semana", "tempo", "clima"};

  /** Rápido, sem internet: diz se a frase é sobre clima ou notícias. */
  static boolean reconhece(String fala) {
    String t = Abridor.normalizar(fala);
    return MINHA_CIDADE.matcher(t).find() || CLIMA.matcher(t).find() || NOTICIAS.matcher(t).find();
  }

  /** Busca na internet e devolve a resposta falada. Rode fora da tela (em outra thread). */
  static String responder(Context c, String fala) {
    String orig = fala.trim();
    String t = Abridor.normalizar(orig);
    SharedPreferences p = c.getSharedPreferences("jarvis", Context.MODE_PRIVATE);
    Matcher m;
    try {
      if ((m = MINHA_CIDADE.matcher(t)).find()) {
        String cidade = trecho(orig, t, m, 2);
        p.edit().putString("cidade", cidade).apply();
        return "Anotado, senhor. Sua cidade agora é " + cidade + ".";
      }
      if (NOTICIAS.matcher(t).find() && !CLIMA.matcher(t).find()) {
        m = ASSUNTO.matcher(t);
        String assunto = m.find() ? semTempo(trecho(orig, t, m, 1)) : "";
        return noticias(assunto.isEmpty() ? null : assunto);
      }
      String cidade = null;
      if ((m = CIDADE.matcher(t)).find()) {
        String achado = semTempo(trecho(orig, t, m, 1));
        boolean valida = !achado.isEmpty();
        for (String w : NAO_CIDADE) if (Abridor.normalizar(achado).equals(w)) valida = false;
        if (valida) cidade = achado;
      }
      if (cidade == null) cidade = p.getString("cidade", null);
      if (cidade == null) return "De qual cidade, senhor? Diga, por exemplo: como está o tempo em São Paulo. Ou: minha cidade é Campinas.";
      return clima(cidade, t.contains("amanha"));
    } catch (Exception e) {
      return "Não consegui buscar essa informação agora, senhor. Verifique a internet.";
    }
  }

  // Tira "amanhã", "para hoje" etc. do fim: "Paris para amanhã" vira "Paris"
  private static String semTempo(String s) {
    Matcher m = Pattern.compile("(?:^|\\s+)(?:(?:para|pra|de|do|da)\\s+)?(?:hoje|amanha|agora|essa semana|esta semana)\\b.*$")
        .matcher(Abridor.normalizar(s));
    if (m.find()) s = s.substring(0, Math.min(m.start(), s.length()));
    return s.trim();
  }

  private static String trecho(String orig, String t, Matcher m, int g) {
    if (orig.length() == t.length()) return orig.substring(m.start(g), m.end(g)).trim();
    return m.group(g).trim();
  }

  // ---------- clima ----------
  private static String clima(String cidade, boolean amanha) throws Exception {
    JSONObject geo = new JSONObject(baixar("https://geocoding-api.open-meteo.com/v1/search?count=1&language=pt&format=json&name="
        + URLEncoder.encode(cidade, "UTF-8")));
    JSONArray achados = geo.optJSONArray("results");
    if (achados == null || achados.length() == 0) return "Não encontrei a cidade " + cidade + ", senhor.";
    JSONObject lugar = achados.getJSONObject(0);
    String nome = lugar.optString("name");
    String pais = lugar.optString("country");

    JSONObject f = new JSONObject(baixar("https://api.open-meteo.com/v1/forecast?timezone=auto&forecast_days=2"
        + "&latitude=" + lugar.getDouble("latitude") + "&longitude=" + lugar.getDouble("longitude")
        + "&current=temperature_2m,apparent_temperature,weather_code"
        + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"));
    JSONObject d = f.getJSONObject("daily");
    int dia = amanha ? 1 : 0;
    long max = Math.round(d.getJSONArray("temperature_2m_max").getDouble(dia));
    long min = Math.round(d.getJSONArray("temperature_2m_min").getDouble(dia));
    JSONArray chuvas = d.optJSONArray("precipitation_probability_max");
    long chuva = chuvas == null || chuvas.isNull(dia) ? -1 : Math.round(chuvas.getDouble(dia));

    String onde = pais.isEmpty() || nome.equalsIgnoreCase(pais) ? nome : nome + ", " + pais;
    StringBuilder sb = new StringBuilder();
    if (amanha) {
      sb.append("Amanhã em ").append(onde).append(": ").append(ceu(d.getJSONArray("weather_code").getInt(1)));
    } else {
      JSONObject agora = f.getJSONObject("current");
      long temp = Math.round(agora.getDouble("temperature_2m"));
      long sensacao = Math.round(agora.getDouble("apparent_temperature"));
      sb.append("Em ").append(onde).append(", agora faz ").append(temp).append(" graus, ").append(ceu(agora.getInt("weather_code")));
      if (Math.abs(sensacao - temp) >= 3) sb.append(", com sensação de ").append(sensacao);
      sb.append(". Hoje");
    }
    sb.append(amanha ? ", " : "").append(" máxima de ").append(max).append(" e mínima de ").append(min);
    if (chuva >= 0) sb.append(", com ").append(chuva).append(" por cento de chance de chuva");
    return sb.append(", senhor.").toString().replace("  ", " ");
  }

  private static String ceu(int c) {
    if (c == 0) return "céu limpo";
    if (c == 1) return "poucas nuvens";
    if (c == 2) return "parcialmente nublado";
    if (c == 3) return "nublado";
    if (c == 45 || c == 48) return "com neblina";
    if (c >= 51 && c <= 57) return "com garoa";
    if (c == 61 || c == 80) return "com chuva fraca";
    if (c == 63 || c == 81) return "com chuva";
    if (c == 65 || c == 82) return "com chuva forte";
    if (c == 66 || c == 67) return "com chuva congelante";
    if ((c >= 71 && c <= 77) || c == 85 || c == 86) return "com neve";
    if (c >= 95) return "com trovoadas";
    return "tempo variável";
  }

  // ---------- notícias ----------
  private static String noticias(String assunto) throws Exception {
    String fim = "hl=pt-BR&gl=BR&ceid=BR:pt-419";
    String url = assunto == null ? "https://news.google.com/rss?" + fim
        : "https://news.google.com/rss/search?q=" + URLEncoder.encode(assunto, "UTF-8") + "&" + fim;
    List<String> titulos = manchetes(baixar(url), 5);
    if (titulos.isEmpty()) return "Não encontrei notícias" + (assunto == null ? "" : " sobre " + assunto) + " agora, senhor.";
    StringBuilder sb = new StringBuilder(assunto == null ? "As principais notícias, senhor. " : "Notícias sobre " + assunto + ", senhor. ");
    for (String tt : titulos) sb.append(tt).append(". ");
    return sb.toString().trim();
  }

  static List<String> manchetes(String xml, int quantas) {
    List<String> lista = new ArrayList<>();
    Matcher m = Pattern.compile("<item>.*?<title>(.*?)</title>", Pattern.DOTALL).matcher(xml);
    while (m.find() && lista.size() < quantas) {
      String tt = m.group(1).replace("<![CDATA[", "").replace("]]>", "")
          .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
          .replace("&lt;", "<").replace("&gt;", ">").trim();
      int fonte = tt.lastIndexOf(" - ");
      if (fonte > 20) tt = tt.substring(0, fonte);
      if (!tt.isEmpty()) lista.add(tt);
    }
    return lista;
  }

  private static String baixar(String endereco) throws Exception {
    HttpURLConnection c = (HttpURLConnection) new URL(endereco).openConnection();
    c.setConnectTimeout(10000);
    c.setReadTimeout(15000);
    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) JARVIS");
    StringBuilder sb = new StringBuilder();
    try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
      String linha;
      while ((linha = br.readLine()) != null) sb.append(linha).append('\n');
    } finally {
      c.disconnect();
    }
    return sb.toString();
  }
                                         }
