package com.jarvis.pessoal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

// Voz do ElevenLabs para o JARVIS, com volta automática para a voz do Google
public class Voz {
  private static final String MODELO = "eleven_flash_v2_5"; // gasta metade dos créditos e responde mais rápido
  private static final Handler UI = new Handler(Looper.getMainLooper());
  private static MediaPlayer player;
  private static int pedido = 0; // ignora áudios antigos se você interromper

  interface Falha {
    void aconteceu(String motivo);
  }

  private static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("jarvis", Context.MODE_PRIVATE);
  }

  static boolean ativa(Context c) {
    return !prefs(c).getString("eleven_chave", "").isEmpty() && !prefs(c).getString("eleven_voz", "").isEmpty();
  }

  /** Baixa o áudio da fala e toca. Se der errado, chama "falhou" para usar a voz do Google. */
  static void falar(Context c, String texto, Runnable terminou, Falha falhou) {
    parar();
    final int meu = ++pedido;
    final String chave = prefs(c).getString("eleven_chave", "");
    final String voz = prefs(c).getString("eleven_voz", "");
    final String fala = texto.length() > 1000 ? texto.substring(0, 1000) : texto;
    final File arquivo = new File(c.getCacheDir(), "fala.mp3");
    new Thread(() -> {
      String erro = null;
      try {
        HttpURLConnection h = (HttpURLConnection) new URL("https://api.elevenlabs.io/v1/text-to-speech/" + voz
            + "?output_format=mp3_44100_64").openConnection();
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setConnectTimeout(10000);
        h.setReadTimeout(30000);
        h.setRequestProperty("xi-api-key", chave);
        h.setRequestProperty("Content-Type", "application/json");
        h.setRequestProperty("Accept", "audio/mpeg");
        JSONObject corpo = new JSONObject().put("text", fala).put("model_id", MODELO);
        try (OutputStream os = h.getOutputStream()) {
          os.write(corpo.toString().getBytes(StandardCharsets.UTF_8));
        }
        int codigo = h.getResponseCode();
        if (codigo >= 300) {
          String detalhe = ler(h.getErrorStream()).toLowerCase();
          erro = detalhe.contains("quota") || codigo == 402 || codigo == 429 ? "limite do mês atingido"
              : codigo == 401 ? "chave inválida"
              : codigo == 404 || detalhe.contains("voice_not_found") ? "ID da voz não encontrado"
              : "erro " + codigo;
        } else {
          try (InputStream is = h.getInputStream(); OutputStream os = new FileOutputStream(arquivo)) {
            byte[] b = new byte[8192];
            int n;
            while ((n = is.read(b)) > 0) os.write(b, 0, n);
          }
        }
        h.disconnect();
      } catch (Exception e) {
        erro = "sem conexão";
      }
      final String motivo = erro;
      UI.post(() -> {
        if (meu != pedido) return; // você interrompeu
        if (motivo != null) {
          falhou.aconteceu(motivo);
          return;
        }
        try {
          MediaPlayer mp = new MediaPlayer();
          player = mp;
          mp.setDataSource(arquivo.getAbsolutePath());
          mp.setOnCompletionListener(x -> {
            parar();
            terminou.run();
          });
          mp.prepare();
          mp.start();
        } catch (Exception e) {
          parar();
          falhou.aconteceu("não consegui tocar o áudio");
        }
      });
    }).start();
  }

  static void parar() {
    pedido++;
    if (player != null) {
      try {
        player.stop();
      } catch (Exception ignorado) {
        // já tinha parado
      }
      player.release();
      player = null;
    }
  }

  private static String ler(InputStream is) {
    if (is == null) return "";
    StringBuilder sb = new StringBuilder();
    try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
      String linha;
      while ((linha = br.readLine()) != null) sb.append(linha);
    } catch (Exception ignorado) {
      // sem detalhe
    }
    return sb.toString();
  }

  /** Tela para colar a chave e o ID da voz do ElevenLabs. */
  static void configurar(Activity a) {
    int p = Math.round(20 * a.getResources().getDisplayMetrics().density);
    LinearLayout caixa = new LinearLayout(a);
    caixa.setOrientation(LinearLayout.VERTICAL);
    caixa.setPadding(p, p / 2, p, 0);
    EditText chave = new EditText(a);
    chave.setHint("Chave da API (sk_...)");
    chave.setSingleLine(true);
    chave.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
    chave.setText(prefs(a).getString("eleven_chave", ""));
    EditText voz = new EditText(a);
    voz.setHint("ID da voz (Voice ID)");
    voz.setSingleLine(true);
    voz.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
    voz.setText(prefs(a).getString("eleven_voz", ""));
    caixa.addView(chave);
    caixa.addView(voz);
    new AlertDialog.Builder(a)
        .setTitle("Voz do ElevenLabs")
        .setMessage("No site elevenlabs.io: a chave fica em Developers → API Keys. O ID aparece em My Voices, "
            + "no menu ⋯ da sua voz → Copy voice ID. Deixe tudo em branco para voltar à voz do Google.")
        .setView(caixa)
        .setPositiveButton("Salvar", (d, w) -> prefs(a).edit()
            .putString("eleven_chave", chave.getText().toString().trim())
            .putString("eleven_voz", voz.getText().toString().trim())
            .apply())
        .setNegativeButton("Cancelar", null)
        .show();
  }
}
