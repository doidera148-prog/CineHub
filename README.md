# CineHub

Aplicativo de mídia multiplataforma, escrito em Rust + Tauri 2, com interface em HTML/CSS/JavaScript. O CineHub consome addons compatíveis com o protocolo do Stremio e reúne catálogos, metadados, fontes de vídeo, legendas, reprodução por torrent e integração opcional com Kodi.

> O CineHub não fornece nem hospeda conteúdo. O usuário é responsável por instalar addons e abrir fontes que tenha autorização para acessar.

## Plataformas

- **Android e Google TV:** APK único com runtime Tauri/WebView isolado e motor de reprodução Media3/ExoPlayer. A interface Android/Google TV anterior (Compose, Home, navegação, foco e controles visuais) foi removida para reconstrução. Até a nova interface existir, o WebView Android não carrega a UI web antiga.
- **Windows:** o build de release inclui libmpv/FFmpeg e usa WebView2 com DirectComposition para compor a interface e a superfície de vídeo na mesma janela. O build com a feature `mpv` ativa esse caminho por padrão; `CINEHUB_DISABLE_WEBVIEW2_COMPOSITION=1` força o host HWND convencional para diagnóstico. Builds locais sem a feature `mpv` usam o player do WebView.
- **Linux e macOS:** pacotes desktop Tauri; reprodução pelo player disponível no WebView quando o player nativo não está habilitado.
- **iOS:** não é alvo de build nem de teste.

## Recursos

### Experiência visual

- Abertura cinematográfica ao iniciar no desktop, com animação leve, opção de pular por `Esc`/Voltar e sons originais sintetizados localmente. A animação, o som da abertura e os sons de navegação podem ser configurados em **Configurações → Intro e sons**; os sons começam somente após uma ação do usuário.

### Catálogos e addons

- Compatibilidade com o protocolo de addons do Stremio: `manifest`, `catalog` (incluindo busca), `meta`, `stream` e `subtitles`.
- Cinemeta e Animes' season são instalados automaticamente na primeira execução. O addon de anime fornece catálogos de temporadas recentes; o arquivo por ano exige filtro ainda não exposto pela interface. Ele não oferece busca, metadados nem streams próprios; detalhes e reprodução dependem dos demais addons instalados.
- Abas separadas para filmes, séries e animes; a aba Animes usa a mesma estrutura de fileiras e cartões das outras categorias, preservando o progresso e a biblioteca pessoal.
- Personalização da Home: reordene, oculte e renomeie fileiras de qualquer addon em "Personalizar Home". As preferências ficam no armazenamento local da instalação; "Continuar assistindo" não pode ser ocultada nem movida.
- A barra superior de pesquisa fica disponível nas abas Filmes, Séries e Animes, usando a pesquisa global dos addons e mantendo a categoria nos resultados.
- Catálogo de addons da comunidade, com verificação de disponibilidade do manifesto e indicadores de estado.
- Instalação e gerenciamento de addons pela interface.
- Fontes de addons podem fornecer metadados, streams, faixas de áudio e legendas, conforme o que cada addon publica.

### Reprodução

- **Android/Google TV:** o motor nativo AndroidX Media3/ExoPlayer permanece no plugin. A integração visual antiga com a interface Compose foi removida; os novos controles e fluxos de reprodução ainda serão reconstruídos.
- **Windows:** player nativo libmpv/FFmpeg, sem limitar a escolha pela extensão do arquivo. O renderizador D3D11 apresenta o vídeo em uma swap chain compartilhada com a árvore DirectComposition do WebView2; os controles HTML do CineHub incluem pausa, busca, volume, mudo, tela cheia e seleção de faixas de áudio/legenda. A recuperação automática após perda do dispositivo D3D11 faz uma única tentativa por reprodução.
- **Linux e macOS:** player baseado em Video.js/WebView; o player nativo só é usado se estiver habilitado em uma compilação específica.
- Proxy HTTP local para streams HTTP/HTTPS, com suporte a respostas em blocos, solicitações Range e reescrita de playlists HLS e seus recursos filhos.
- A interface oferece recuperação para buscas de fontes sem resultado, incluindo tentar novamente, atualizar e limpar filtros quando essas ações estão disponíveis.

### Torrents

- Motor BitTorrent local baseado em librqbit; aceita links `magnet:` e arquivos `.torrent`.
- Servidor HTTP local em loopback para reprodução progressiva e solicitações Range.
- Identifica arquivos de vídeo de torrents com múltiplos episódios e permite selecionar o arquivo/episódio sem abrir outro magnet.
- Tokens de streaming separados por seleção de episódio para evitar que requisições HTTP antigas passem a apontar para o episódio recém-selecionado.
- Estatísticas de rede incluem estado, velocidade, peers e progresso.

### Android e Google TV — reconstrução da interface

