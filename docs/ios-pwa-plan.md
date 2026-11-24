# Plano: CineHub instalável no iPhone (PWA gratuita)

## Objetivo

Oferecer uma experiência CineHub instalável na tela inicial do iPhone pelo Safari, sem App Store, TestFlight, assinatura Apple Developer ou infraestrutura paga.

Esta é uma evolução progressiva. Instalar a interface não significa que todos os recursos Android/desktop já funcionem no Safari.

## Arquitetura gratuita

1. **Hospedagem estática:** GitHub Pages em HTTPS, usando o subpath correto do repositório.
2. **Frontend:** camada de capacidade explícita (tauri ou web), sem simular comandos nativos ausentes.
3. **Persistência:** IndexedDB/localStorage no próprio aparelho; sem sincronização remota por padrão.
4. **API opcional futura:** Cloudflare Worker Free apenas para rotas fixas e limitadas, se as cotas e garantias de segurança forem confirmadas. Sem Containers, Workers Paid, proxy aberto ou URLs arbitrárias.
5. **Atualização:** service worker para shell estático próprio, com cache versionado e estratégia segura de atualização.
6. **Reprodução:** somente fontes/formatos compatíveis com HTML5/Safari. Torrent, ExoPlayer/libmpv e integrações nativas ficam indisponíveis no iPhone.

## Estado atual confirmado

- A interface em web/ é compartilhada entre alvos Tauri.
- web/app.js depende de comandos Rust/Tauri para addons, catálogo, biblioteca, configurações, reprodução, torrent e diagnósticos.
- src-tauri inicializa o estado e o cliente HTTP no processo nativo; GitHub Pages não executa esse backend.
- Android usa player nativo e atualizador APK que não podem ser reutilizados no Safari.
- A base PWA existente mostra um aviso de compatibilidade quando não há runtime Tauri; isso é intencional e evita falsa funcionalidade.

## Etapas

### Etapa 1 — PWA estática gratuita

- Corrigir os caminhos relativos para funcionar em https://<owner>.github.io/CineHub/.
- Verificar manifesto, ícones, safe areas e service worker em subpath.
- Garantir que o fallback web não execute comandos Tauri nem quebre a UI.
- Criar testes automatizados de subpath, instalação, cache, atualização e ausência de runtime nativo.
- Preparar workflow manual de GitHub Pages, sem publicar automaticamente.

### Etapa 2 — Recursos web locais

- [x] Biblioteca pessoal independente do backend: adicionar títulos, categorias, busca, filtros e marcação de assistidos.
- [x] Persistência local, sem conta, sincronização remota ou telemetria de conteúdo.
- [x] Exportação/importação de backup JSON com validação e limites.
- [x] Instruções de instalação no iPhone e explicação transparente das limitações.
- [ ] Validar persistência e restauração em Safari real, inclusive após adicionar à Tela de Início.
- Não duplicar lógica Rust em JavaScript sem testes de contrato.

### Etapa 3 — Catálogos online gratuitos (condicional)

- Avaliar Worker Free somente para catálogos padrão e metadados, com upstreams fixos, CORS estrito, redirects validados, limites e testes SSRF.
- Confirmar que a conta e as cotas permitem uso sem cobrança.
- Se a segurança ou o limite gratuito não forem suficientes, não habilitar a API.

### Etapa 4 — Reprodução e validação real

- Validar HLS/MP4 e codecs em iPhone físico/Safari.
- Não prometer torrent, player nativo, downloads de arquivos locais ou integração Kodi.
- Testar acessibilidade, teclado, consumo de dados, offline e recuperação de falhas.

## Critérios para considerar pronto

- A PWA abre corretamente no subpath do GitHub Pages.
- O modo standalone funciona após “Adicionar à Tela de Início”.
- O service worker não armazena API privada, credenciais, streams ou mídia.
- Atualizações do shell não misturam versões.
- Recursos indisponíveis são identificados sem erros não tratados.
- Android e desktop permanecem sem regressões.
- A API, se existir, não aceita destinos de rede escolhidos pelo usuário e opera sem custos.

## Restrições de publicação

Nenhum deploy, habilitação de Pages, domínio/DNS, Worker, upgrade ou publicação será realizado automaticamente. Essas ações exigem autorização específica.

## Progresso da PR #74

A branch contém manifesto, service worker com allowlist explícita e biblioteca pessoal local com busca, filtros, marcação de assistidos e backup/importação. Catálogos, addons e reprodução continuam indisponíveis no Safari. A PWA ainda não foi publicada.
