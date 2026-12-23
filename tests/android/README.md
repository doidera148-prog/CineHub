# Android: profiling de memória sem TV Box física

O fluxo padrão de regressão de memória usa o Google TV Emulator no GitHub Actions. Não é necessário conectar celular, TV Box ou dispositivo físico.

## Gerenciamento do emulador no CI

O job Android usa a Android CLI oficial para descobrir perfis, instalar a imagem Google TV, criar o AVD e iniciá-lo em cold boot/headless. O gerenciamento legado é substituído por `android emulator`; a criação só prossegue quando `tv_1080p` aparece na lista de perfis fornecida pela própria ferramenta. O workflow não substitui silenciosamente esse perfil por um telefone ou por um emulador genérico.

O comando `android emulator start --cold --headless` bloqueia até o emulador concluir a inicialização e aceitar comandos ADB. O CI ainda confirma que existe exatamente um emulador no estado `device` e que `sys.boot_completed=1` antes de instalar o CineHub. A inicialização é guardada em `test-evidence/google-tv-emulator-start.log`; em caso de falha, o job anexa também o estado do ADB e o logcat.

O AVD mantém a imagem Google TV API 36 x86_64 e o framebuffer físico 3840×2160. RAM, CPU, densidade e perfis lógicos usados nos testes continuam explícitos; capturas 4K só são aceitas depois da verificação da resolução física real.

## Perfil automatizado no CI

O job Android cria um emulador Google TV x86 com:

- limite de 1.536 MiB de RAM virtual;
- 2 vCPUs;
- resolução virtual de 1280×720.

Depois de instalar e iniciar o CineHub, o workflow executa:

    bash tests/android/profile-emulator-memory.sh 180 5 memory-profile

O script recusa dispositivos físicos e confirma que o alvo é um emulador com MemTotal dentro do perfil configurado. Durante 180 segundos, coleta dumpsys meminfo a cada 5 segundos e registra PSS, RSS, memória disponível, PID e horário. A carga automatizada inclui navegação D-pad, notificações artificiais de pressão de memória (RUNNING_MODERATE, BACKGROUND e COMPLETE), ida ao background e ciclos de force-stop/reabertura.

Os comandos executados no emulador usam `tests/android/adb-shell-retry.sh`: o helper exige um marcador emitido pelo shell remoto e preserva o status real do comando. Consultas idempotentes podem repetir até três vezes falhas transitórias de transporte/fork; ações com efeitos colaterais (abrir o app, D-pad, trim e force-stop) só repetem quando o `adbd` informa explicitamente `failed to start subprocess`/`fork failed`, condição que confirma que o shell não foi iniciado. Em falhas genéricas de conexão, essas ações não são repetidas. `pidof` sem processo continua sendo falha do app; já a impossibilidade persistente de executar o shell usa o status reservado 125 e é registrada como falha de infraestrutura ADB, sem ser rotulada como crash. A lógica é coberta sem emulador por:

    bash tests/android/test-adb-shell-retry.sh

Os arquivos são anexados ao artefato do job Android:

- metadata.txt: configuração e memória reportada pelo emulador;
- samples.tsv: série temporal com PSS/RSS e memória disponível;
- events.tsv: ações aplicadas em cada fase;
- meminfo-\*.txt: dumps completos por amostra;
- final-diagnostics.txt e failure-diagnostics.txt: diagnóstico final ou de falha do app.
- adb-failure-diagnostics.txt: falha de transporte ADB após esgotar as tentativas, separada de crash do app.
- android-shell-command-failure.txt: falha do comando Android após uma tentativa, separada da falha de transporte.

## O que esse teste valida — e o que não valida

Valida automaticamente: inicialização do APK no Android, footprint do processo sob um limite de RAM virtual, regressões de heap Java/nativo observáveis por dumpsys meminfo, sobrevivência a eventos de trim enviados pelo Activity Manager, navegação e ciclos de encerramento/reabertura.

Importante: limitar a RAM do AVD e enviar eventos trim **não transforma automaticamente a imagem Google TV em um dispositivo low-RAM**. O perfil não afirma que ActivityManager.isLowRamDevice() retorne true; por isso também não afirma exercitar a política do ExoPlayer condicionada a essa flag. Essa política possui testes unitários próprios no plugin ExoPlayer.

Não simula uma TV Box específica: firmware/vendor, drivers, codec e surface de hardware, largura de banda real de memória, pressão natural do kernel/page cache, I/O físico, temperatura e throttling. thermalservice do emulador não deve ser usado como medição térmica de hardware.

O script não gera um swarm BitTorrent nem inicia uma reprodução torrent pela interface. O motor torrent continua coberto pelos testes Rust existentes, que usam fixtures e sessões locais sem depender de peers públicos; o perfil do emulador complementa essa cobertura medindo o processo Android real. Portanto, a regressão automatizada não depende de TV Box física, mas um resultado de emulador não deve ser descrito como benchmark de desempenho de um modelo de TV Box.

## Execução local no emulador

Com um único Android Emulator iniciado, o CineHub instalado e adb no PATH:

    bash tests/android/profile-emulator-memory.sh 180 5 artifacts/android-emulator-profile

O próprio script verifica que o alvo é um emulador e que a memória total reportada está dentro do perfil. Para reproduzir o CI, configure o AVD com 1536 MiB de RAM.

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
