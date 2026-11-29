package com.jarvis.pessoal;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Localização: "onde eu estou?", "manda minha localização", "salva este lugar como casa", "me leva para casa"
public class Localizacao {
  private static final Locale BR = new Locale("pt", "BR");
  private static final String J = "^(?:jarvis[,\\s]+)?(?:por favor[,\\s]+)?";

  private static final Pattern ONDE = Pattern.compile(
      "\\b(onde (eu )?(estou|to|me encontro)|qual (e )?(o )?meu endereco|minha localizacao atual|em que (rua|bairro|cidade) (eu )?(estou|to))\\b");
  private static final Pattern MANDAR = Pattern.compile(
      "\\b(?:manda|mande|envia|envie|compartilha|compartilhe)\\s+(?:a\\s+)?minha localizacao(?:\\s+(?:pro|pra|para|ao|a)\\s+(?:o |a )?(.+?))?[.!?]*$");
  private static final Pattern SALVAR = Pattern.compile(
      "\\b(?:salva|salve|grava|grave|guarda|guarde)\\s+(?:este|esse|o|a)?\\s*(?:lugar|local|endereco)\\s+como\\s+(?:minha |meu |o |a )?(.+?)[.!?]*$");
  private static final Pattern AQUI = Pattern.compile("^(?:jarvis[,\\s]+)?aqui e (?:a |o )?(?:minha |meu )(.+?)[.!?]*$");
  private static final Pattern IR = Pattern.compile(J
      + "(?:me leva|me leve|leva-me|navega|navegar|rota|como (?:eu )?chego)\\s+(?:ate|para|pra|pro|em|no|na|ao|a)\\s+(?:o |a |minha |meu )*(.+?)[.!?]*$");

  private static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("jarvis", Context.MODE_PRIVATE);
  }

  /** Rápido, sem internet: diz se a frase é sobre localização. */
  static boolean reconhece(Context c, String fala) {
    String t = Abridor.normalizar(fala);
    if (ONDE.matcher(t).find() || MANDAR.matcher(t).find() || SALVAR.matcher(t).find() || AQUI.matcher(t).find()) return true;
    Matcher m = IR.matcher(t);
    return m.find() && lugar(c, m.group(1).trim()) != null;
  }

  /** Pede a permissão de localização se ainda não tiver. Rode na tela. */
  static boolean semPermissao(Activity a) {
    if (a.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        || a.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) return false;
    a.requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 7);
    return true;
  }

  /** Faz o pedido. Rode fora da tela (em outra thread). */
  static String responder(Context c, String fala) {
    String t = Abridor.normalizar(fala.trim());
    Matcher m = IR.matcher(t);
    if (m.find()) {
      double[] l = lugar(c, m.group(1).trim());
      if (l != null) {
        abrir(c, new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=" + l[0] + "," + l[1])));
        return "Traçando a rota até " + m.group(1).trim() + ", senhor.";
      }
    }
    Location aqui = local(c);
    if (aqui == null) return "Não consegui pegar sua localização, senhor. Ative a localização do celular e tente de novo.";
    String link = String.format(Locale.ROOT, "https://maps.google.com/?q=%.6f,%.6f", aqui.getLatitude(), aqui.getLongitude());

    if ((m = SALVAR.matcher(t)).find() || (m = AQUI.matcher(t)).find()) {
      String nome = m.group(1).trim();
      salvar(c, nome, aqui);
      return "Pronto, senhor. Salvei este lugar como " + nome + ". Quando quiser, diga: me leva para " + nome + ".";
    }
    if ((m = MANDAR.matcher(t)).find()) {
      String texto = "Minha localização agora: " + link;
      String nome = m.group(1) == null ? null : m.group(1).trim();
      if (nome != null) {
        String r = AvisoService.responder(c, nome, texto);
        if (r.startsWith("Respondido")) return "Enviei sua localização para " + nome + ", senhor.";
      }
      Intent envio = new Intent(Intent.ACTION_SEND);
      envio.setType("text/plain");
      envio.putExtra(Intent.EXTRA_TEXT, texto);
      abrir(c, Intent.createChooser(envio, "Enviar localização"));
      return "Abri o compartilhamento, senhor. É só escolher para quem enviar.";
    }
    return "Senhor, você está em " + endereco(c, aqui) + ".";
  }

  // ---------- lugares salvos ----------
  private static void salvar(Context c, String nome, Location l) {
    StringBuilder sb = new StringBuilder();
    String atual = prefs(c).getString("lugares", "");
    if (!atual.isEmpty()) {
      for (String linha : atual.split("\n")) if (!linha.startsWith(nome + "\t")) sb.append(linha).append('\n');
    }
    sb.append(nome).append('\t').append(l.getLatitude()).append('\t').append(l.getLongitude());
    prefs(c).edit().putString("lugares", sb.toString().trim()).apply();
  }

  private static double[] lugar(Context c, String nome) {
    String atual = prefs(c).getString("lugares", "");
    if (atual.isEmpty()) return null;
    for (String linha : atual.split("\n")) {
      String[] p = linha.split("\t");
      if (p.length == 3 && p[0].equals(nome)) {
        try {
          return new double[]{Double.parseDouble(p[1]), Double.parseDouble(p[2])};
        } catch (NumberFormatException e) {
          return null;
        }
      }
    }
    return null;
  }

  // ---------- GPS e endereço ----------
  private static Location local(Context c) {
    LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
    if (lm == null) return null;
    Location melhor = null;
    try {
      for (String p : lm.getProviders(true)) {
        Location l = lm.getLastKnownLocation(p);
        if (l != null && (melhor == null || l.getTime() > melhor.getTime())) melhor = l;
      }
      if (melhor != null && System.currentTimeMillis() - melhor.getTime() < 2 * 60000L) return melhor;
      if (Build.VERSION.SDK_INT >= 30) {
        String fonte = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ? LocationManager.NETWORK_PROVIDER
            : LocationManager.GPS_PROVIDER;
        CountDownLatch espera = new CountDownLatch(1);
        Location[] nova = new Location[1];
        lm.getCurrentLocation(fonte, null, Runnable::run, l -> {
          nova[0] = l;
          espera.countDown();
        });
        espera.await(15, TimeUnit.SECONDS);
        if (nova[0] != null) return nova[0];
      }
    } catch (Exception e) {
      // sem permissão ou localização desligada
    }
    return melhor;
  }

  private static String endereco(Context c, Location l) {
    try {
      if (Geocoder.isPresent()) {
        List<Address> r = new Geocoder(c, BR).getFromLocation(l.getLatitude(), l.getLongitude(), 1);
        if (r != null && !r.isEmpty()) {
          Address a = r.get(0);
          StringBuilder sb = new StringBuilder();
          if (a.getThoroughfare() != null) {
            sb.append(a.getThoroughfare());
            if (a.getSubThoroughfare() != null) sb.append(", ").append(a.getSubThoroughfare());
          }
          if (a.getSubLocality() != null) sb.append(sb.length() > 0 ? ", bairro " : "bairro ").append(a.getSubLocality());
          String cidade = a.getLocality() != null ? a.getLocality() : a.getSubAdminArea();
          if (cidade != null) sb.append(sb.length() > 0 ? ", " : "").append(cidade);
          if (sb.length() > 0) return sb.toString();
          if (a.getAddressLine(0) != null) return a.getAddressLine(0);
        }
      }
    } catch (Exception e) {
      // sem internet para achar o endereço
    }
    return String.format(BR, "latitude %.4f, longitude %.4f", l.getLatitude(), l.getLongitude());
  }

  private static void abrir(Context c, Intent i) {
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    c.startActivity(i);
  }
}
