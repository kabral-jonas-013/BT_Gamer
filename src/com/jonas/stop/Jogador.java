package com.jonas.stop;

import java.util.*;

// Jogador da sala: identidade, nome, cor e pontos, compartilhado por todos os jogos.
class Jogador {
    String id, nome, cor = "#a855f7"; int pontos; List<String> respostas = new ArrayList<>(); List<Integer> pontosRodada = new ArrayList<>();
    Jogador(String id, String nome) { this.id = id; this.nome = nome; }
}

