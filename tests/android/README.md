# Android: profiling de memória sem TV Box física

O fluxo padrão de regressão de memória usa o Google TV Emulator no GitHub Actions. Não é necessário conectar celular, TV Box ou dispositivo físico.

## Perfil automatizado no CI

O job Android cria um emulador Google TV x86 com:
- 1.536 MiB de RAM virtual (hw.ramSize=1536);
- 2 vCPUs;
- resolução virtual de 1280×720;
- ro.config.low_ram=true, para exercitar o caminho Android de dispositivo com pouca memória e a política low-RAM do ExoPlayer.

Depois de instalar e iniciar o CineHub, o workflow executa:

    bash tests/android/profile-emulator-memory.sh 180 5 memory-profile

O script recusa dispositivos físicos e exige que o Android confirme ro.kernel.qemu=1 e ro.config.low_ram=true. Durante 180 segundos, coleta dumpsys meminfo a cada 5 segundos e registra PSS, RSS, memória disponível, PID e horário. A carga automatizada inclui navegação D-pad, notificações de pressão de memória (RUNNING_MODERATE, BACKGROUND e COMPLETE), ida ao background e ciclos de force-stop/reabertura.

Os arquivos são anexados ao artefato do job Android:
- metadata.txt: configuração e memória reportada pelo emulador;
- samples.tsv: série temporal com PSS/RSS e memória disponível;
- events.tsv: ações aplicadas em cada fase;
- meminfo-*.txt: dumps completos por amostra;
- final-diagnostics.txt e failure-diagnostics.txt: diagnóstico final ou de falha.

## O que esse teste valida — e o que não valida

Valida automaticamente: inicialização do APK no Android, footprint do processo, regressões de heap Java/nativo observáveis por dumpsys meminfo, sobrevivência a notificações de trim, navegação e ciclos de encerramento/reabertura em um perfil virtual low-RAM.

Não simula uma TV Box específica: firmware/vendor, drivers, codec e surface de hardware, largura de banda real de memória, pressão do kernel/page cache, I/O físico, temperatura e throttling. thermalservice do emulador não deve ser usado como medição térmica de hardware.

O script não gera um swarm BitTorrent nem inicia uma reprodução torrent pela interface. O motor torrent continua coberto pelos testes Rust existentes, que usam fixtures e sessões locais sem depender de peers públicos; o perfil do emulador complementa essa cobertura medindo o processo Android real. Portanto, a regressão automatizada não depende de TV Box física, mas um resultado de emulador não deve ser descrito como benchmark de desempenho de um modelo de TV Box.

## Execução local no emulador

Com um único Android Emulator iniciado, o CineHub instalado e adb no PATH:

    bash tests/android/profile-emulator-memory.sh 180 5 artifacts/android-emulator-profile

O próprio script verifica que o alvo é um emulador em modo low-RAM. Para reproduzir o perfil do CI, configure o AVD com 1536 MiB de RAM e inicie o emulador com -prop ro.config.low_ram=true.

## Captura manual opcional em dispositivo físico

A captura antiga continua disponível como diagnóstico complementar, não como requisito de CI:

    OUT="artifacts/android-torrent-profile-$(date -u +%Y%m%dT%H%M%SZ)"
    printf '%s\n' "$OUT" > /tmp/cinehub-android-profile-dir.txt
    bash tests/android/profile-torrent-memory.sh 1800 5 "$OUT"

Para marcar fases manualmente em outro terminal:

    OUT="$(cat /tmp/cinehub-android-profile-dir.txt)"
    bash tests/android/mark-torrent-profile-phase.sh "$OUT" idle-start
    bash tests/android/mark-torrent-profile-phase.sh "$OUT" torrent-start
    bash tests/android/mark-torrent-profile-phase.sh "$OUT" playback-steady
    bash tests/android/mark-torrent-profile-phase.sh "$OUT" seek-burst "30 seeks"
    bash tests/android/mark-torrent-profile-phase.sh "$OUT" switch-cancel "10 trocas/cancelamentos"
    bash tests/android/mark-torrent-profile-phase.sh "$OUT" playback-stop
    bash tests/android/mark-torrent-profile-phase.sh "$OUT" idle-end

Essa captura manual é útil para investigação de uma TV Box específica, mas não bloqueia a validação automatizada.

## Interpretação

- Compare PSS/RSS e memória disponível somente entre execuções com a mesma configuração virtual.
- PSS não equivale à RAM total do sistema nem inclui diretamente cache de arquivos/kernel.
- Não defina um limite universal com base em uma única execução. Primeiro estabeleça baseline e observe tendência, regressões e encerramentos.
- Os artefatos podem conter logs e metadados de execução; revise-os antes de publicar fora do repositório.
