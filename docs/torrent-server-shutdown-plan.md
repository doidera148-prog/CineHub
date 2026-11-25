# Plano: encerramento ordenado do servidor torrent

## Estado

Implementação inicial adicionada à PR; os critérios abaixo continuam sendo a lista de validação e cobertura pendente.

## Diagnóstico confirmado

- `TorrentEngine::new` cria um listener TCP em loopback e guarda o listener até `serve()`.
- `TorrentEngine::serve` consome o listener e executa `axum::serve(listener, router).await`.
- `src-tauri/src/lib.rs` inicia `serve()` com `tauri::async_runtime::spawn` e descarta o JoinHandle.
- O servidor não recebe atualmente um sinal de shutdown nem usa `with_graceful_shutdown`.
- O motor mantém uma sessão `librqbit::Session` inicializada sob demanda e uma sessão ativa identificada por token.

Isso demonstra ausência de coordenação explícita de shutdown no código; não demonstra, por si só, vazamento de recursos depois que o processo termina.

## Implementação já adicionada\n\n- Sinal de shutdown via `tokio::sync::watch`.\n- `axum::serve(...).with_graceful_shutdown(...)`.\n- `TorrentServerTask` conserva o `JoinHandle`, aguarda até 5 segundos e aborta a tarefa se o prazo expirar.\n- No `ExitRequested` normal do Tauri, o evento é impedido temporariamente; o shutdown roda em tarefa assíncrona e a saída é solicitada novamente ao concluir.\n- Rotas/tokens são invalidados e a exclusão do torrent ativo é tentada depois do listener.\n- Teste assíncrono verifica listener antes/depois e idempotência.\n\n## Escopo complementar e validação pendente

1. Adicionar um sinal de cancelamento/watch ao `TorrentEngine`, sem expor o listener fora do módulo.
2. Usar `axum::serve(...).with_graceful_shutdown(...)` para parar de aceitar novas conexões e aguardar requisições em andamento conforme o contrato do Axum 0.8.
3. Definir o encerramento da sessão ativa: invalidar token/rota, remover torrent ativo com política limitada de tentativas e propagar falhas de limpeza sem ocultá-las.
4. Manter o encerramento idempotente e seguro diante de chamadas concorrentes de `open`, `select_file` e `close`.
5. Revisar e testar o ciclo de vida Tauri em Android e desktop. O reinício programático não aguarda o shutdown porque o Tauri documenta que `prevent_exit` não bloqueia reinícios.
6. Não bloquear a thread principal indefinidamente; estabelecer timeout e registrar falha sanitizada caso o shutdown exceda o limite.

## Testes necessários

- O listener inicia em loopback e responde enquanto está ativo.
- O shutdown encerra o listener; após aguardar a tarefa, uma nova conexão à porta falha.
- Duas chamadas de shutdown são idempotentes.
- Requisições em andamento terminam ou são canceladas conforme política explícita.
- `close` invalida o token antigo e a rota responde 404.
- Falha persistente de `Session::delete` restaura o estado/token quando apropriado e não declara encerramento bem-sucedido.
- Corridas entre `open`, `select_file`, `close` e shutdown não deixam tokens órfãos nem estado ativo inconsistente.
- Teste de integração com fixture .torrent local controlada, sem depender de trackers públicos ou conteúdo externo.
- Build/testes para Android e desktop.

## Critérios de aceite

- Nenhum listener permanece aceitando conexões após o shutdown confirmado.
- A tarefa do servidor é aguardada e seu resultado observado.
- A sessão ativa não é reportada como encerrada se a remoção falhar.
- O shutdown não causa deadlock com o mutex `active`.
- Testes não dependem de rede pública, torrents reais ou serviços pagos.

## Fora de escopo

- Alterar o player Android/ExoPlayer.
- Mudar o protocolo IPC ou a interface de reprodução, salvo necessidade comprovada.
- Deploy, publicação ou alteração de secrets.
