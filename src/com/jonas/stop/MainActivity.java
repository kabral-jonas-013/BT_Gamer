package com.jonas.stop;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;

public class MainActivity extends Activity {
    private static final UUID UUID_JOGO = UUID.fromString("7d3a2f10-8b6c-4d2a-9e51-1a2b3c4d5e6f");
    private final Sala sala = new Sala();
    private TextView status;
    private WebView web;
    private BluetoothAdapter bluetooth;
    private volatile boolean souHost = true;
    private volatile String estadoConexao = "nenhuma"; // nenhuma|criada|conectando|conectado|falhou
    private volatile boolean rodando = true;
    private final List<PrintWriter> clientes = Collections.synchronizedList(new ArrayList<PrintWriter>());
    private BluetoothSocket socketCliente;
    private PrintWriter saidaCliente;
    private volatile String ultimoEstado = "{\"fase\":\"aguardando\",\"letra\":\"?\",\"rodada\":0,\"rodadas\":5,\"tempoRestante\":0,\"motivo\":\"\",\"categorias\":[],\"jogadores\":[]}";
    private volatile String ultimoId = "";
    private final List<BluetoothDevice> encontrados = new ArrayList<>();
    private volatile String atualizacaoVersao = "", atualizacaoUrl = "";
    private BroadcastReceiver receptor;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        bluetooth = BluetoothAdapter.getDefaultAdapter();
        pedirPermissoes();
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(0xFF0B0B0F);
        status = new TextView(this);
        status.setText("Games BT: hub de jogos por Bluetooth. crie a sala neste celular ou entre na sala de outro. Sem Wi-Fi e sem internet.");
        status.setPadding(24, 16, 24, 8); status.setTextSize(16); status.setTextColor(0xFFFFFFFF);
        status.setVisibility(android.view.View.GONE); raiz.addView(status);
        LinearLayout botoes = new LinearLayout(this);
        Button criar = new Button(this); criar.setText("Criar sala Bluetooth");
        Button entrar = new Button(this); entrar.setText("Entrar em sala Bluetooth");
        for (Button botao : new Button[]{criar, entrar}) {
            botao.setBackgroundColor(0xFFFF6B00); botao.setTextColor(0xFF0B0B0F); botao.setTextSize(16);
        }
        botoes.addView(criar, new LinearLayout.LayoutParams(0, -2, 1));
        botoes.addView(entrar, new LinearLayout.LayoutParams(0, -2, 1));
        botoes.setVisibility(android.view.View.GONE); raiz.addView(botoes);
        web = new WebView(this);
        WebSettings s = web.getSettings(); s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        web.addJavascriptInterface(new Ponte(), "AndroidBridge");
        raiz.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(raiz);
        criar.setOnClickListener(new android.view.View.OnClickListener(){ public void onClick(android.view.View v){ criarSala(); } });
        entrar.setOnClickListener(new android.view.View.OnClickListener(){ public void onClick(android.view.View v){ procurarSalas(); } });
        web.loadUrl("file:///android_asset/game.html?host=1");
        verificarAtualizacao();
    }

    void baixarAtualizacao(String url, String versao) {
        try {
            android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            android.app.DownloadManager.Request req = new android.app.DownloadManager.Request(android.net.Uri.parse(url));
            req.setTitle("Games BT " + versao);
            req.setDescription("Baixando atualização");
            req.setMimeType("application/vnd.android.package-archive");
            req.setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, "games-bt-" + versao + ".apk");
            final long idDownload = dm.enqueue(req);
            status.setText("Baixando a atualização " + versao + ". Quando terminar, toque na notificação para instalar.");
            registerReceiver(new BroadcastReceiver() {
                public void onReceive(android.content.Context ctx, Intent intent) {
                    if (intent.getLongExtra(android.app.DownloadManager.EXTRA_DOWNLOAD_ID, -1) != idDownload) return;
                    try {
                        android.app.DownloadManager.Query q = new android.app.DownloadManager.Query().setFilterById(idDownload);
                        android.database.Cursor c = dm.query(q);
                        if (c != null && c.moveToFirst()) {
                            String uri = c.getString(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_LOCAL_URI));
                            Intent instalar = new Intent(Intent.ACTION_VIEW);
                            instalar.setDataAndType(android.net.Uri.parse(uri), "application/vnd.android.package-archive");
                            instalar.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(instalar);
                        }
                        if (c != null) c.close();
                    } catch (Exception e) {
                        status.setText("Download concluído na pasta Downloads: games-bt-" + versao + ".apk. Toque no arquivo para instalar.");
                    }
                }
            }, new android.content.IntentFilter(android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE));
        } catch (Exception e) {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)));
        }
    }

    private void verificarAtualizacao() {
        new Thread(new Runnable(){ public void run(){
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("https://api.github.com/repos/kabral-jonas-013/BT_Gamer/releases/latest").openConnection();
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setConnectTimeout(6000); c.setReadTimeout(6000);
                if (c.getResponseCode() != 200) return;
                BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder(); String linha;
                while ((linha = in.readLine()) != null) sb.append(linha);
                JSONObject rel = new JSONObject(sb.toString());
                String tag = rel.optString("tag_name", "").replace("v", "").trim();
                String[] partes = tag.split("\\.");
                int maior = partes.length > 0 ? Integer.parseInt(partes[0]) : 0;
                int menor = partes.length > 1 ? Integer.parseInt(partes[1]) : 0;
                int correcao = partes.length > 2 ? Integer.parseInt(partes[2]) : 0;
                int versaoNova = maior * 10000 + menor * 100 + correcao;
                int versaoAtual = 30200; // 3.2.0
                if (versaoNova <= versaoAtual) return;
                JSONArray assets = rel.optJSONArray("assets");
                String urlApk = "";
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name", "").endsWith(".apk")) urlApk = a.optString("browser_download_url", "");
                }
                if (urlApk.isEmpty()) return;
                final String url = urlApk; final String versao = tag;
                atualizacaoVersao = versao; atualizacaoUrl = url;
            } catch (Exception ignored) {}
        } }).start();
    }

    @Override protected void onDestroy() {
        rodando = false;
        try { if (receptor != null) unregisterReceiver(receptor); } catch (Exception ignored) {}
        try { if (socketCliente != null) socketCliente.close(); } catch (Exception ignored) {}
        super.onDestroy();
    }

    private void pedirPermissoes() {
        if (Build.VERSION.SDK_INT >= 31) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION}, 10);
        } else if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 10);
        }
    }

    private boolean bluetoothPronto() {
        if (bluetooth == null) { mostrarStatus("Este aparelho não tem Bluetooth."); return false; }
        if (!bluetooth.isEnabled()) {
            startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            mostrarStatus("Ative o Bluetooth e toque de novo.");
            return false;
        }
        return true;
    }

    @Override public void onBackPressed() {
        web.evaluateJavascript("(function(){return window.voltarCelular?voltarCelular():false})()",
            new android.webkit.ValueCallback<String>() {
                public void onReceiveValue(String v) {
                    if (!"true".equals(v)) finish();
                }
            });
    }

    private void mostrarStatus(final String texto) {
        runOnUiThread(new Runnable(){ public void run(){ status.setText(texto); } });
    }

    private void criarSala() {
        if (!bluetoothPronto()) return;
        souHost = true; estadoConexao = "criada";
        web.loadUrl("file:///android_asset/game.html?host=1");
        Intent visivel = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
        visivel.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
        startActivity(visivel);
        mostrarStatus("Sala Bluetooth aberta neste celular. Os outros tocam em Entrar em sala Bluetooth e escolhem este aparelho.");
        new Thread(new Runnable(){ public void run(){ servidorBluetooth(); } }).start();
        new Thread(new Runnable(){ public void run(){ transmitirEstados(); } }).start();
    }

    private void servidorBluetooth() {
        try {
            BluetoothServerSocket server = bluetooth.listenUsingRfcommWithServiceRecord("GamesBT", UUID_JOGO);
            while (rodando && souHost) {
                BluetoothSocket socket = server.accept();
                if (clientes.size() >= 7) { socket.close(); continue; }
                new Thread(new Runnable(){ public void run(){ atenderCliente(socket); } }).start();
            }
        } catch (Exception e) {
            mostrarStatus("Não consegui abrir a sala Bluetooth: " + e.getMessage());
        }
    }

    private void atenderCliente(BluetoothSocket socket) {
        PrintWriter saida = null;
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            saida = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
            clientes.add(saida);
            enviarEstado(saida);
            String linha;
            while (rodando && (linha = in.readLine()) != null) {
                JSONObject msg = new JSONObject(linha);
                String caminho = msg.optString("caminho");
                JSONObject dados = msg.optJSONObject("dados");
                if (dados == null) dados = new JSONObject();
                JSONObject resposta = aplicar(caminho, dados);
                JSONObject pacote = new JSONObject();
                pacote.put("tipo", "resposta"); pacote.put("dados", resposta);
                saida.println(pacote.toString());
                transmitirAgora();
            }
        } catch (Exception ignored) {
        } finally {
            if (saida != null) clientes.remove(saida);
            try { socket.close(); } catch (Exception ignored) {}
        }
    }

    private void transmitirEstados() {
        while (rodando && souHost) {
            transmitirAgora();
            try { Thread.sleep(700); } catch (Exception ignored) {}
        }
    }

    private void transmitirAgora() {
        synchronized (clientes) {
            for (PrintWriter saida : new ArrayList<PrintWriter>(clientes)) enviarEstado(saida);
        }
    }

    private void enviarEstado(PrintWriter saida) {
        try {
            JSONObject pacote = new JSONObject();
            pacote.put("tipo", "estado"); pacote.put("dados", sala.estado());
            saida.println(pacote.toString());
        } catch (Exception ignored) {}
    }

    private void procurarSalas() {
        if (!bluetoothPronto()) return;
        souHost = false;
        encontrados.clear();
        try {
            Set<BluetoothDevice> pareados = bluetooth.getBondedDevices();
            if (pareados != null) encontrados.addAll(pareados);
        } catch (Exception ignored) {}
        mostrarStatus("Procurando salas Bluetooth por perto…");
        if (receptor == null) {
            receptor = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent intent) {
                    if (BluetoothDevice.ACTION_FOUND.equals(intent.getAction())) {
                        BluetoothDevice d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                        if (d != null && !encontrados.contains(d)) encontrados.add(d);
                    }
                }
            };
            registerReceiver(receptor, new IntentFilter(BluetoothDevice.ACTION_FOUND));
        }
        try { if (bluetooth.isDiscovering()) bluetooth.cancelDiscovery(); bluetooth.startDiscovery(); } catch (Exception ignored) {}
        web.postDelayed(new Runnable(){ public void run(){ mostrarAparelhos(); } }, 5000);
    }

    private void mostrarAparelhos() { mostrarStatus("Escolha o celular anfitrião na lista."); }

    private void conectar(final BluetoothDevice aparelho) {
        estadoConexao = "conectando";
        mostrarStatus("Conectando ao anfitrião…");
        new Thread(new Runnable(){ public void run(){
            try {
                try { bluetooth.cancelDiscovery(); } catch (Exception ignored) {}
                socketCliente = aparelho.createRfcommSocketToServiceRecord(UUID_JOGO);
                socketCliente.connect();
                saidaCliente = new PrintWriter(new OutputStreamWriter(socketCliente.getOutputStream(), StandardCharsets.UTF_8), true);
                estadoConexao = "conectado";
                mostrarStatus("Conectado. Entre com seu nome e aguarde o anfitrião iniciar.");
                BufferedReader in = new BufferedReader(new InputStreamReader(socketCliente.getInputStream(), StandardCharsets.UTF_8));
                String linha;
                while (rodando && (linha = in.readLine()) != null) {
                    JSONObject pacote = new JSONObject(linha);
                    JSONObject dados = pacote.optJSONObject("dados");
                    if (dados == null) continue;
                    if ("estado".equals(pacote.optString("tipo"))) ultimoEstado = dados.toString();
                    if ("resposta".equals(pacote.optString("tipo")) && dados.has("id")) ultimoId = dados.optString("id");
                }
            } catch (Exception e) {
                estadoConexao = "falhou";
                mostrarStatus("Não consegui conectar. Confira se a sala está aberta no outro celular e tente de novo.");
            }
        } }).start();
    }

    private JSONObject aplicar(String caminho, JSONObject dados) throws Exception {
        if ("/state".equals(caminho)) return sala.estado();
        if ("/join".equals(caminho)) return sala.entrar(dados);
        if ("/start".equals(caminho)) return sala.iniciar(dados);
        if ("/answer".equals(caminho)) return sala.responder(dados);
        if ("/stop".equals(caminho)) return sala.parar(dados);
        if ("/next".equals(caminho)) return sala.proxima();
        if ("/judge".equals(caminho)) return sala.julgar(dados);
        if ("/confirm".equals(caminho)) return sala.confirmar(dados);
        if ("/ready".equals(caminho)) return sala.pronto(dados);
        if ("/reset".equals(caminho)) return sala.reiniciar();
        if ("/traco".equals(caminho)) return sala.traco(dados);
        if ("/boneco".equals(caminho)) return sala.boneco(dados);
        if ("/tiro".equals(caminho)) return sala.tiro(dados);
        if ("/letra".equals(caminho)) return sala.letraForca(dados);
        if ("/nextForca".equals(caminho)) return sala.proximaForca();
        if ("/sair".equals(caminho)) return sala.sair(dados);
        if ("/xadrez".equals(caminho)) return sala.moverXadrez(dados);
        return new JSONObject().put("ok", false);
    }

    public class Ponte {
        @JavascriptInterface public void pesquisar(String consulta) {
            try {
                String url = "https://www.google.com/search?q=" + java.net.URLEncoder.encode(consulta, "UTF-8");
                Intent intent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
                startActivity(intent);
            } catch (Exception ignored) {}
        }
        @JavascriptInterface public String conexaoHtml() {
            try { return new JSONObject().put("estado", estadoConexao).put("host", souHost).put("clientes", clientes.size()).toString(); }
            catch (Exception e) { return "{}"; }
        }
        @JavascriptInterface public void criarSalaHtml() { runOnUiThread(new Runnable(){ public void run(){ criarSala(); } }); }
        @JavascriptInterface public void procurarSalasHtml() { runOnUiThread(new Runnable(){ public void run(){ procurarSalas(); } }); }
        @JavascriptInterface public String aparelhosHtml() {
            try {
                JSONArray arr = new JSONArray();
                for (BluetoothDevice d : encontrados) {
                    JSONObject o = new JSONObject();
                    String nome = "Celular";
                    try { nome = d.getName() == null ? "Celular" : d.getName(); } catch (Exception ignored) {}
                    o.put("nome", nome); o.put("endereco", d.getAddress());
                    arr.put(o);
                }
                return arr.toString();
            } catch (Exception e) { return "[]"; }
        }
        @JavascriptInterface public void conectarHtml(final String endereco) {
            for (BluetoothDevice d : encontrados) if (d.getAddress().equals(endereco)) { conectar(d); return; }
        }
        @JavascriptInterface public String atualizacaoHtml() {
            try { return new JSONObject().put("versao", atualizacaoVersao).put("url", atualizacaoUrl).toString(); }
            catch (Exception e) { return "{}"; }
        }
        @JavascriptInterface public void baixarHtml(final String url, final String versao) {
            runOnUiThread(new Runnable(){ public void run(){ baixarAtualizacao(url, versao); } });
        }
        @JavascriptInterface public String acao(String caminho, String dadosTexto) {
            try {
                JSONObject dados = dadosTexto == null || dadosTexto.isEmpty() ? new JSONObject() : new JSONObject(dadosTexto);
                if (souHost) {
                    JSONObject resposta = aplicar(caminho, dados);
                    transmitirAgora();
                    return resposta.toString();
                }
                if ("/state".equals(caminho)) return ultimoEstado;
                if (saidaCliente == null) return "{\"ok\":false,\"erro\":\"sem conexao\"}";
                JSONObject msg = new JSONObject();
                msg.put("caminho", caminho); msg.put("dados", dados);
                saidaCliente.println(msg.toString());
                if ("/join".equals(caminho)) {
                    for (int i = 0; i < 20 && ultimoId.isEmpty(); i++) Thread.sleep(100);
                    return new JSONObject().put("ok", !ultimoId.isEmpty()).put("id", ultimoId).toString();
                }
                return "{\"ok\":true}";
            } catch (Exception e) {
                return "{\"ok\":false}";
            }
        }
    }
}
