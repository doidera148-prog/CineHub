# Android: profiling de memória sem TV Box física

**Falha histórica de provisionamento Google TV (23/12/2026):** no run `51459085969`, SHA `9350563a685be17502383737776c536496a88bdd`, a Android CLI `1.1.17205650` não listou `tv_1080p`. O job encerrou antes de criar/iniciar o AVD de TV, instalar o CineHub ou gerar capturas/testes instrumentados. Esse registro é histórico e não descreve o resultado de execuções posteriores.

## Gerenciamento do emulador Google TV no CI

O job mantém a Android CLI oficial para a instalação dos pacotes SDK, mas usa [ReactiveCircus Android Emulator Runner](https://github.com/ReactiveCircus/android-emulator-runner) para criar e iniciar o AVD Google TV. A Action oficial do Marketplace está fixada no commit upstream `a421e43855164a8197daf9d8d40fe71c6996bb0d` (release `v2.38.0`), que contém as dependências empacotadas; não se usa uma tag móvel.

**Esta é uma exceção delimitada às recomendações atuais do Google:** a implementação da Action ainda usa internamente `sdkmanager`, `avdmanager` e o executável `emulator`. Esses comandos estão depreciados pelo Google em favor da Android CLI. A Action é adotada aqui porque reconhece o target `google-tv` e o perfil de hardware `tv_1080p`, enquanto a versão da Android CLI disponível no runner não lista esse perfil. Esta escolha resolve a lacuna operacional do CI, mas não é apresentada como recomendação oficial do Google nem como conformidade com a nova CLI. A exceção fica restrita ao provisionamento/boot do AVD; os testes e critérios de aprovação continuam pertencendo ao CineHub.

A configuração da Action usa API 37 para a plataforma/compile SDK e imagem `system-images;android-36;google-tv;x86_64`, perfil real `tv_1080p`, 2 vCPUs, 1.536 MiB de RAM e heap de 256 MiB. O workflow mantém KVM habilitado e sobrescreve explicitamente o GPU default da Action com `-gpu auto`; o modo `swiftshader_indirect` não é usado.

Antes do boot, `.github/scripts/configure-google-tv-avd.sh` valida a imagem Google TV e ajusta o framebuffer do AVD para **3840×2160** com densidade inicial de **640 dpi**, 2 CPUs e 1.536 MiB de RAM. A densidade inicial xxxhdpi é intencional: o WindowManager carrega `config_maxUiWidth` ao criar o display; trocar a densidade depois do boot não atualizou de forma confiável esse limite interno no AVD API 36. A Action inicia o emulador e fornece `ANDROID_SERIAL`; `tests/android/run-google-tv-emulator.sh` valida novamente a imagem/configuração, estado ADB e boot completo antes de instalar o APK de produção e executar o roteiro existente. O restante do job não foi transferido para a Action: permanecem os testes instrumentados Compose, D-pad/OK/Back, a Home da Activity de produção, screenshots, gravação MP4, relatórios JUnit, logcat e perfil de memória.

A versão fixada da Action verifica `sys.boot_completed`, mas esse sinal não garante que o serviço Android `input` já esteja registrado. O pre-launch instala `.github/scripts/google-tv-adb-wrapper.sh`: somente a chamada interna `adb -s emulator-PORT shell input keyevent 82` aguarda `service check input` por até 30 segundos. O evento é enviado uma única vez, depois de o serviço existir; todos os outros comandos ADB passam diretamente ao binário original. O timeout é fatal e impede que o job prossiga com o emulador parcialmente inicializado. A espera local acompanha a correção proposta em [ReactiveCircus#495](https://github.com/ReactiveCircus/android-emulator-runner/pull/495), ainda não incorporada à release fixada.

### Matriz de resolução validada

- **720p:** 1280×720, 213 dpi.
- **1080p:** 1920×1080, 320 dpi.
- **4K:** framebuffer físico 3840×2160 e densidade inicial 640 dpi. O AVD já inicia em xxxhdpi; após testar as resoluções menores, o script executa `wm density reset` e `wm size reset`, restaurando a configuração nativa sem override e esperando 960×540 dp. Isso evita depender de uma atualização dinâmica do limite `mMaxUiWidth` depois de o WindowManager ter sido inicializado. Esse perfil representa a geometria lógica 4K do AVD de CI; não afirma que todos os aparelhos comerciais 4K usem densidade física de 640 dpi.

Os perfis 720p/1080p aplicam overrides de resolução e densidade depois do boot; em 4K, ambos os overrides são removidos para voltar ao framebuffer/densidade com que o AVD iniciou.

As capturas só são aceitas quando o AVD continua usando a Activity Compose de produção e a CI verifica os valores físicos e lógicos do Display, incluindo `cur`, `app`, densidade e `config_maxUiWidth`. Um perfil de telefone redimensionado não substitui o AVD Google TV. O fato de a Action usar um perfil de TV não aprova o teste por si só: a imagem/tag, framebuffer e evidências precisam passar os gates do script.

A configuração e o perfil AVD são anexados ao artefato de evidências antes do boot e após a inicialização. O AVD é criado novamente a cada runner; apenas a imagem imutável do sistema é armazenada em cache, nunca o AVD ou o userdata mutável.

### Android Mobile

O AVD Mobile permanece no fluxo oficial Android CLI: usa o perfil `medium_phone`, valida a imagem Google APIs/Google Play x86_64 selecionada pela ferramenta, inicia com `android emulator start --cold --headless` e executa `tests/android/run-mobile-emulator.sh`. A configuração Mobile continua separada da Google TV e não pode ser usada como evidência de layout/controle remoto de TV.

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
