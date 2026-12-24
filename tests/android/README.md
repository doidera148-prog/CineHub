# Android: profiling de memória sem TV Box física

**Falha histórica de provisionamento Google TV (23/12/2026):** no run `51459085969`, SHA `9350563a685be17502383737776c536496a88bdd`, a Android CLI `1.1.17205650` não listou `tv_1080p`. O job encerrou antes de criar/iniciar o AVD de TV, instalar o CineHub ou gerar capturas/testes instrumentados. Esse registro é histórico e não descreve o resultado de execuções posteriores.

## Gerenciamento do emulador no CI

## Ferramentas de shell no CI Linux

Os scripts Bash alterados são analisados com ShellCheck (`--severity=warning`) e formatados/verificados com shfmt. A Android CLI é instalada localmente para o usuário do runner, sem privilégios elevados. Build e CodeQL instalam os pacotes SDK pela Android CLI usando caminhos com barras.


O Device Manager do Android Studio documenta perfis Android TV/Google TV e a criação/importação de perfis personalizados pela interface: [criar e gerenciar AVDs](https://developer.android.com/studio/run/managing-avds). Isso não equivale a uma interface headless documentada pela Android CLI. Também não é possível contornar a lacuna com Gradle Managed Devices: o código atual do Android Gradle Plugin rejeita explicitamente perfis/imagens Wear, TV e Automotive ([validação no código-fonte do Android Gradle Plugin](https://android.googlesource.com/platform/tools/base/+/3a6e5387f10c029789efdbd7a27060f76bf060c6/build-system/gradle-core/src/main/java/com/android/build/gradle/internal/tasks/ManagedDeviceInstrumentationTestSetupTask.kt)). `avdmanager` está obsoleto e o Google orienta usar a Android CLI para gestão de AVDs ([avdmanager](https://developer.android.com/tools/avdmanager)).

Até a CLI disponibilizar `tv_1080p` ou documentar uma API headless suportada para perfis TV personalizados, a etapa deve continuar falhando explicitamente. Não marque o job como aprovado, não use um perfil de telefone/tablet como substituto e não edite `config.ini` para fingir que um perfil genérico é Google TV.

O AVD Mobile usa o perfil oficial `medium_phone` da Android CLI. A ferramenta cria o dispositivo e seleciona a imagem de sistema; o script lê `image.sysdir.1`, valida que a imagem é Google APIs ou Google Play para x86_64 e confirma que ela existe no SDK. A versão da API não é fixada pelo script: fica registrada no manifesto de evidências junto do SHA do build. O laboratório preserva resolução 1080×1920 e densidade 420 dpi para o cenário Mobile; esses overrides são parâmetros de teste, não um perfil Google TV. Não são usados `sdkmanager`, `avdmanager` nem o executável legado `emulator -avd`.

O workflow instala a Android CLI oficial e só tenta provisionar a TV quando `android emulator create --list-profiles` retorna `tv_1080p`. Na versão observada no CI (`1.1.17205650`), esse perfil não aparece; por isso a etapa falha explicitamente e não substitui a TV por telefone/tablet nem usa criação manual de AVD. A referência oficial de `android emulator create` documenta a seleção entre os perfis disponibilizados pela CLI, mas não documenta importação headless de perfis personalizados: [Android CLI — emulator create](https://developer.android.com/tools/agents/android-cli/commands/emulator_create).

Quando um AVD de TV compatível estiver disponível, `android emulator start --cold --headless` deverá aguardar a inicialização e a disponibilidade do ADB. O workflow também confirma que existe exatamente um emulador no estado `device` e que `sys.boot_completed=1` antes de instalar o CineHub. A inicialização é guardada em `test-evidence/google-tv-emulator-start.log`; em caso de falha, o job anexa também o estado do ADB e o logcat.

O perfil de teste pretendido usa a imagem Google TV API 36 x86_64 e framebuffer físico 3840×2160. RAM, CPU, densidade e perfis lógicos permanecem explícitos; capturas 4K só serão aceitas depois da verificação da resolução física real.

## Alternativas oficiais de teste remoto para Google TV

O Google está descontinuando o Firebase Test Lab, com encerramento previsto para **30 de setembro de 2027**, e recomenda iniciar a migração para o Developer Device Platform (DDP). Até essa data, o Test Lab permanece disponível; portanto, não há motivo para tratá-lo como indisponível agora. O DDP ainda está em Preview (pré-GA) e precisa ser avaliado quanto à disponibilidade de dispositivo TV, custos e IAM antes de substituir a cobertura atual: [FAQ oficial de descontinuação](https://firebase.google.com/docs/test-lab/migrate-faq) e [orientação de migração](https://firebase.google.com/docs/test-lab/migrate).

A documentação consultada em **23/12/2026** ainda lista os emuladores `Google TV Amati` (`AmatiTvEmulator/29`) e `Google TV` (`GoogleTvEmulator/30`) na seção de dispositivos descontinuados, com remoção planejada em 31/05/2025; o substituto `GoogleTv.arm/31` continua descrito como “available soon”. Isso não comprova que esses IDs ainda aceitem execuções. A disponibilidade real teria de ser confirmada no projeto autenticado com `gcloud firebase test android models list`: [catálogo do Test Lab](https://firebase.google.com/docs/test-lab/android/available-testing-devices).

O DDP é o destino de migração recomendado pelo Google, mas a tabela pública consultada informa 276 configurações e não apresenta uma entrada com fator de forma TV/Google TV. A API define o enum `formFactor=TV`, porém a existência do enum não significa que haja um dispositivo TV alocável. Após configurar e autenticar um projeto Google Cloud, a consulta oficial para validar disponibilidade é:

    gcloud beta device-run devices list --filter="platform=ANDROID AND formFactor=TV"

O DDP está em Preview e requer projeto Google Cloud com faturamento ativo; não será introduzido no CI sem confirmar dispositivo TV disponível, custos, permissões IAM e credenciais do projeto. Referências: [catálogo DDP](https://docs.cloud.google.com/developer-device-platform/device-run/device-catalog) e [visão geral DDP](https://docs.cloud.google.com/developer-device-platform/overview).

**Decisão para este repositório:** manter a criação local via Android CLI oficial como caminho preferencial quando o perfil TV for disponibilizado; não trocar por telefone/tablet, não voltar a ferramentas obsoletas e não adicionar dependência cloud paga sem comprovar que existe um dispositivo TV suportado e autorizado. Até lá, a execução visual/instrumentada de Google TV permanece bloqueada e não pode ser declarada aprovada.

## Perfil automatizado no CI

Quando o provisionamento Google TV estiver disponível, o perfil de laboratório será configurado para:

- limite de 1.536 MiB de RAM virtual;
- 2 vCPUs;
- resolução virtual de 1280×720.

Somente depois de criar o AVD, iniciar o sistema e instalar o CineHub, o workflow deverá executar:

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

Quando a etapa Google TV puder ser executada, o roteiro valida: inicialização do APK no Android, footprint do processo sob um limite de RAM virtual, regressões de heap Java/nativo observáveis por dumpsys meminfo, sobrevivência a eventos de trim enviados pelo Activity Manager, navegação e ciclos de encerramento/reabertura. No estado do CI registrado acima, essas verificações instrumentadas ainda não foram executadas.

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
