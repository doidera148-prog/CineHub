# Integração do Anime Catalogs

O CineHub instala automaticamente o **Anime Catalogs** com a configuração abaixo e também o disponibiliza em Addons → Comunidade para consulta e gerenciamento, usando o serviço hospedado do projeto de referência:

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

As listas AniDB e LiveChart Top Rated foram deixadas desativadas nesta configuração porque os respectivos arquivos de catálogo no repositório consultado estavam vazios. Notify.Moe também permanece desabilitado: o arquivo estático `db/notifymoe_airing-now.json` do upstream contém somente dois metadados, ambos com referência de lançamento de 2024. Isso evita exibir resultados antigos em uma lista apresentada como títulos em exibição.

## Como funciona no CineHub

O CineHub instala o manifesto configurado como qualquer outro addon Stremio. Seus catálogos são publicados com o tipo nativo `anime`; a busca usa o catálogo de pesquisa do próprio addon. A aba Animes mantém visível a mesma barra superior de pesquisa global usada em Filmes e Séries; ao pesquisar, o CineHub consulta os catálogos de anime e preserva a categoria nos resultados. O backend atual do CineHub já consulta catálogos do tipo `anime`, mantém a paginação e solicita os metadados pelos recursos publicados.

O addon fornece **catálogos e metadados**, não streams de vídeo. Para assistir, o usuário precisa ter addons de reprodução compatíveis instalados. A opção Cinemeta melhora a interoperabilidade dos identificadores quando há mapeamento para IMDb.

Em instalações novas, o manifesto configurado é instalado automaticamente junto dos outros addons padrão. Quem atualiza de uma versão anterior tem os dois endereços padrão obsoletos conhecidos substituídos pelo novo somente depois que o manifesto completo é baixado e validado: o endereço antigo, que habilitava somente a pesquisa, e o manifesto usado na 0.2.4, que ainda ativava Notify.Moe. A migração preserva addons personalizados e mantém as instalações antigas se a rede impedir a validação; uma nova inicialização tentará novamente. O addon também aparece na Comunidade para consulta e gerenciamento. O CineHub não incorpora as bases de dados do addon ao binário; consulta o manifesto público e os endpoints do serviço, sujeitos à disponibilidade e às políticas dos provedores externos.

## Atribuição

O projeto `jaruba/stremio-anime-catalogs` é desenvolvido e mantido por seu autor. Esta integração usa o manifesto hospedado e a configuração prevista pelo addon; não representa endosso nem controle do CineHub sobre os serviços externos. Consulte o repositório de origem para os termos completos da licença MIT.
