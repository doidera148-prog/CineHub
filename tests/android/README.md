# Android: escopo temporário durante a reconstrução da interface

A interface Android/Google TV (Compose, D-pad, Home, pesquisa, detalhes, addons, biblioteca, configurações e controladores de reprodução) foi retirada para uma reconstrução independente.

O aplicativo Android mantém o runtime Tauri/WebView, serviços locais, updater, proxy, torrent e o motor Media3. Até a nova interface ser criada, o WebView não exibe as telas antigas; o Media3 mantém somente a superfície de vídeo, sem controladores visuais nativos.

## Validações mantidas

- O job Android compila APKs para as ABIs configuradas, valida identidade, versionCode, permissões e assinaturas V1/V2/V3.
- `tests/android/test-android-apk-abi-detection.sh` verifica a seleção correta do APK por ABI, sem regressão de SIGPIPE.
- `tests/android/test-adb-shell-retry.sh` verifica o tratamento de falhas transitórias do ADB.
- `tests/python/test_tauri_android_lifecycle_patch.py` preserva a validação do patch genérico de ciclo de vida do WebView Tauri.
- Testes unitários do Media3, validação de URL, codecs, telemetria, erros de playback e proteção de lifecycle continuam no projeto.
- `TauriPluginLifecycleInstrumentedTest` roda em um único emulador Android Mobile API 35 para validar a recriação da Activity e a substituição da WebView; ele cobre o runtime Tauri, não a interface do produto.

## Perfil manual de torrent

`tests/android/profile-torrent-memory.sh` continua disponível para medir consumo do processo durante uma sessão de torrent e reprodução. Ele é uma ferramenta de profiling, não um teste automatizado de interface.

## Interface

Nenhum teste de Compose, screenshots, D-pad, foco, navegação de TV ou AVD Google TV permanece no pipeline. Esses testes só serão reintroduzidos junto com a nova implementação e critérios de aceitação correspondentes.
