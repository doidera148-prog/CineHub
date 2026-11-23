# Atualizador interno Android / Google TV

O atualizador Android consulta a última release pública do CineHub no GitHub e seleciona o APK correspondente à primeira ABI compatível do aparelho.

## Comportamento

- Ao iniciar o aplicativo, o CineHub faz uma verificação silenciosa se a última consulta bem-sucedida tiver ocorrido há pelo menos 6 horas.
- A tela **Configurações → Atualizações** permite verificar manualmente a qualquer momento, sem respeitar esse intervalo.
- Quando há uma versão nova, a ação muda para **Atualizar** e apresenta as notas da versão. Nenhum APK é baixado sem a confirmação explícita do usuário.
- O download e a preparação da instalação são acompanhados pelo indicador de atividade do próprio CineHub. A instalação continua sob controle do PackageInstaller do Android e exige a confirmação final do sistema.
- Se o Android ainda não autorizou a instalação de apps desta origem, o CineHub direciona o usuário à configuração apropriada. Depois de retornar, basta tocar em **Atualizar** novamente.

## Segurança e instalação

- O endpoint de metadados é fixo em `api.github.com/repos/doidera148-prog/CineHub/releases/latest`.
- Somente tags `build-N` são aceitas.
- O APK precisa ser um asset oficial da release, vir por HTTPS e fornecer o digest SHA-256 publicado pela API do GitHub.
- Depois do download, o app confere o tamanho, SHA-256, identificador de pacote e `versionCode` extraído do APK.
- O CineHub compara os certificados de assinatura do APK baixado com os do aplicativo instalado. O PackageInstaller do Android também realiza suas próprias verificações antes de substituir o pacote.
- O app não usa instalação silenciosa. O usuário confirma a instalação na interface do sistema Android.

O workflow calcula `versionCode = 2.000.000 + GITHUB_RUN_NUMBER`. O valor fica acima do código derivado do SemVer usado pelos APKs legados e aumenta a cada execução do workflow. Builds de PR usam uma chave descartável e não são atualizações compatíveis com instalações de produção.

A permissão `REQUEST_INSTALL_PACKAGES` é necessária para solicitar instalação de APKs fora de uma loja. A distribuição atual é por GitHub Releases/sideload; antes de publicar na Google Play é necessário reavaliar a política da loja para essa permissão. Em aparelhos comuns, o Android ainda exige autorização de origem e confirmação da instalação.

## Limites desta primeira etapa

O atualizador desktop do Tauri permanece separado: exige geração e guarda segura de uma chave de assinatura Tauri, configuração da chave pública no app e assinatura dos instaladores publicados. Nenhuma chave privada é armazenada no repositório.

## Notas de versão exibidas no aplicativo

O corpo de cada GitHub Release é extraído da seção correspondente à versão em `CHANGELOG.md`. O job de publicação lê a versão de `src-tauri/tauri.conf.json` e exige exatamente uma seção com esse número. Assim, as notas mostradas em **Configurações → Atualizações** e antes da confirmação do download descrevem a versão que será instalada. Uma versão sem notas correspondentes interrompe a publicação em vez de mostrar uma descrição genérica.
