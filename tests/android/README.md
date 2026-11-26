# Android torrent resource profiling

Este harness coleta snapshots de `dumpsys meminfo` do processo `com.cinehub.app`, além de diagnóstico térmico, CPU e erros recentes do logcat. Ele **não gera carga BitTorrent automaticamente** e não substitui testes em um dispositivo físico.

## Requisitos

- Android/Google TV com CineHub instalado.
- Android Platform Tools (`adb`) no PATH.
- Depuração USB/rede autorizada.
- Um único dispositivo conectado ao ADB.

## Captura

Na raiz do repositório, escolha um diretório explícito para conseguir marcá-lo em outro terminal:

```bash
OUT="artifacts/android-torrent-profile-$(date -u +%Y%m%dT%H%M%SZ)"
printf '%s\\n' "$OUT" > /tmp/cinehub-android-profile-dir.txt
bash tests/android/profile-torrent-memory.sh 1800 5 "$OUT"
```

Argumentos: duração em segundos (padrão 600), intervalo entre amostras em segundos (padrão 5) e diretório de saída opcional. O pacote é obtido do identificador atual do Tauri (`com.cinehub.app`). O `metadata.txt` grava também `started_epoch`, usado para calcular o tempo decorrido das fases.

## Cenário manual reproduzível

Faça uma captura separada por cenário, sem alterar qualidade/resolução entre execuções:

1. **Idle/base:** CineHub aberto, sem reprodução, por 60 s.
2. **Torrent inicial:** iniciar um torrent de teste legal e controlado; aguardar metadata e início da reprodução.
3. **Playback contínuo:** manter reprodução por 5–10 min sem interagir.
4. **Seek:** executar 30 seeks alternados entre pontos já baixados e pontos ainda não baixados, aguardando a estabilização entre eles.
5. **Troca/cancelamento:** trocar ou cancelar a reprodução 10 vezes, aguardando o encerramento de cada operação.
6. **Pós-playback:** parar o player e capturar mais 60 s para observar se memória/threads retornam ao patamar ocioso.

Marque as fases em um segundo terminal no mesmo computador. Como variáveis de shell não são compartilhadas entre terminais, recupere o caminho gravado pelo primeiro terminal antes de marcar as fases:

```bash
OUT="$(cat /tmp/cinehub-android-profile-dir.txt)"
bash tests/android/mark-torrent-profile-phase.sh "$OUT" idle-start
bash tests/android/mark-torrent-profile-phase.sh "$OUT" torrent-start
bash tests/android/mark-torrent-profile-phase.sh "$OUT" playback-steady
bash tests/android/mark-torrent-profile-phase.sh "$OUT" seek-burst "30 seeks"
bash tests/android/mark-torrent-profile-phase.sh "$OUT" switch-cancel "10 trocas/cancelamentos"
bash tests/android/mark-torrent-profile-phase.sh "$OUT" playback-stop
bash tests/android/mark-torrent-profile-phase.sh "$OUT" idle-end
```

O arquivo `phase-markers.tsv` registra UTC e segundos desde o início, permitindo correlacionar as fases com os snapshots `meminfo-*.txt` sem precisar estimar horários depois. Use apenas notas técnicas; não registre títulos, URLs privadas, magnets ou dados pessoais.

Registre no relatório:
- modelo da TV Box/celular, RAM física, versão Android e versão/commit do CineHub;
- torrent de teste, tamanho, número aproximado de peers e condições da rede;
- pico, mediana e tendência de PSS por fase, não apenas uma amostra isolada;
- temperatura/thermal status e mensagens de erro relevantes.

## Interpretação e limites

- `dumpsys meminfo` fornece PSS/heap e categorias do processo; compare snapshots do mesmo dispositivo.
- PSS não equivale ao consumo total de RAM do sistema nem mede diretamente cache de arquivos/kernel.
- `thermalservice` e `cpuinfo` são amostras finais, não séries temporais.
- A ausência do PID em uma amostra pode indicar encerramento/crash ou mudança de processo; investigue o logcat e não descarte a amostra.
- Emulador/CI é útil para regressões funcionais, mas não substitui uma TV Box de entrada para validar pressão de memória, I/O e throttling.
- Não há limite universal de PSS definido neste script. Estabeleça baseline por dispositivo antes de criar gates automáticos.

O diretório de saída pode conter identificadores do dispositivo e logs locais; revise antes de compartilhar publicamente.
