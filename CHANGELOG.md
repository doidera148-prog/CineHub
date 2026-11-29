# Histórico de atualizações do CineHub

As notas abaixo são exibidas em Configurações → Atualizações e na confirmação antes do download. Cada nova versão deve ter uma seção própria, usando exatamente a versão de `src-tauri/tauri.conf.json`.

## 0.2.5

O addon padrão de anime foi substituído pelo Animes' season (`animes-season-addon`), validando o manifesto upstream 1.20.1. A migração remove apenas as três URLs antigas conhecidas do Anime Catalogs após validar o novo manifesto e preserva addons personalizados. O addon novo fornece apenas catálogos: Anime Seasons é exibido na Home; Anime Years exige um ano e aguarda uma futura interface de filtros. Busca, metadados e streams continuam a cargo de outros addons.

A barra superior de pesquisa agora também fica visível na aba Animes, como em Filmes e Séries. Ela usa o mesmo formulário e a mesma pesquisa global, incluindo resultados dos catálogos de anime e preservando a categoria dos títulos.

A configuração automática do Anime Catalogs no backend Rust foi alinhada à configuração da Comunidade. Ao iniciar após a atualização, o CineHub remove as duas URLs padrão antigas conhecidas — a versão limitada à pesquisa e o manifesto 0.2.4 que ainda incluía Notify.Moe — somente depois de validar o novo manifesto. Addons personalizados são preservados.

## 0.2.4

Desabilitada a lista Notify.Moe do Anime Catalogs porque o snapshot publicado pelo upstream contém somente dois títulos com referência de 2024.

## 0.2.3

A aba Animes agora usa a mesma apresentação de catálogos, fileiras e cartões de Filmes e Séries. O progresso dos episódios e os favoritos de anime continuam disponíveis em fileiras próprias.

Adicionado o Anime Catalogs à Comunidade com configuração pronta: catálogos de MyAnimeList, AniList, Kitsu, aniSearch e LiveChart, além de pesquisa e conversão de identificadores para Cinemeta. O addon fornece descoberta e metadados; a reprodução continua dependendo de addons com fontes de vídeo compatíveis.

A integração usa o projeto de código aberto [jaruba/stremio-anime-catalogs](https://github.com/jaruba/stremio-anime-catalogs), licenciado sob MIT. O addon configurado é instalado automaticamente; quem já tinha a versão antiga, limitada à pesquisa, é migrado após a validação do novo manifesto. A Comunidade também mostra o addon para consulta e gerenciamento.

## 0.2.2

Corrigida a mensagem genérica que podia aparecer como `[object Object]` quando o Android retornava um erro durante a preparação da atualização. Agora o CineHub mostra a mensagem devolvida pelo sistema, ajudando a entender o que impediu a atualização.

A mudança melhora a identificação do problema; ela não ignora falhas nem força a instalação. O APK continua sendo conferido por SHA-256 e assinatura digital, e a instalação ainda depende da confirmação apresentada pelo Android.

## 0.2.1

O atualizador interno do Android e Google TV passou a consultar novas versões diretamente nas GitHub Releases. A verificação pode ocorrer automaticamente ao iniciar o aplicativo (com intervalo de seis horas) ou manualmente em Configurações.

Antes de baixar, o CineHub pede sua confirmação. Depois verifica a integridade, a identidade do pacote e a assinatura do APK, e encaminha a instalação ao instalador oficial do Android, que também solicita confirmação.

Esta versão também corrigiu a autorização dos comandos nativos do atualizador e atualizou a dependência de segurança `cookie` para a versão `0.18.3`.
