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
    private volatile boolean rodando = true;
    private final List<PrintWriter> clientes = Collections.synchronizedList(new ArrayList<PrintWriter>());
    private BluetoothSocket socketCliente;
    private PrintWriter saidaCliente;
    private volatile String ultimoEstado = "{\"fase\":\"aguardando\",\"letra\":\"?\",\"rodada\":0,\"rodadas\":5,\"tempoRestante\":0,\"motivo\":\"\",\"categorias\":[],\"jogadores\":[]}";
    private volatile String ultimoId = "";
    private final List<BluetoothDevice> encontrados = new ArrayList<>();
    private BroadcastReceiver receptor;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        bluetooth = BluetoothAdapter.getDefaultAdapter();
        pedirPermissoes();
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(this);
        status.setText("Games BT: hub de jogos por Bluetooth. crie a sala neste celular ou entre na sala de outro. Sem Wi-Fi e sem internet.");
        status.setPadding(24, 16, 24, 8); status.setTextSize(16);
        raiz.addView(status);
        LinearLayout botoes = new LinearLayout(this);
        Button criar = new Button(this); criar.setText("Criar sala Bluetooth");
        Button entrar = new Button(this); entrar.setText("Entrar em sala Bluetooth");
        botoes.addView(criar, new LinearLayout.LayoutParams(0, -2, 1));
        botoes.addView(entrar, new LinearLayout.LayoutParams(0, -2, 1));
        raiz.addView(botoes);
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
                int versaoNova = maior * 100 + menor;
                int versaoAtual = 109; // 1.9
                if (versaoNova <= versaoAtual) return;
                JSONArray assets = rel.optJSONArray("assets");
                String urlApk = "";
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name", "").endsWith(".apk")) urlApk = a.optString("browser_download_url", "");
                }
                if (urlApk.isEmpty()) return;
                final String url = urlApk; final String versao = tag;
                runOnUiThread(new Runnable(){ public void run(){
                    new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Nova versão disponível")
                        .setMessage("Saiu a versão " + versao + " do Games BT. Quer baixar e atualizar agora?")
                        .setPositiveButton("Atualizar", new DialogInterface.OnClickListener(){
                            public void onClick(DialogInterface d, int w){
                                baixarAtualizacao(url, versao);
                            }
                        })
                        .setNegativeButton("Agora não", null)
                        .show();
                }});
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

    private void mostrarStatus(final String texto) {
        runOnUiThread(new Runnable(){ public void run(){ status.setText(texto); } });
    }

    private void criarSala() {
        if (!bluetoothPronto()) return;
        souHost = true;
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
        web.loadUrl("file:///android_asset/game.html?host=0");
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

    private void mostrarAparelhos() {
        if (encontrados.isEmpty()) { mostrarStatus("Nenhum celular encontrado. Confira se a sala foi criada e o Bluetooth está visível."); return; }
        final CharSequence[] nomes = new CharSequence[encontrados.size()];
        for (int i = 0; i < encontrados.size(); i++) {
            BluetoothDevice d = encontrados.get(i);
            String nome = "Celular";
            try { nome = d.getName() == null ? "Celular" : d.getName(); } catch (Exception ignored) {}
            nomes[i] = nome + "\n" + d.getAddress();
        }
        new AlertDialog.Builder(this).setTitle("Escolha o celular anfitrião").setItems(nomes, new DialogInterface.OnClickListener(){
            public void onClick(DialogInterface dialog, int which){ conectar(encontrados.get(which)); }
        }).show();
    }

    private void conectar(final BluetoothDevice aparelho) {
        mostrarStatus("Conectando ao anfitrião…");
        new Thread(new Runnable(){ public void run(){
            try {
                try { bluetooth.cancelDiscovery(); } catch (Exception ignored) {}
                socketCliente = aparelho.createRfcommSocketToServiceRecord(UUID_JOGO);
                socketCliente.connect();
                saidaCliente = new PrintWriter(new OutputStreamWriter(socketCliente.getOutputStream(), StandardCharsets.UTF_8), true);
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

    static class Jogador {
        String id, nome, cor = "#a855f7"; int pontos; List<String> respostas = new ArrayList<>(); List<Integer> pontosRodada = new ArrayList<>();
        Jogador(String id, String nome) { this.id = id; this.nome = nome; }
    }

    static class Sala {
        String fase = "aguardando", letra = "?", motivo = "", stopPor = "", jogoAtual = "stop";
        int pontoX = 6, pontoY = 6, vezIdx = 0; boolean passarVezPonto = false;
        Map<String,String> linhasH = new HashMap<>(), linhasV = new HashMap<>();
        Map<String,String> donosQuadrado = new HashMap<>();
        int qtdBonecos = 6;
        Map<String, List<double[]>> bonecos = new HashMap<>();
        Map<String, List<Boolean>> bonecosVivos = new HashMap<>();
        List<JSONObject> tiros = new ArrayList<>();
        String palavraForca = "", categoriaForca = "", vencedorForca = "";
        Set<String> letrasChutadas = new HashSet<>();
        Map<String,Integer> errosForca = new HashMap<>();
        int rodadaForca = 0, rodadasForca = 5;
        String[][] bancoPalavras = {
            {"Animal","ELEFANTE"},{"Animal","GIRAFA"},{"Animal","TARTARUGA"},{"Animal","BORBOLETA"},{"Animal","CACHORRO"},{"Animal","JACARE"},{"Animal","MACACO"},{"Animal","PINGUIM"},
            {"Cidade","EUNAPOLIS"},{"Cidade","SALVADOR"},{"Cidade","BRASILIA"},{"Cidade","FORTALEZA"},{"Cidade","CURITIBA"},{"Cidade","MANAUS"},
            {"Fruta","ABACAXI"},{"Fruta","MORANGO"},{"Fruta","MELANCIA"},{"Fruta","LARANJA"},{"Fruta","BANANA"},{"Fruta","MARACUJA"},
            {"Objeto","CELULAR"},{"Objeto","BICICLETA"},{"Objeto","GUITARRA"},{"Objeto","COMPUTADOR"},{"Objeto","TELEVISAO"},{"Objeto","GELADEIRA"},
            {"Profissao","ENGENHEIRO"},{"Profissao","PROFESSOR"},{"Profissao","BOMBEIRO"},{"Profissao","MOTORISTA"},{"Profissao","PEDREIRO"},
            {"Natureza","FLORESTA"},{"Natureza","MONTANHA"},{"Natureza","CACHOEIRA"},{"Natureza","OCEANO"},{"Natureza","ARCOIRIS"}
        };
        List<String> categorias = Arrays.asList("Nome","Cidade","Animal","Fruta","Cor","Objeto","Profissão");
        LinkedHashMap<String, Jogador> jogadores = new LinkedHashMap<>();
        int tempo = 60, rodadas = 5, rodada = 0, pu = 10, pr = 5;
        long fimRodada = 0, stopAte = 0, roletaAte = 0;
        int categoriaAtual = 0;
        Map<String, Map<String, Boolean>> julgamentos = new HashMap<>();
        Set<String> confirmados = new HashSet<>();
        Set<String> prontos = new HashSet<>();
        List<String> letrasUsadas = new ArrayList<>();
        final String[] letras = {"A","B","C","D","E","F","G","H","I","J","L","M","N","O","P","R","S","T","V"};

        synchronized JSONObject entrar(JSONObject d) throws Exception {
            String id = d.optString("id", "");
            if (id.isEmpty() || !jogadores.containsKey(id)) {
                if (jogadores.size() >= 8 && !jogadores.containsKey(id)) return new JSONObject().put("ok", false).put("erro", "Sala cheia");
                id = UUID.randomUUID().toString();
            }
            String nome = d.optString("nome", "Jogador").trim();
            if (nome.isEmpty()) nome = "Jogador";
            Jogador j = jogadores.get(id);
            if (j == null) jogadores.put(id, new Jogador(id, nome)); else j.nome = nome;
            return new JSONObject().put("ok", true).put("id", id);
        }

        synchronized JSONObject iniciar(JSONObject d) throws Exception {
            jogoAtual = d.optString("jogo", "stop");
            if (jogoAtual.equals("dobra")) {
                qtdBonecos = Math.max(3, Math.min(10, d.optInt("qtdBonecos", 6)));
                bonecos.clear(); bonecosVivos.clear(); tiros.clear(); vezIdx = 0;
                String[] paleta2 = {"#a855f7","#22c55e","#f59e0b","#38bdf8","#f87171","#facc15","#34d399","#fb7185"};
                List<String> cores2 = new ArrayList<>(Arrays.asList(paleta2)); Collections.shuffle(cores2);
                int ci2 = 0;
                for (Jogador j : jogadores.values()) { j.pontos = 0; j.cor = cores2.get(ci2++ % cores2.size()); bonecos.put(j.id, new ArrayList<>()); bonecosVivos.put(j.id, new ArrayList<>()); }
                fase = "dobraPos";
                return ok();
            }
            if (jogoAtual.equals("forca")) {
                rodadasForca = Math.max(1, Math.min(20, d.optInt("rodadasForca", 5)));
                rodadaForca = 0;
                String[] paleta3 = {"#a855f7","#22c55e","#f59e0b","#38bdf8"};
                List<String> cores3 = new ArrayList<>(Arrays.asList(paleta3)); Collections.shuffle(cores3);
                int ci3 = 0;
                for (Jogador j : jogadores.values()) { j.pontos = 0; j.cor = cores3.get(ci3++ % cores3.size()); }
                novaRodadaForca();
                return ok();
            }
            if (jogoAtual.equals("ponto")) {
                pontoX = Math.max(4, Math.min(9, d.optInt("pontoX", 6)));
                pontoY = Math.max(4, Math.min(20, d.optInt("pontoY", 6)));
                String[] paleta = {"#a855f7","#22c55e","#f59e0b","#38bdf8","#f87171","#facc15","#34d399","#fb7185"};
                List<String> cores = new ArrayList<>(Arrays.asList(paleta));
                Collections.shuffle(cores);
                int ci = 0;
                for (Jogador j : jogadores.values()) j.cor = cores.get(ci++ % cores.size());
                passarVezPonto = d.optBoolean("passarVez", false);
                linhasH.clear(); linhasV.clear(); donosQuadrado.clear(); vezIdx = 0;
                for (Jogador j : jogadores.values()) j.pontos = 0;
                fase = "ponto";
                return ok();
            }
            JSONArray cats = d.optJSONArray("categorias");
            if (cats != null && cats.length() > 0) {
                categorias = new ArrayList<>();
                for (int i = 0; i < cats.length(); i++) { String c = cats.optString(i).trim(); if (!c.isEmpty()) categorias.add(c); }
            }
            tempo = Math.max(15, Math.min(300, d.optInt("tempo", 60)));
            rodadas = Math.max(1, Math.min(letras.length, d.optInt("rodadas", 5)));
            pu = d.optInt("pu", 10); pr = d.optInt("pr", 5);
            rodada = 0; letrasUsadas.clear();
            for (Jogador j : jogadores.values()) j.pontos = 0;
            novaRodada();
            return ok();
        }

        synchronized JSONObject traco(JSONObject d) throws Exception {
            if (!fase.equals("ponto")) return ok();
            List<Jogador> ordem = new ArrayList<>(jogadores.values());
            if (ordem.isEmpty()) return ok();
            Jogador atual = ordem.get(vezIdx % ordem.size());
            if (!atual.id.equals(d.optString("id"))) return ok();
            String tipo = d.optString("tipo"); int r = d.optInt("r", -1), c = d.optInt("c", -1);
            String chave = r + "," + c;
            boolean valido = tipo.equals("h") ? (r >= 0 && r < pontoY && c >= 0 && c < pontoX - 1 && !linhasH.containsKey(chave))
                                              : (tipo.equals("v") && r >= 0 && r < pontoY - 1 && c >= 0 && c < pontoX && !linhasV.containsKey(chave));
            if (!valido) return ok();
            (tipo.equals("h") ? linhasH : linhasV).put(chave, atual.id);
            int fechou = 0;
            int[][] candidatos = tipo.equals("h") ? new int[][]{{r - 1, c}, {r, c}} : new int[][]{{r, c - 1}, {r, c}};
            for (int[] q : candidatos) {
                int qr = q[0], qc = q[1];
                if (qr < 0 || qc < 0 || qr >= pontoY - 1 || qc >= pontoX - 1) continue;
                String qk = qr + "," + qc;
                if (donosQuadrado.containsKey(qk)) continue;
                if (linhasH.containsKey(qr + "," + qc) && linhasH.containsKey((qr + 1) + "," + qc)
                        && linhasV.containsKey(qr + "," + qc) && linhasV.containsKey(qr + "," + (qc + 1))) {
                    donosQuadrado.put(qk, atual.id); atual.pontos++; fechou++;
                }
            }
            if (donosQuadrado.size() >= (pontoX - 1) * (pontoY - 1)) fase = "pontoFim";
            else if (fechou == 0 || passarVezPonto) vezIdx = (vezIdx + 1) % ordem.size();
            return ok();
        }

        boolean vivo(String id) {
            List<Boolean> v = bonecosVivos.get(id);
            if (v == null) return false;
            for (boolean b : v) if (b) return true;
            return false;
        }

        synchronized JSONObject boneco(JSONObject d) throws Exception {
            if (!fase.equals("dobraPos")) return ok();
            String id = d.optString("id");
            List<double[]> lista = bonecos.get(id);
            if (lista == null || lista.size() >= qtdBonecos) return ok();
            double x = Math.max(15, Math.min(185, d.optDouble("x", 100)));
            double y = Math.max(30, Math.min(570, d.optDouble("y", 300)));
            lista.add(new double[]{x, y});
            bonecosVivos.get(id).add(true);
            boolean todos = true;
            for (Jogador j : jogadores.values()) {
                List<double[]> l = bonecos.get(j.id);
                if (l == null || l.size() < qtdBonecos) todos = false;
            }
            if (todos && jogadores.size() >= 2) { fase = "dobra"; vezIdx = 0; }
            return ok();
        }

        synchronized JSONObject tiro(JSONObject d) throws Exception {
            if (!fase.equals("dobra")) return ok();
            List<Jogador> ordem = new ArrayList<>(jogadores.values());
            Jogador atual = ordem.get(vezIdx % ordem.size());
            if (!atual.id.equals(d.optString("id")) || !vivo(atual.id)) return ok();
            String alvoId = d.optString("alvo");
            Jogador alvo = jogadores.get(alvoId);
            if (alvo == null || alvo.id.equals(atual.id) || !vivo(alvo.id)) return ok();
            double x = Math.max(0, Math.min(200, d.optDouble("x", 100)));
            double y = Math.max(0, Math.min(600, d.optDouble("y", 300)));
            double mx = 200 - x;
            boolean acerto = false;
            List<double[]> lista = bonecos.get(alvo.id);
            List<Boolean> vivos = bonecosVivos.get(alvo.id);
            for (int i = 0; i < lista.size(); i++) {
                if (!vivos.get(i)) continue;
                double dx = lista.get(i)[0] - mx, dy = lista.get(i)[1] - y;
                if (dx * dx + dy * dy <= 30 * 30) { vivos.set(i, false); acerto = true; atual.pontos++; break; }
            }
            JSONObject t = new JSONObject();
            t.put("de", atual.id); t.put("alvo", alvo.id); t.put("x", mx); t.put("y", y); t.put("acerto", acerto);
            tiros.add(t);
            int vivosCount = 0;
            for (Jogador j : ordem) if (vivo(j.id)) vivosCount++;
            if (vivosCount <= 1) { fase = "dobraFim"; return ok(); }
            do { vezIdx = (vezIdx + 1) % ordem.size(); } while (!vivo(ordem.get(vezIdx).id));
            return ok();
        }

        void novaRodadaForca() {
            rodadaForca++;
            String[] sorteada = bancoPalavras[new Random().nextInt(bancoPalavras.length)];
            categoriaForca = sorteada[0]; palavraForca = sorteada[1];
            letrasChutadas.clear(); errosForca.clear(); vencedorForca = "";
            for (Jogador j : jogadores.values()) errosForca.put(j.id, 0);
            vezIdx = 0; fase = "forca";
        }

        boolean palavraCompleta() {
            for (char c : palavraForca.toCharArray()) if (!letrasChutadas.contains(String.valueOf(c))) return false;
            return true;
        }

        synchronized JSONObject letraForca(JSONObject d) throws Exception {
            if (!fase.equals("forca")) return ok();
            List<Jogador> ordem = new ArrayList<>(jogadores.values());
            if (ordem.size() > 4) ordem = ordem.subList(0, 4);
            Jogador atual = ordem.get(vezIdx % ordem.size());
            if (!atual.id.equals(d.optString("id"))) return ok();
            String letraChute = d.optString("letra", "").toUpperCase(Locale.ROOT);
            if (letraChute.length() != 1 || letrasChutadas.contains(letraChute)) return ok();
            letrasChutadas.add(letraChute);
            int ocorrencias = 0;
            for (char c : palavraForca.toCharArray()) if (String.valueOf(c).equals(letraChute)) ocorrencias++;
            if (ocorrencias > 0) {
                atual.pontos += ocorrencias;
                if (palavraCompleta()) {
                    atual.pontos += 5; vencedorForca = atual.nome;
                    fase = rodadaForca >= rodadasForca ? "forcaFim" : "forcaRodadaFim";
                    return ok();
                }
            } else {
                errosForca.put(atual.id, errosForca.getOrDefault(atual.id, 0) + 1);
                boolean todosFora = true;
                for (Jogador j : ordem) if (errosForca.getOrDefault(j.id, 0) < 6) todosFora = false;
                if (todosFora) {
                    vencedorForca = "";
                    fase = rodadaForca >= rodadasForca ? "forcaFim" : "forcaRodadaFim";
                    return ok();
                }
            }
            do { vezIdx = (vezIdx + 1) % ordem.size(); }
            while (errosForca.getOrDefault(ordem.get(vezIdx).id, 0) >= 6);
            return ok();
        }

        synchronized JSONObject proximaForca() throws Exception {
            if (fase.equals("forcaRodadaFim")) novaRodadaForca();
            return ok();
        }

        synchronized JSONObject responder(JSONObject d) throws Exception {
            Jogador j = jogadores.get(d.optString("id"));
            if (j != null && fase.equals("jogando")) {
                JSONArray r = d.optJSONArray("respostas"); j.respostas = new ArrayList<>();
                if (r != null) for (int i = 0; i < r.length(); i++) j.respostas.add(r.optString(i));
            }
            return ok();
        }

        synchronized JSONObject parar(JSONObject d) throws Exception {
            Jogador j = jogadores.get(d.optString("id"));
            if (fase.equals("jogando")) encerrar(j == null ? "Alguém" : j.nome);
            return ok();
        }

        synchronized JSONObject proxima() throws Exception {
            if (rodada < rodadas) novaRodada();
            return ok();
        }

        synchronized JSONObject reiniciar() throws Exception {
            fase = "aguardando"; rodada = 0; motivo = ""; stopPor = ""; categoriaAtual = 0; julgamentos.clear(); confirmados.clear(); prontos.clear(); letrasUsadas.clear();
            for (Jogador j : jogadores.values()) { j.pontos = 0; j.respostas.clear(); j.pontosRodada.clear(); }
            return ok();
        }

        void novaRodada() {
            rodada++;
            List<String> livres = new ArrayList<>();
            for (String l : letras) if (!letrasUsadas.contains(l)) livres.add(l);
            if (livres.isEmpty()) { fase = "ranking"; return; }
            letra = livres.get(new Random().nextInt(livres.size()));
            letrasUsadas.add(letra);
            fase = "roleta"; motivo = ""; stopPor = ""; categoriaAtual = 0; julgamentos.clear(); confirmados.clear(); prontos.clear();
            roletaAte = System.currentTimeMillis() + 3000;
            fimRodada = roletaAte + tempo * 1000L;
            for (Jogador j : jogadores.values()) { j.respostas = new ArrayList<>(); j.pontosRodada = new ArrayList<>(); }
        }

        void encerrar(String quem) {
            if (!fase.equals("jogando")) return;
            fase = "stop"; stopPor = quem; motivo = quem.equals("timer") ? "O tempo acabou." : quem + " apertou STOP!";
            stopAte = System.currentTimeMillis() + 3000;
            categoriaAtual = 0; julgamentos.clear(); confirmados.clear(); prontos.clear();
            for (Jogador j : jogadores.values()) {
                j.pontosRodada = new ArrayList<>();
                for (int i = 0; i < categorias.size(); i++) j.pontosRodada.add(0);
            }
        }

        synchronized JSONObject julgar(JSONObject d) throws Exception {
            if (!fase.equals("julgamento")) return ok();
            String votante = d.optString("id"), alvo = d.optString("alvo");
            if (!jogadores.containsKey(votante) || !jogadores.containsKey(alvo)) return ok();
            Map<String, Boolean> votos = julgamentos.get(votante);
            if (votos == null) { votos = new HashMap<>(); julgamentos.put(votante, votos); }
            votos.put(alvo, d.optBoolean("atribuir", true));
            return ok();
        }

        boolean julgouTudo(String votante) {
            return jogadores.containsKey(votante);
        }

        int padraoDe(Jogador alvo, int i) {
            String resposta = i < alvo.respostas.size() ? alvo.respostas.get(i).trim() : "";
            boolean letraCerta = !resposta.isEmpty() && norm(resposta).startsWith(norm(letra));
            if (!letraCerta) return 0;
            int iguais = 0;
            for (Jogador outro : jogadores.values()) {
                String r = i < outro.respostas.size() ? outro.respostas.get(i).trim() : "";
                if (!r.isEmpty() && norm(r).equals(norm(resposta))) iguais++;
            }
            return iguais <= 1 ? 10 : 5;
        }

        int quantosJulgaram() {
            return confirmados.size();
        }

        synchronized JSONObject confirmar(JSONObject d) throws Exception {
            if (!fase.equals("julgamento")) return ok();
            String id = d.optString("id");
            if (!jogadores.containsKey(id) || !julgouTudo(id)) return ok();
            confirmados.add(id);
            if (confirmados.size() >= jogadores.size()) aplicarCategoriaEAvancar();
            return ok();
        }

        void aplicarCategoriaEAvancar() {
            int i = categoriaAtual;
            for (Jogador alvo : jogadores.values()) {
                int padrao = padraoDe(alvo, i);
                int atribuir = 0, desconsiderar = 0;
                for (String votante : jogadores.keySet()) {
                    Map<String, Boolean> votos = julgamentos.get(votante);
                    Boolean v = votos == null ? null : votos.get(alvo.id);
                    boolean efetivo = v != null ? v : padrao > 0;
                    if (efetivo) atribuir++; else desconsiderar++;
                }
                int p = atribuir > desconsiderar ? Math.max(5, padrao) : 0;
                while (alvo.pontosRodada.size() <= i) alvo.pontosRodada.add(0);
                alvo.pontosRodada.set(i, p);
                alvo.pontos += p;
            }
            categoriaAtual++;
            julgamentos.clear(); confirmados.clear();
            if (categoriaAtual >= categorias.size()) { fase = "ranking"; prontos.clear(); }
        }

        synchronized JSONObject pronto(JSONObject d) throws Exception {
            if (!fase.equals("ranking")) return ok();
            String id = d.optString("id");
            if (!jogadores.containsKey(id)) return ok();
            prontos.add(id);
            if (prontos.size() >= jogadores.size()) {
                if (rodada < rodadas) novaRodada();
                else {
                    rodada = 0; letrasUsadas.clear();
                    for (Jogador j : jogadores.values()) j.pontos = 0;
                    novaRodada();
                }
            }
            return ok();
        }

        synchronized JSONObject estado() throws Exception {
            if (fase.equals("roleta") && System.currentTimeMillis() >= roletaAte) fase = "jogando";
            if (fase.equals("jogando") && System.currentTimeMillis() >= fimRodada) encerrar("timer");
            if (fase.equals("stop") && System.currentTimeMillis() >= stopAte) { fase = "julgamento"; categoriaAtual = 0; julgamentos.clear(); confirmados.clear(); }
            JSONObject e = new JSONObject();
            e.put("fase", fase); e.put("letra", letra); e.put("rodada", rodada); e.put("rodadas", rodadas);
            e.put("tempoRestante", fase.equals("jogando") ? Math.max(0, (fimRodada - System.currentTimeMillis() + 999) / 1000) : 0);
            e.put("roletaRestante", fase.equals("roleta") ? Math.max(0, roletaAte - System.currentTimeMillis()) : 0);
            e.put("motivo", motivo); e.put("stopPor", stopPor); e.put("categoriaAtual", categoriaAtual);
            e.put("julgados", quantosJulgaram()); e.put("confirmados", confirmados.size()); e.put("prontos", prontos.size());
            JSONObject julg = new JSONObject();
            for (Map.Entry<String, Map<String, Boolean>> entrada : julgamentos.entrySet()) {
                JSONObject votos = new JSONObject();
                for (Map.Entry<String, Boolean> voto : entrada.getValue().entrySet()) votos.put(voto.getKey(), voto.getValue());
                julg.put(entrada.getKey(), votos);
            }
            e.put("julgamentos", julg);
            e.put("confirmadosIds", new JSONArray(confirmados));
            e.put("prontosIds", new JSONArray(prontos));
            e.put("categorias", new JSONArray(categorias));
            JSONArray js = new JSONArray();
            for (Jogador j : jogadores.values()) {
                JSONObject o = new JSONObject();
                o.put("id", j.id); o.put("nome", j.nome); o.put("pontos", j.pontos); o.put("cor", j.cor);
                o.put("respostas", new JSONArray(j.respostas)); o.put("pontosRodada", new JSONArray(j.pontosRodada));
                js.put(o);
            }
            e.put("jogadores", js);
            e.put("jogo", jogoAtual);
            JSONObject pt = new JSONObject();
            pt.put("x", pontoX); pt.put("y", pontoY); pt.put("passarVez", passarVezPonto);
            JSONObject lh = new JSONObject(); for (Map.Entry<String,String> en : linhasH.entrySet()) lh.put(en.getKey(), en.getValue()); pt.put("h", lh);
            JSONObject lv = new JSONObject(); for (Map.Entry<String,String> en : linhasV.entrySet()) lv.put(en.getKey(), en.getValue()); pt.put("v", lv);
            JSONObject donos = new JSONObject();
            for (Map.Entry<String,String> en : donosQuadrado.entrySet()) donos.put(en.getKey(), en.getValue());
            pt.put("donos", donos);
            List<Jogador> ordem = new ArrayList<>(jogadores.values());
            pt.put("vez", ordem.isEmpty() ? "" : ordem.get(vezIdx % ordem.size()).id);
            e.put("ponto", pt);
            JSONObject db = new JSONObject();
            db.put("qtd", qtdBonecos);
            JSONObject bons = new JSONObject();
            for (Jogador j : jogadores.values()) {
                JSONArray arr = new JSONArray();
                List<double[]> lista = bonecos.get(j.id);
                List<Boolean> vivos = bonecosVivos.get(j.id);
                if (lista != null) for (int i = 0; i < lista.size(); i++) {
                    JSONObject b = new JSONObject();
                    b.put("x", lista.get(i)[0]); b.put("y", lista.get(i)[1]);
                    b.put("vivo", vivos != null && i < vivos.size() && vivos.get(i));
                    arr.put(b);
                }
                bons.put(j.id, arr);
            }
            db.put("bonecos", bons);
            db.put("tiros", new JSONArray(tiros));
            List<Jogador> ordem2 = new ArrayList<>(jogadores.values());
            db.put("vez", ordem2.isEmpty() ? "" : ordem2.get(vezIdx % ordem2.size()).id);
            e.put("dobra", db);
            JSONObject fc = new JSONObject();
            fc.put("categoria", categoriaForca); fc.put("rodada", rodadaForca); fc.put("rodadas", rodadasForca);
            fc.put("vencedor", vencedorForca);
            fc.put("chutadas", new JSONArray(letrasChutadas));
            JSONObject erros = new JSONObject();
            for (Map.Entry<String,Integer> en : errosForca.entrySet()) erros.put(en.getKey(), en.getValue());
            fc.put("erros", erros);
            boolean revelar = fase.equals("forcaRodadaFim") || fase.equals("forcaFim");
            StringBuilder mascara = new StringBuilder();
            for (char c : palavraForca.toCharArray())
                mascara.append(revelar || letrasChutadas.contains(String.valueOf(c)) ? c : '_');
            fc.put("palavra", mascara.toString());
            List<Jogador> ordem3 = new ArrayList<>(jogadores.values());
            fc.put("vez", ordem3.isEmpty() ? "" : ordem3.get(vezIdx % Math.min(4, ordem3.size())).id);
            e.put("forca", fc);
            return e;
        }

        JSONObject ok() throws Exception { return new JSONObject().put("ok", true); }
        static String norm(String s) {
            String n = Normalizer.normalize(s == null ? "" : s.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
            return n.replaceAll("\\p{M}", "");
        }
    }
}
