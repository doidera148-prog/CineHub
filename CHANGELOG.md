# Histórico de atualizações do CineHub

As notas abaixo são exibidas em Configurações → Atualizações e na confirmação antes do download. Cada nova versão deve ter uma seção própria, usando exatamente a versão de `src-tauri/tauri.conf.json`.

## 0.2.3

A aba Animes agora apresenta catálogos de tendências, popularidade, títulos em exibição e melhores avaliações do MyAnimeList, AniList, Kitsu e LiveChart, além da pesquisa do Kitsu. Os resultados usam os mesmos cartões, fileiras, detalhes e paginação de filmes e séries.

A configuração automática do Anime Catalogs foi ampliada. Na primeira inicialização após esta versão, o CineHub troca o manifesto antigo, que oferecia somente pesquisa, pela configuração com catálogos. A migração remove apenas o endereço antigo conhecido e preserva addons personalizados; se o novo manifesto não puder ser baixado, a instalação anterior permanece até uma nova tentativa.

## 0.2.2

Corrigida a mensagem genérica que podia aparecer como `[object Object]` quando o Android retornava um erro durante a preparação da atualização. Agora o CineHub mostra a mensagem devolvida pelo sistema, ajudando a entender o que impediu a atualização.

A mudança melhora a identificação do problema; ela não ignora falhas nem força a instalação. O APK continua sendo conferido por SHA-256 e assinatura digital, e a instalação ainda depende da confirmação apresentada pelo Android.

## 0.2.1

O atualizador interno do Android e Google TV passou a consultar novas versões diretamente nas GitHub Releases. A verificação pode ocorrer automaticamente ao iniciar o aplicativo (com intervalo de seis horas) ou manualmente em Configurações.

Antes de baixar, o CineHub pede sua confirmação. Depois verifica a integridade, a identidade do pacote e a assinatura do APK, e encaminha a instalação ao instalador oficial do Android, que também solicita confirmação.

Esta versão também corrigiu a autorização dos comandos nativos do atualizador e atualizou a dependência de segurança `cookie` para a versão `0.18.3`.
