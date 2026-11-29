package com.jarvis.pessoal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {

    // ---------- CONFIGURAÇÕES ----------
    private static final String MODELO = "gemini-3.1-flash-lite";
    private static final int MAX_TOKENS = 2048;
    private static final String PERSONALIDADE =
        "Você é o JARVIS, assistente pessoal por voz do usuário, inspirado no assistente do "
        + "Homem de Ferro: educado, prestativo, com um leve toque de humor britânico, e chama "
        + "o usuário de senhor. Responda sempre em português do Brasil. Suas respostas serão "
        + "faladas em voz alta, então seja breve (1 a 3 frases), natural, sem listas, "
        + "markdown, emojis ou símbolos.";
    // ------------------------------------

    private static final int REQ_VOZ = 7;
    private static final int CIANO = Color.parseColor("#4FD8FF");
    private static final int FUNDO = Color.parseColor("#04080F");
    private static final int PAINEL = Color.parseColor("#0A1422");
    private static final int BORDA = Color.parseColor("#16304A");
    private static final int AZUL_USUARIO = Color.parseColor("#12324D");
    private static final String PRONTO = "Toque no reator para falar";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private TextToSpeech tts;
    private boolean ttsPronto = false;
    private JSONArray historico = new JSONArray();
    private LinearLayout conversa;
    private ScrollView rolagem;
    private TextView status;
    private EditText campo;
    private boolean ocupado = false;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        prefs = getSharedPreferences("jarvis", MODE_PRIVATE);
        tts = new TextToSpeech(this, this);
        getWindow().setStatusBarColor(FUNDO);
        getWindow().setNavigationBarColor(FUNDO);
        montarTela();
        saudar();
        if (chave().isEmpty()) {
            pedirChave();
        } else {
            ui.postDelayed(this::ouvir, 700);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (Intent.ACTION_ASSIST.equals(intent.getAction())) ouvir();
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }

    // ---------- TELA ----------
    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable fundoArredondado(int cor, int raio, int borda) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(cor);
        g.setCornerRadius(dp(raio));
        if (borda != 0) g.setStroke(dp(1), borda);
        return g;
    }

    private Button botaoPequeno(String texto, View.OnClickListener acao) {
        Button b = new Button(this);
        b.setText(texto);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor("#8FB3C9"));
        b.setTextSize(14);
        b.setBackground(fundoArredondado(Color.TRANSPARENT, 22, BORDA));
        b.setStateListAnimator(null);
        b.setOnClickListener(acao);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44));
        lp.leftMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private void montarTela() {
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(FUNDO);
        raiz.setPadding(dp(16), dp(16), dp(16), dp(12));

        LinearLayout topo = new LinearLayout(this);
        topo.setGravity(Gravity.CENTER_VERTICAL);
        TextView titulo = new TextView(this);
        titulo.setText("J.A.R.V.I.S.");
        titulo.setTextColor(Color.parseColor("#E6F6FF"));
        titulo.setTextSize(26);
        titulo.setTypeface(Typeface.DEFAULT_BOLD);
        titulo.setLetterSpacing(0.08f);
        topo.addView(titulo, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        topo.addView(botaoPequeno("Nova conversa", v -> novaConversa()));
        topo.addView(botaoPequeno("Chave", v -> pedirChave()));
        raiz.addView(topo);

        Button reator = new Button(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientRadius(dp(95));
        g.setColors(new int[]{Color.WHITE, CIANO, Color.parseColor("#0B2036")});
        g.setStroke(dp(6), CIANO);
        reator.setBackground(g);
        reator.setStateListAnimator(null);
        reator.setText("FALAR");
        reator.setTextColor(Color.parseColor("#03121C"));
        reator.setTextSize(18);
        reator.setTypeface(Typeface.DEFAULT_BOLD);
        reator.setOnClickListener(v -> ouvir());
        LinearLayout.LayoutParams lpReator = new LinearLayout.LayoutParams(dp(170), dp(170));
        lpReator.gravity = Gravity.CENTER_HORIZONTAL;
        lpReator.topMargin = dp(20);
        raiz.addView(reator, lpReator);

        status = new TextView(this);
        status.setText(PRONTO);
        status.setTextColor(CIANO);
        status.setTextSize(16);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(12), 0, dp(12));
        raiz.addView(status);

        rolagem = new ScrollView(this);
        conversa = new LinearLayout(this);
        conversa.setOrientation(LinearLayout.VERTICAL);
        rolagem.addView(conversa);
        raiz.addView(rolagem, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout barra = new LinearLayout(this);
        barra.setGravity(Gravity.CENTER_VERTICAL);
        barra.setPadding(0, dp(10), 0, 0);
        campo = new EditText(this);
        campo.setHint("Ou digite aqui…");
        campo.setHintTextColor(Color.parseColor("#6F8FA4"));
        campo.setTextColor(Color.parseColor("#E6F6FF"));
        campo.setTextSize(16);
        campo.setSingleLine(true);
        campo.setImeOptions(EditorInfo.IME_ACTION_SEND);
        campo.setPadding(dp(18), 0, dp(18), 0);
        campo.setBackground(fundoArredondado(PAINEL, 24, BORDA));
        campo.setOnEditorActionListener((v, acao, ev) -> {
            enviarCampo();
            return true;
        });
        barra.addView(campo, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button enviar = new Button(this);
        enviar.setText("Enviar");
        enviar.setAllCaps(false);
        enviar.setTextColor(Color.parseColor("#03121C"));
        enviar.setTypeface(Typeface.DEFAULT_BOLD);
        enviar.setBackground(fundoArredondado(CIANO, 24, 0));
        enviar.setStateListAnimator(null);
        enviar.setOnClickListener(v -> enviarCampo());
        LinearLayout.LayoutParams lpEnviar = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48));
        lpEnviar.leftMargin = dp(8);
        barra.addView(enviar, lpEnviar);
        raiz.addView(barra);

        setContentView(raiz);
    }

    private void balao(String texto, boolean doUsuario, boolean erro) {
        TextView tv = new TextView(this);
        tv.setText(doUsuario ? texto : "JARVIS\n" + texto);
        tv.setTextColor(Color.parseColor("#E6F6FF"));
        tv.setTextSize(16);
        tv.setMaxWidth(dp(290));
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        tv.setBackground(fundoArredondado(doUsuario ? AZUL_USUARIO : PAINEL, 14,
            doUsuario ? 0 : (erro ? Color.parseColor("#E0382F") : BORDA)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = doUsuario ? Gravity.END : Gravity.START;
        lp.topMargin = dp(8);
        conversa.addView(tv, lp);
        rolagem.post(() -> rolagem.fullScroll(View.FOCUS_DOWN));
    }

    private void setStatus(String t) {
        status.setText(t);
    }

    private void saudar() {
        balao("Olá, senhor. JARVIS online. Em que posso ajudar?", false, false);
    }

    private void novaConversa() {
        if (tts != null) tts.stop();
        historico = new JSONArray();
        conversa.removeAllViews();
        saudar();
        setStatus(PRONTO);
    }

    // ---------- CHAVE DA API ----------
    private String chave() {
        return prefs.getString("chave", "");
    }

    private void pedirChave() {
        EditText entrada = new EditText(this);
        entrada.setHint("AIza...");
        entrada.setSingleLine(true);
        entrada.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        entrada.setText(chave());
        FrameLayout caixa = new FrameLayout(this);
        caixa.setPadding(dp(20), dp(8), dp(20), 0);
        caixa.addView(entrada);
        new AlertDialog.Builder(this)
            .setTitle("Chave da API do Gemini")
            .setMessage("Crie a chave grátis em aistudio.google.com/apikey e cole aqui. Ela fica guardada só neste celular.")
            .setView(caixa)
            .setPositiveButton("Salvar", (d, w) -> {
                prefs.edit().putString("chave", entrada.getText().toString().trim()).apply();
                setStatus("Chave salva. " + PRONTO);
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    // ---------- OUVIR ----------
    private void ouvir() {
        if (ocupado) return;
        if (chave().isEmpty()) {
            pedirChave();
            return;
        }
        if (tts != null) tts.stop();
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Pode falar, senhor");
        try {
            startActivityForResult(i, REQ_VOZ);
            setStatus("Ouvindo…");
        } catch (Exception e) {
            setStatus("Reconhecimento de voz indisponível. Instale ou atualize o app Google.");
        }
    }

    @Override
    protected void onActivityResult(int pedido, int resultado, Intent dados) {
        super.onActivityResult(pedido, resultado, dados);
        if (pedido != REQ_VOZ) return;
        setStatus(PRONTO);
        if (resultado != RESULT_OK || dados == null) return;
        ArrayList<String> r = dados.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r != null && !r.isEmpty()) enviar(r.get(0));
    }

    private void enviarCampo() {
        String t = campo.getText().toString();
        if (t.trim().isEmpty() || ocupado) return;
        campo.setText("");
        enviar(t);
    }

    // ---------- PENSAR ----------
    private void enviar(String bruto) {
        final String texto = bruto.trim();
        if (texto.isEmpty() || ocupado) return;
        if (chave().isEmpty()) {
            pedirChave();
            return;
        }
        if (tts != null) tts.stop();
        balao(texto, true, false);
        try {
            historico.put(new JSONObject().put("role", "user").put("content", texto));
        } catch (JSONException ignorado) {
            return;
        }
        ocupado = true;
        setStatus("Processando…");
        final String k = chave();
        final JSONArray mensagens = recorte();
        new Thread(() -> {
            String resposta = null;
            String erro = null;
            try {
                resposta = perguntar(k, mensagens);
            } catch (UnknownHostException | SocketTimeoutException e) {
                erro = "Parece que estou sem internet, senhor.";
            } catch (Exception e) {
                erro = e.getMessage() == null ? "Tive um problema para responder." : e.getMessage();
            }
            final String r = resposta;
            final String er = erro;
            ui.post(() -> terminar(r, er));
        }).start();
    }

    private void terminar(String resposta, String erro) {
        ocupado = false;
        setStatus(PRONTO);
        if (resposta != null) {
            String fala = resposta.isEmpty() ? "Perdão, senhor, não tenho uma resposta para isso." : resposta;
            try {
                historico.put(new JSONObject().put("role", "assistant").put("content", fala));
            } catch (JSONException ignorado) {
                // segue sem guardar
            }
            balao(fala, false, false);
            falar(fala);
        } else {
            if (historico.length() > 0) historico.remove(historico.length() - 1);
            balao(erro, false, true);
        }
    }

    private JSONArray recorte() {
        int inicio = Math.max(0, historico.length() - 20);
        JSONArray saida = new JSONArray();
        for (int i = inicio; i < historico.length(); i++) {
            JSONObject m = historico.optJSONObject(i);
            if (m == null) continue;
            if (saida.length() == 0 && !"user".equals(m.optString("role"))) continue;
            saida.put(m);
        }
        return saida;
    }

    private String perguntar(String k, JSONArray mensagens) throws Exception {
        JSONArray contents = new JSONArray();
        for (int i = 0; i < mensagens.length(); i++) {
            JSONObject m = mensagens.getJSONObject(i);
            String papel = "assistant".equals(m.optString("role")) ? "model" : "user";
            JSONArray partes = new JSONArray().put(new JSONObject().put("text", m.optString("content")));
            contents.put(new JSONObject().put("role", papel).put("parts", partes));
        }
        JSONObject corpo = new JSONObject();
        corpo.put("system_instruction", new JSONObject().put("parts",
            new JSONArray().put(new JSONObject().put("text", PERSONALIDADE))));
        corpo.put("contents", contents);
        corpo.put("generationConfig", new JSONObject().put("maxOutputTokens", MAX_TOKENS));

        HttpURLConnection c = (HttpURLConnection) new URL(
            "https://generativelanguage.googleapis.com/v1beta/models/" + MODELO + ":generateContent").openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setRequestProperty("x-goog-api-key", k);
        c.setRequestProperty("content-type", "application/json");
        try (OutputStream os = c.getOutputStream()) {
            os.write(corpo.toString().getBytes(StandardCharsets.UTF_8));
        }
        int codigo = c.getResponseCode();
        String txt = ler(codigo < 300 ? c.getInputStream() : c.getErrorStream());
        c.disconnect();
        if (codigo >= 300) throw new Exception(explicar(codigo, txt));

        JSONArray candidatos = new JSONObject(txt).optJSONArray("candidates");
        if (candidatos == null || candidatos.length() == 0) return "";
        JSONObject conteudo = candidatos.getJSONObject(0).optJSONObject("content");
        if (conteudo == null) return "";
        JSONArray partes = conteudo.optJSONArray("parts");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; partes != null && i < partes.length(); i++) {
            JSONObject parte = partes.getJSONObject(i);
            if (parte.optBoolean("thought")) continue;
            sb.append(parte.optString("text"));
        }
        return sb.toString().trim();
    }

    private String ler(InputStream is) throws Exception {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String linha;
            while ((linha = br.readLine()) != null) sb.append(linha).append('\n');
        }
        return sb.toString();
    }

    private String explicar(int codigo, String txt) {
        String baixo = txt.toLowerCase(Locale.ROOT);
        if (baixo.contains("api key not valid") || baixo.contains("api_key_invalid"))
            return "Chave da API inválida. Toque em Chave e cole de novo.";
        if (codigo == 429) return "Limite grátis atingido por agora, senhor. Espere um pouco e tente de novo.";
        if (codigo == 503 || codigo == 500) return "Os servidores do Gemini estão ocupados. Tente de novo.";
        if (codigo == 403) return "Esta chave não tem permissão. Crie outra em aistudio.google.com/apikey.";
        String detalhe = "";
        try {
            detalhe = new JSONObject(txt).getJSONObject("error").optString("message");
        } catch (Exception ignorado) {
            // sem detalhe
        }
        return "Erro " + codigo + (detalhe.isEmpty() ? "" : ": " + detalhe);
    }

    // ---------- FALAR ----------
    @Override
    public void onInit(int s) {
        if (s != TextToSpeech.SUCCESS) return;
        int r = tts.setLanguage(new Locale("pt", "BR"));
        ttsPronto = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
    }

    private void falar(String texto) {
        if (ttsPronto) tts.speak(texto, TextToSpeech.QUEUE_FLUSH, null, "jarvis");
    }
          }
          
