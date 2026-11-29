package com.jarvis.pessoal;

import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.KeyEvent;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Música: "toca Coldplay no Spotify", "pausa", "próxima", "que música é essa?"
public class Musica {
  private static final String SPOTIFY = "com.spotify.music";
  private static final String J = "^(?:jarvis[,\\s]+)?(?:por favor[,\\s]+)?";

  private static final Pattern TOCAR = Pattern.compile(J
      + "(?:toca|toque|tocar|play|bota pra tocar|coloca pra tocar|poe pra tocar)\\s+(?:a |o |as |os |uma |um )?"
      + "(?:musica |musicas |playlist |album |cancao )?(?:do |da |de |dos |das )?(.+?)(?:\\s+no spotify)?[.!?]*$");
  private static final Pattern NO_SPOTIFY = Pattern.compile(J
      + "(?:coloca|coloque|bota|bote|poe|ponha|abre|abra|pesquisa|procura|busca)\\s+(?:a |o |as |os )?(?:musica |playlist |album )?(?:do |da |de )?(.+?)\\s+no spotify[.!?]*$");
  private static final Pattern PAUSAR = Pattern.compile(J + "(pausa|pause|pausar|para a musica|pare a musica|parar a musica|para de tocar|silencio)\\b.*");
  private static final Pattern CONTINUAR = Pattern.compile(J + "(continua|continue|continuar|despausa|volta a tocar|retoma|retome|solta a musica|play)[.!?]*$");
  private static final Pattern PROXIMA = Pattern.compile(J + "(proxima|pula|pule|pular|passa|passe|avanca|avance)\\b.*(musica|faixa)?.*");
  private static final Pattern ANTERIOR = Pattern.compile(J + "(musica anterior|anterior|volta a musica|volta uma musica|faixa anterior)[.!?]*$");
  private static final Pattern QUAL = Pattern.compile("\\b(que musica (e essa|e esta|esta tocando|ta tocando)|qual (e )?(a )?musica|quem canta (essa|isso))\\b");
  private static final Pattern GENERICA = Pattern.compile("^(uma |alguma )?(musica|musicas|som|spotify)$");

  /** Devolve a resposta falada se era um pedido de música; senão, null. */
  static String tentar(Context c, String fala) {
    String orig = fala.trim();
    String t = Abridor.normalizar(orig);
    if (t.contains("youtube")) return null; // fica com o comando do YouTube
    Matcher m;
    if (QUAL.matcher(t).find()) return qual(c);
    if (PAUSAR.matcher(t).find()) return controlar(c, KeyEvent.KEYCODE_MEDIA_PAUSE, "Música pausada, senhor.");
    if (CONTINUAR.matcher(t).find()) return controlar(c, KeyEvent.KEYCODE_MEDIA_PLAY, "Continuando, senhor.");
    if (ANTERIOR.matcher(t).find()) return controlar(c, KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Voltando a música, senhor.");
    if (PROXIMA.matcher(t).find() && t.matches(".*\\b(musica|faixa|proxima)\\b.*"))
      return controlar(c, KeyEvent.KEYCODE_MEDIA_NEXT, "Próxima música, senhor.");
    if ((m = NO_SPOTIFY.matcher(t)).find() || (m = TOCAR.matcher(t)).find()) {
      String q = trecho(orig, t, m, 1);
      if (GENERICA.matcher(Abridor.normalizar(q)).find()) return controlar(c, KeyEvent.KEYCODE_MEDIA_PLAY, "Tocando, senhor.");
      return tocar(c, q);
    }
    return null;
  }

  private static String trecho(String orig, String t, Matcher m, int g) {
    if (orig.length() == t.length()) return orig.substring(m.start(g), m.end(g)).trim();
    return m.group(g).trim();
  }

  // Pede para o Spotify tocar o que foi falado
  private static String tocar(Context c, String q) {
    try {
      Intent i = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH);
      i.setPackage(SPOTIFY);
      i.putExtra(SearchManager.QUERY, q);
      i.putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*");
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      c.startActivity(i);
      return "Tocando " + q + " no Spotify, senhor.";
    } catch (Exception e) {
      try {
        Intent busca = new Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(q)));
        busca.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(busca);
        return "Abri a busca por " + q + " no Spotify, senhor.";
      } catch (Exception e2) {
        return "Não encontrei o Spotify neste celular, senhor.";
      }
    }
  }

  // O player que está tocando agora (de preferência o Spotify)
  private static MediaController player(Context c) {
    try {
      MediaSessionManager msm = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
      List<MediaController> lista = msm.getActiveSessions(new ComponentName(c, AvisoService.class));
      if (lista == null || lista.isEmpty()) return null;
      for (MediaController mc : lista) if (SPOTIFY.equals(mc.getPackageName())) return mc;
      return lista.get(0);
    } catch (Exception e) {
      return null; // sem acesso a notificações
    }
  }

  private static String controlar(Context c, int tecla, String resposta) {
    MediaController mc = player(c);
    if (mc != null) {
      MediaController.TransportControls tc = mc.getTransportControls();
      if (tecla == KeyEvent.KEYCODE_MEDIA_PAUSE) tc.pause();
      else if (tecla == KeyEvent.KEYCODE_MEDIA_PLAY) tc.play();
      else if (tecla == KeyEvent.KEYCODE_MEDIA_NEXT) tc.skipToNext();
      else tc.skipToPrevious();
      return resposta;
    }
    // plano B: aperta o "botão de mídia", como um fone faria
    AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
    if (am == null) return "Não consegui controlar a música, senhor.";
    long agora = SystemClock.uptimeMillis();
    am.dispatchMediaKeyEvent(new KeyEvent(agora, agora, KeyEvent.ACTION_DOWN, tecla, 0));
    am.dispatchMediaKeyEvent(new KeyEvent(agora, agora, KeyEvent.ACTION_UP, tecla, 0));
    return resposta;
  }

  private static String qual(Context c) {
    MediaController mc = player(c);
    MediaMetadata md = mc == null ? null : mc.getMetadata();
    if (md == null) return "Não tem nenhuma música tocando agora, senhor.";
    String titulo = md.getString(MediaMetadata.METADATA_KEY_TITLE);
    String artista = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
    if (titulo == null) return "Não consegui ver o nome da música, senhor.";
    return "Está tocando " + titulo + (artista == null ? "" : ", de " + artista) + ", senhor.";
  }
      }
