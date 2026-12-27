package com.jonas.stop;

import org.json.JSONArray;
import org.json.JSONObject;
import java.text.Normalizer;
import java.util.*;
import com.github.bhlangonijr.chesslib.*;
import com.github.bhlangonijr.chesslib.move.*;
import com.github.bhlangonijr.chesslib.move.MoveGenerator;

// Sala do Games BT: jogadores, fase da partida e regras de cada jogo do hub.
// Cada jogo tem seu bloco de estado e metodos proprios, reaproveitando a mesma sala.
class Sala {
    com.github.bhlangonijr.chesslib.Board tabuleiro = null; String brancasId = "", pretasId = "", resultadoXadrez = "";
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
    List<String> categorias = Arrays.asList("Nome","Cidade","Animal","Fruta","Cor","Objeto","Profissão");
    LinkedHashMap<String, Jogador> jogadores = new LinkedHashMap<>();
    int tempo = 60, rodadas = 5, rodada = 0, pu = 10, pr = 5;
    long fimRodada = 0, stopAte = 0, roletaAte = 0;
    int categoriaAtual = 0;
    Map<String, Map<String, Integer>> julgamentos = new HashMap<>();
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
        String nome = d.optString("nome", "").trim();
        if (nome.isEmpty()) return new JSONObject().put("ok", false).put("erro", "Digite seu nome para entrar na sala.");
        Jogador j = jogadores.get(id);
        if (j == null) jogadores.put(id, new Jogador(id, nome)); else j.nome = nome;
        return new JSONObject().put("ok", true).put("id", id);
    }

    synchronized JSONObject sair(JSONObject d) throws Exception {
        String id = d.optString("id");
        jogadores.remove(id);
        confirmados.remove(id); prontos.remove(id); julgamentos.remove(id); errosForca.remove(id);
        if (jogadores.isEmpty()) { fase = "aguardando"; rodada = 0; tabuleiro = null; }
        return ok();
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
        if (jogoAtual.equals("xadrez")) {
            tabuleiro = new com.github.bhlangonijr.chesslib.Board();
            resultadoXadrez = "";
            List<Jogador> lista = new ArrayList<>(jogadores.values());
            String anfitriao = lista.isEmpty() ? "" : lista.get(0).id;
            String convidado = lista.size() > 1 ? lista.get(1).id : anfitriao;
            String cor = d.optString("corXadrez", "aleatorio");
            boolean anfitriaoBrancas = cor.equals("brancas") || (!cor.equals("pretas") && new Random().nextBoolean());
            brancasId = anfitriaoBrancas ? anfitriao : convidado;
            pretasId = anfitriaoBrancas ? convidado : anfitriao; // sozinho: joga dos dois lados
            for (Jogador j : jogadores.values()) j.pontos = 0;
            fase = "xadrez";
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

    String fenManual() {
        StringBuilder sb = new StringBuilder();
        for (int rank = 8; rank >= 1; rank--) {
            int vazias = 0;
            for (char file = 'A'; file <= 'H'; file++) {
                Piece peca = tabuleiro.getPiece(Square.valueOf("" + file + rank));
                if (peca == Piece.NONE) { vazias++; continue; }
                if (vazias > 0) { sb.append(vazias); vazias = 0; }
                sb.append(peca.getFenSymbol());
            }
            if (vazias > 0) sb.append(vazias);
            if (rank > 1) sb.append('/');
        }
        return sb.toString();
    }

    synchronized JSONObject moverXadrez(JSONObject d) throws Exception {
        if (!fase.equals("xadrez") || tabuleiro == null) return ok();
        String id = d.optString("id");
        boolean vezBrancas = tabuleiro.getSideToMove() == Side.WHITE;
        if (vezBrancas && !id.equals(brancasId)) return ok();
        if (!vezBrancas && !id.equals(pretasId) && !pretasId.isEmpty()) return ok();
        try {
            Square de = Square.valueOf(d.optString("de").toUpperCase());
            Square para = Square.valueOf(d.optString("para").toUpperCase());
            Piece peca = tabuleiro.getPiece(de);
            Piece promocao = Piece.NONE;
            if (peca == Piece.WHITE_PAWN && para.getRank() == Rank.RANK_8) promocao = Piece.WHITE_QUEEN;
            if (peca == Piece.BLACK_PAWN && para.getRank() == Rank.RANK_1) promocao = Piece.BLACK_QUEEN;
            Move movimento = new Move(de, para, promocao);
            boolean legal = false;
            for (Move m : MoveGenerator.generateLegalMoves(tabuleiro)) if (m.equals(movimento)) { legal = true; break; }
            if (!legal) return ok();
            tabuleiro.doMove(movimento);
            if (tabuleiro.isMated()) { resultadoXadrez = vezBrancas ? "Xeque-mate! Brancas vencem." : "Xeque-mate! Pretas vencem."; fase = "xadrezFim"; }
            else if (tabuleiro.isStaleMate() || tabuleiro.isDraw()) { resultadoXadrez = "Empate."; fase = "xadrezFim"; }
        } catch (Exception ignored) {}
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
        String[] sorteada = BancoPalavras.PALAVRAS[new Random().nextInt(BancoPalavras.PALAVRAS.length)];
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
        fase = "aguardando"; rodada = 0; motivo = ""; stopPor = ""; categoriaAtual = 0; tabuleiro = null; julgamentos.clear(); confirmados.clear(); prontos.clear(); letrasUsadas.clear();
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
        Map<String, Integer> votos = julgamentos.get(votante);
        if (votos == null) { votos = new HashMap<>(); julgamentos.put(votante, votos); }
        votos.put(alvo, d.optInt("valor", padraoDe(jogadores.get(alvo), categoriaAtual)));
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
            java.util.Map<Integer, Integer> contagem = new HashMap<>();
            for (String votante : jogadores.keySet()) {
                Map<String, Integer> votos = julgamentos.get(votante);
                Integer v = votos == null ? null : votos.get(alvo.id);
                int efetivo = v != null ? v : padrao;
                contagem.put(efetivo, contagem.containsKey(efetivo) ? contagem.get(efetivo) + 1 : 1);
            }
            int p = padrao, maiorContagem = -1;
            for (java.util.Map.Entry<Integer, Integer> en : contagem.entrySet()) {
                if (en.getValue() > maiorContagem || (en.getValue() == maiorContagem && en.getKey() > p)) {
                    maiorContagem = en.getValue(); p = en.getKey();
                }
            }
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
        for (Map.Entry<String, Map<String, Integer>> entrada : julgamentos.entrySet()) {
            JSONObject votos = new JSONObject();
            for (Map.Entry<String, Integer> voto : entrada.getValue().entrySet()) votos.put(voto.getKey(), voto.getValue());
            julg.put(entrada.getKey(), votos);
        }
        e.put("julgamentos", julg);
        e.put("confirmadosIds", new JSONArray(confirmados));
        e.put("prontosIds", new JSONArray(prontos));
        e.put("categorias", new JSONArray(categorias));
        if (tabuleiro != null) { try {
            JSONObject xz = new JSONObject();
            xz.put("fen", fenManual());
            xz.put("vezBrancas", tabuleiro.getSideToMove() == Side.WHITE);
            xz.put("brancasId", brancasId); xz.put("pretasId", pretasId);
            xz.put("resultado", resultadoXadrez);
            xz.put("xeque", tabuleiro.isKingAttacked());
            e.put("xadrez", xz);
        } catch (Throwable ignored) {} }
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
