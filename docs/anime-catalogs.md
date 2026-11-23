# Catálogos de anime

O CineHub utiliza o addon de terceiros [Anime Catalogs, de jaruba](https://github.com/jaruba/stremio-anime-catalogs), publicado sob a licença MIT e hospedado no serviço público do próprio projeto. O CineHub não incorpora nem modifica o código-fonte desse addon; ele instala seu manifesto Stremio pré-configurado e consome os recursos publicados pelo serviço.

## Listas habilitadas

A configuração padrão expõe as seguintes listas:

- **MyAnimeList:** Top All Time, Top Airing e Popular.
- **AniList:** Trending Now, Popular This Season e All Time Popular.
- **Kitsu:** Top Airing, Most Popular e Highest Rated.
- **LiveChart.me:** Popular.
- **Pesquisa:** Kitsu Search.

As listas retornam metadados no protocolo Stremio. O CineHub usa as mesmas fileiras, cartazes, cartões e botão de paginação das abas Filmes e Séries. Ao abrir um resultado, mantém o contexto de anime mesmo quando o addon informa o tipo técnico `series` ou `movie`; assim, detalhes, episódios, favoritos e progresso continuam associados à aba Animes.

## Atualização da instalação existente

Versões anteriores pré-instalavam o mesmo addon com apenas a opção de pesquisa habilitada. Na primeira inicialização da versão 0.2.3, o CineHub baixa e valida o manifesto configurado antes de substituir esse endereço legado. Somente a URL antiga conhecida é removida; addons que o usuário instalou ou configurou por conta própria são preservados. Se a rede impedir o download do novo manifesto, a instalação antiga permanece e a tentativa será repetida em uma inicialização posterior.
