# Games BT

Hub de jogos simples via Bluetooth. Primeiro jogo: Stop / Adedonha.

Jogo Stop (Adedonha) multiplayer para até 8 celulares Android, com conexão direta por Bluetooth, sem Wi-Fi, sem hotspot e sem internet durante a partida.

## Como funciona

- Um celular cria a sala Bluetooth e os outros entram escolhendo o anfitrião.
- Todos recebem a mesma letra, que não repete na partida.
- O primeiro STOP (ou o fim do tempo) trava a rodada para todos.
- Julgamento categoria por categoria, por maioria, com contador e confirmação de todos.
- Alternativa diferente com a letra certa vale 10 pontos por padrão; repetida vale 5.
- Ranking ao fim da rodada; a próxima só começa quando todos clicam.
- O app consulta as releases deste repositório e avisa dentro do app quando sai versão nova.

## Build

Requer JDK 17 e Android SDK (build-tools 34). Os ícones são binários e ficam em base64 em `scripts/materialize-assets.mjs`:

```bash
node scripts/materialize-assets.mjs
./build.sh
```

O APK sai em `build/stop-adedonha.apk`.
