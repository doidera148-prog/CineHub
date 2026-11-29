# Integração do Animes' season

O CineHub instala automaticamente o addon **Animes' season** e o disponibiliza em Addons → Comunidade para consulta e gerenciamento.

- Projeto: https://github.com/victorgveloso/animes-season-addon
- Manifesto: https://victorgveloso.github.io/animes-season-addon/manifest.json
- ID: `animes-season-addon`
- Versão do manifesto validado: `1.20.1`
- Tipos Stremio: `movie` e `series`
- Recursos publicados: somente `catalog`
- Prefixos de IDs: `tt` e `kitsu`

## Catálogos

O manifesto publica dois catálogos, cada um para os tipos `movie` e `series`:

- **Anime Seasons** (`latest_anime_seasons`): temporadas recentes. O parâmetro `genre` é opcional e representa a estação (`FALL`, `WINTER`, `SPRING` ou `SUMMER`).
- **Anime Years** (`archive_anime_seasons`): arquivo histórico. O parâmetro `genre` é obrigatório e representa o ano.

O manifesto não declara o parâmetro `skip`; por isso, o CineHub não mostra o botão `Carregar mais` para Anime Seasons. A estação é opcional, mas a interface ainda não expõe esse filtro.

A interface atual do CineHub ainda não oferece um seletor genérico de parâmetros extras de catálogo. Por isso, o backend inclui na Home apenas catálogos sem parâmetros obrigatórios: Anime Seasons aparece na aba Animes; Anime Years permanece instalado, mas não é consultado até existir uma UI de filtro por ano.

## Limites e integração com o CineHub

Este addon é exclusivamente de catálogo. Ele não publica recursos `meta`, `stream`, `subtitles` ou busca (`search`). Portanto:

- A lista de temporadas fornece itens para descoberta; a pesquisa global do CineHub não consulta esse addon.
- A abertura de detalhes depende de outro addon que forneça metadados para o ID retornado (por exemplo, Cinemeta para IDs IMDb `tt`).
- A reprodução depende de addons de streams compatíveis já instalados.
- IDs Kitsu não são convertidos pelo addon em IDs IMDb; a disponibilidade de metadados para esses itens depende dos outros addons instalados.

O CineHub mantém a categoria de navegação `anime` sem alterar o tipo técnico `movie` ou `series` recebido do catálogo. Isso preserva a rota e a biblioteca pessoal de animes.

## Migração

Em instalações existentes, as três URLs padrão antigas conhecidas do Anime Catalogs são removidas, e somente depois que o novo manifesto é baixado e validado. A URL padrão nova é então registrada. Addons personalizados e outras instalações do Anime Catalogs com URLs diferentes são preservados. Se o download ou a validação falhar, o estado salvo não é alterado e a inicialização seguinte tenta novamente.

## Dados e licença

O manifesto publicado não informa a licença nem a proveniência dos dados, e a árvore pública consultada do repositório não contém um arquivo `LICENSE` ou `README`. Portanto, esta integração não presume que os dados possam ser redistribuídos ou reutilizados sob uma licença específica. O CineHub não incorpora os dados ao binário; consulta os recursos publicados pelo projeto, sujeitos à disponibilidade externa e aos termos aplicáveis dos provedores.

A integração não representa endosso nem controle do CineHub sobre os dados ou serviços externos.
