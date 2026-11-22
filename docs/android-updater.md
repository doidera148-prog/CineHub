# Atualizador interno Android / Google TV

O atualizador Android consulta a última release pública do CineHub no GitHub e seleciona o APK correspondente à primeira ABI compatível do aparelho. A tela continua em **Configurações → Atualizações**.

## Segurança e instalação

- O endpoint de metadados é fixo em `api.github.com/repos/doidera148-prog/CineHub/releases/latest`.
- Somente tags `build-N` são aceitas.
- O APK precisa ser um asset oficial da release, vir por HTTPS e fornecer o digest SHA-256 publicado pela API do GitHub.
- Depois do download, o app confere o tamanho, SHA-256, identificador do pacote e `versionCode` extraído do APK.
- O APK validado é mantido em um diretório privado do aplicativo e exposto ao instalador somente por um `content://` URI emitido por um `FileProvider` dedicado, não exportado e com acesso temporário de leitura.
- A instalação é aberta pelo fluxo padrão `Intent.ACTION_VIEW` com MIME `application/vnd.android.package-archive`. O instalador de pacotes do Android faz a validação final da assinatura e exige confirmação do usuário.
- O CineHub não declara `REQUEST_INSTALL_PACKAGES`, não consulta a permissão de instalação de fontes desconhecidas, não cria sessões `PackageInstaller` e não instala silenciosamente.
- Os APKs antigos e downloads parciais desse atualizador são removidos no início da próxima tentativa de download. O APK atual não é apagado imediatamente após abrir o instalador, para que o sistema consiga lê-lo depois que o CineHub sair de foco.

O Android pode aplicar avisos, bloqueios ou controles adicionais ao instalar aplicativos obtidos fora de uma loja. Esses controles pertencem ao sistema e não são ignorados pelo CineHub. O uso do instalador padrão reduz o privilégio solicitado pelo app, mas **não garante** que o Play Protect deixe de exibir alertas: a reputação e a análise do APK são decisões independentes do mecanismo de instalação.

O workflow calcula `versionCode = 2.000.000 + GITHUB_RUN_NUMBER`. O valor fica acima do código derivado do SemVer usado pelos APKs legados (CineHub 0.2.0) e aumenta a cada execução do workflow. Builds de PR usam uma chave descartável e não são atualizações compatíveis com instalações de produção.

## Limites

A distribuição atual é por GitHub Releases/sideload e a confirmação sempre ocorre na interface do Android. O atualizador desktop do Tauri será uma etapa separada: exige geração e guarda segura de uma chave de assinatura Tauri, configuração da chave pública no app e assinatura dos instaladores publicados. Nenhuma chave privada é armazenada no repositório.