- A interface antiga foi retirada integralmente do fluxo Android: Home, catálogos, pesquisa, detalhes, addons, biblioteca, configurações, foco e navegação D-pad.
- Android/Tauri carrega somente telemetria, diagnóstico do atualizador e `web/android-runtime.js`; o HTML da UI desktop permanece inerte e é removido do DOM nesse caminho.
- O manifesto e o patch Leanback continuam configurando o APK como compatível com Google TV. Isso não significa que a interface antiga esteja ativa.
- Navegação, foco e controles visuais serão reintroduzidos junto com a nova implementação, sem reaproveitar o controlador WebView anterior.

### Biblioteca e integrações

- Biblioteca local, favoritos e progresso de reprodução.
- Exportação e importação de dados da biblioteca.
- Integração opcional com Kodi via JSON-RPC: conecta a uma instância configurada pelo usuário, lista addons de vídeo e solicita reprodução no próprio Kodi. Veja [docs/kodi.md](docs/kodi.md).

## Arquitetura e estrutura

Para uma visão dos fluxos internos, limites e responsabilidades dos módulos, consulte [docs/architecture.md](docs/architecture.md).

```
web/
  index.html                 estrutura da interface
  app.js                     rotas, telas, catálogos, detalhes e integração com addons
  lib.js                     utilitários compartilhados
  style.css                  estilos gerais
  android-runtime.js         runtime mínimo do WebView Android/Tauri
  accessibility.js           recursos de acessibilidade da UI web desktop/PWA
  torrent-playback.js        fluxo de reprodução por torrent
  kodi.js                    interface de integração Kodi
  vendor/                    bibliotecas web empacotadas
  fonts/                     fontes locais

src-tauri/
  src/
    addon.rs                 cliente Stremio, validação de destinos e cache
    commands.rs              comandos Tauri usados pela interface
    media_proxy.rs           proxy HTTP/HLS local para fontes de vídeo
    player.rs                integração opcional desktop com libmpv
    torrent.rs               motor BitTorrent e servidor local de streaming
    kodi.rs                  cliente Kodi JSON-RPC
    store.rs                 persistência dos addons instalados
    skip.rs                  segmentos de reprodução
    diag.rs                  diagnósticos
  plugins/tauri-plugin-exoplayer/
                             player Android/Google TV baseado em Media3
  google-tv/
    patch_manifest.py        ajustes do manifesto Android para Google TV
    Cinehub.png              banner do launcher de TV
  capabilities/              permissões Tauri

tests/
  web/                       testes de fumaça Playwright
src-tauri/tests/
  addon_integration.rs       testes de integração do cliente de addons

docs/
  kodi.md                    configuração da integração Kodi
  architecture.md            visão técnica dos fluxos e limites
.github/
  workflows/build.yml        testes, lint e builds desktop/Android
  workflows/cleanup-actions.yml limpeza semanal do histórico do Actions
  scripts/                   utilitários de build
```

## Segurança

- O cliente de addons e o proxy de mídia aceitam somente URLs HTTP/HTTPS com host válido e sem credenciais embutidas.
- Destinos privados, loopback, locais e reservados são bloqueados no acesso a addons e pelo proxy de mídia; a resolução DNS usada na conexão também filtra IPs não públicos.
- Redirecionamentos de addons e proxy são limitados e revalidados.
- O proxy de mídia escuta somente em `127.0.0.1`, usa tokens aleatórios e limita o tempo de vida e a quantidade de sessões.
- O proxy encaminha somente cabeçalhos selecionados de `proxyHeaders.request`: `authorization`, `cookie`, `origin`, `referer` e `user-agent`.
- O proxy suporta HTTP progressivo e HLS. **DASH (.mpd) não está habilitado.**
- O acesso a endereços privados é uma exceção separada e explícita na integração Kodi, que exige o endereço/IP informado pelo usuário e não faz descoberta da rede.
- Respostas de addons têm limite de 8 MiB; legendas têm limite de 2 MiB. O cache de catálogo/metadados/fontes tem TTL de 10 minutos e limites de entradas/tamanho.
- O armazenamento local de addons preserva dados corrompidos para diagnóstico em vez de sobrescrevê-los silenciosamente.
- As exceções RustSec em `src-tauri/deny.toml` são restritas a avisos INFO de crates sem manutenção; devem ser reavaliadas quando as dependências-pai forem atualizadas e não substituem a correção de vulnerabilidades.

## Testes

Testes Rust:

```bash
cargo test --manifest-path src-tauri/Cargo.toml
```

Teste de fumaça web:

```bash
cd tests/web
npm ci
npx playwright install --with-deps chromium
npm test
```

Verificações de lint usadas no CI:

```bash
cargo fmt --manifest-path src-tauri/Cargo.toml --all -- --check
cargo clippy --manifest-path src-tauri/Cargo.toml --all-targets -- -D warnings
node --check web/app.js
node --check tests/web/smoke.mjs
```

