# Integração do AnimeStream

O CineHub instala automaticamente o addon **AnimeStream** e o disponibiliza em Addons → Comunidade para consulta e gerenciamento.

- Projeto: https://github.com/Zen0-99/animestream-addon
- Manifesto oficial: https://animestream-addon.keypop3750.workers.dev/manifest.json
- ID validado: `community.animestream`
- Versão do manifesto validado: `1.6.0`
- Tipos Stremio: `anime`, `series` e `movie`
- Recursos publicados: `catalog` e `meta`
- Prefixos globais: `tt`, `kitsu` e `mal`
- Prefixos de `meta`: `tt`, `kitsu` e `mal`

## Catálogos publicados

O manifesto consultado declara cinco catálogos:

- **Top Rated** (`anime-top-rated`): ranking geral; filtro opcional `genre`.
- **Season Releases** (`anime-season-releases`): lançamentos por temporada/ano; filtro opcional `genre`.
- **Currently Airing** (`anime-airing`): animes em exibição; filtro opcional `genre` (dia da semana).
- **Movies** (`anime-movies`): filmes; filtro opcional `genre`.
- **Anime Series** (`anime-series-search`): pesquisa por `search`, obrigatório.
- **Anime Movies** (`anime-movies-search`): pesquisa por `search`, obrigatório.

Os dois últimos catálogos são catálogos de pesquisa. O backend atual do CineHub inclui na Home apenas catálogos sem extras obrigatórios; por isso, eles não geram trilhos vazios na Home. Os quatro catálogos de descoberta são elegíveis para a aba Animes. Os filtros opcionais são anunciados no manifesto, mas a interface ainda não oferece seleção genérica de extras; os resultados padrão do provedor são usados.

O manifesto também declara `skip` opcional nos catálogos de descoberta, permitindo paginação pelo comando `catalog_page`.

## Metadados, temporadas e reprodução

O recurso `meta` é declarado para `anime`, `series` e `movie`, com prefixos `tt`, `kitsu` e `mal`. Isso permite ao CineHub consultar o AnimeStream para metadados de IDs compatíveis. A qualidade e a completude de cada resposta continuam dependendo do provedor externo.

O AnimeStream não declara recursos `stream` nem `subtitles`. A reprodução e as legendas continuam a cargo dos addons já instalados. O CineHub não cria um player ou pipeline separado para anime.

A existência de Season Releases não significa que o provedor exponha uma árvore universal de franquias ou agrupe automaticamente todas as temporadas de cada obra. A estrutura de episódios exibida depende do retorno de metadados para o ID selecionado.

## Migração segura

Na inicialização, o CineHub baixa e valida o novo manifesto antes de alterar a lista persistida. Após a validação:

1. Instala ou atualiza a entrada padrão do AnimeStream.
2. Remove somente a URL padrão anterior do Animes' season e as URLs legadas explicitamente conhecidas do Anime Catalogs.
3. Preserva addons personalizados e outras instalações com URLs diferentes.
4. Se o manifesto não puder ser baixado, mantém o estado salvo e tenta novamente na próxima inicialização.

A atualização do manifesto padrão compara ID e versão; não regrava o arquivo em toda inicialização quando nada mudou.

## Dados e responsabilidade

O CineHub consulta os recursos publicados pelo serviço externo e não incorpora os catálogos ao binário. A disponibilidade, os dados, os termos e a política de privacidade são controlados pelo projeto AnimeStream e seus provedores. A integração não representa endosso nem controle do CineHub sobre esses serviços.
