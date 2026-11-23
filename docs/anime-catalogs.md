# Integração do Anime Catalogs

O CineHub disponibiliza o **Anime Catalogs** na seção Addons → Comunidade usando o serviço hospedado do projeto de referência:

- Projeto: https://github.com/jaruba/stremio-anime-catalogs
- Licença declarada pelo repositório: MIT
- Versão do addon integrada: 1.0.3
- Manifesto configurado: Anime Catalogs hospedado em `1fe84bc728af-stremio-anime-catalogs.baby-beamup.club`

## Configuração aplicada

A URL do manifesto é montada pelo CineHub com a mesma convenção de configuração do addon original. Ela ativa a pesquisa, a conversão de identificadores para Cinemeta e os catálogos disponíveis com dados no repositório de referência:

- MyAnimeList: Top All Time, Top Airing, Popular e Most Favorited
- AniList: Trending Now, Popular This Season, Upcoming Next Season, All Time Popular e Top Anime
- Kitsu: Top Airing, Most Popular, Highest Rated e Newest
- aniSearch: Top All Time, Trending e Popular
- LiveChart.me: Popular
- Notify.Moe: Airing Now

As listas AniDB e LiveChart Top Rated foram deixadas desativadas nesta configuração porque os respectivos arquivos de catálogo no repositório consultado estavam vazios. A seleção pode ser alterada futuramente conforme a disponibilidade das fontes.

## Como funciona no CineHub

O CineHub instala o manifesto configurado como qualquer outro addon Stremio. Seus catálogos são publicados com o tipo nativo `anime`; a busca usa o catálogo de pesquisa do próprio addon. O backend atual do CineHub já consulta catálogos do tipo `anime`, mantém a paginação e solicita os metadados pelos recursos publicados.

O addon fornece **catálogos e metadados**, não streams de vídeo. Para assistir, o usuário precisa ter addons de reprodução compatíveis instalados. A opção Cinemeta melhora a interoperabilidade dos identificadores quando há mapeamento para IMDb.

A integração não instala o serviço automaticamente: o usuário confirma a instalação na Comunidade. O CineHub não incorpora as bases de dados do addon ao binário; consulta o manifesto público configurado e os endpoints do serviço, sujeitos à disponibilidade e às políticas dos provedores externos.

## Atribuição

O projeto `jaruba/stremio-anime-catalogs` é desenvolvido e mantido por seu autor. Esta integração usa o manifesto hospedado e a configuração prevista pelo addon; não representa endosso nem controle do CineHub sobre os serviços externos. Consulte o repositório de origem para os termos completos da licença MIT.