Os testes de integração Rust usam um addon falso e validam rotas do protocolo, cache, limites de resposta e bloqueio de destinos de rede não permitidos. O Playwright abre as rotas da interface em Chromium com backend simulado.

## Desenvolvimento

### Requisitos gerais

- Rust estável via rustup.
- Tauri CLI 2.
- Node.js 24 para os testes web e as ferramentas JavaScript do CI.

Instale o CLI:

```bash
cargo install tauri-cli --version "^2" --locked
```

### Linux

Dependências do sistema usadas no CI:

```bash
sudo apt-get install libwebkit2gtk-4.1-dev libgtk-3-dev librsvg2-dev libayatana-appindicator3-dev
```

### Windows

WebView2 (normalmente presente nas versões atuais do Windows). O build padrão sem a feature `mpv` usa Video.js/HTML5. Para reproduzir o build de release do CI, também é necessário preparar as DLLs de desenvolvimento do libmpv x86_64 e compilar com `--features mpv` e a configuração `tauri.windows.conf.json`.

### macOS

Xcode Command Line Tools.

### Executar desktop

```bash
cd src-tauri
cargo tauri dev
cargo tauri build
```

### Android e Google TV

Requer Java 17, Android SDK/NDK e as variáveis `ANDROID_HOME` e `NDK_HOME`.

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android
cd src-tauri
cargo tauri android init
python3 google-tv/patch_manifest.py gen/android/app/src/main/AndroidManifest.xml
cargo tauri android dev
cargo tauri android build --apk
```

O patch de manifesto adiciona o launcher Leanback, declara toque opcional e configura o banner da TV. O CI executa esse patch antes de gerar os APKs. Ele preserva a identificação do aplicativo para Google TV, independentemente da interface temporariamente removida.

## Builds automáticos e releases

O workflow [build.yml](.github/workflows/build.yml) roda em pushes para `main` (exceto alterações apenas em arquivos Markdown), pull requests e execução manual. O workflow [cleanup-actions.yml](.github/workflows/cleanup-actions.yml) remove semanalmente execuções concluídas com mais de 30 dias; também pode ser iniciado manualmente com período de retenção configurável e modo de simulação. As Actions externas são fixadas por SHA de commit; o Dependabot acompanha atualizações semanais para revisão.

- **Testes:** suíte Rust.
- **Lint e segurança:** rustfmt, Clippy, sintaxe JavaScript, `cargo-deny` (advisories, licenças e fontes) e `npm audit --audit-level=high`; essas verificações são bloqueantes.
- **Web:** teste de fumaça Playwright.
- **Desktop:** Linux, Windows e macOS. No Windows, o workflow compila o player integrado com libmpv/FFmpeg e inclui as DLLs necessárias no pacote; Linux e macOS usam Video.js/WebView no build padrão.
- **Android:** APKs separados por ABI para arm64-v8a, armeabi-v7a, x86 e x86_64. A CI mantém testes do runtime Tauri/Activity/WebView, mas não executa testes de UI Android/Google TV enquanto a nova interface não existir.
- **Release:** publica os artefatos somente quando testes, lint, smoke web, todos os builds desktop (Linux, Windows e macOS) e Android passam; mantém as 10 releases automáticas mais recentes.

Os artefatos de cada execução também ficam disponíveis na aba **Actions** do GitHub.

### Assinatura Android

Se os segredos de assinatura não estiverem configurados, o CI usa uma chave temporária. O APK instala, mas builds seguintes terão assinatura diferente e exigirão desinstalar a versão anterior. Para atualizações no local, configure em **Settings → Secrets and variables → Actions**:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

Guarde o keystore original em local seguro: perder a chave impede assinar atualizações compatíveis com instalações anteriores.

## Limitações conhecidas

- A reprodução depende dos formatos, codecs, cabeçalhos e disponibilidade fornecidos pela fonte e do suporte do player/dispositivo.
- O proxy não oferece suporte a DASH (.mpd).
- O Android pode bloquear fontes HTTP sem criptografia conforme a configuração de segurança do sistema.
- A busca e paginação de catálogos dependem de cada addon implementar os parâmetros correspondentes.
- O catálogo comunitário verifica manifestos e disponibilidade, mas isso não garante que todos os streams de um addon funcionarão nem constitui auditoria de segurança do código/serviço do addon.
- A biblioteca e o progresso ficam no aparelho. No Android, os dados exportados ficam inicialmente no diretório privado do app; transferi-los para outro aparelho exige compartilhar o arquivo exportado por um meio externo.
- A compatibilidade de formatos e codecs varia entre Android, WebView, libmpv e sistema operacional.

## Licença

GPL-3.0-or-later. Consulte [LICENSE](LICENSE) e [NOTICE.md](NOTICE.md) para avisos de direitos autorais, código anterior e fontes tipográficas.
