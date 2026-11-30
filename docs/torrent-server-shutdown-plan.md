# Plano: encerramento ordenado do servidor torrent

## Estado

Implementação integrada à `main` pela PR #91. O ciclo de shutdown descrito abaixo está implementado; as limitações e os testes pendentes permanecem registrados nas seções correspondentes.

## Diagnóstico confirmado

- `TorrentEngine::new` cria um listener TCP em loopback e guarda o listener até `serve()`.
- O servidor local anterior era iniciado em tarefa destacada, sem guardar seu `JoinHandle` nem coordenar o encerramento.
- O motor mantém uma sessão `librqbit::Session` sob demanda e uma sessão ativa identificada por token.

A ausência de coordenação explícita de shutdown no código não demonstra, por si só, vazamento de recursos depois que o processo termina.

## Implementado na PR

- Sinalização de encerramento via `tokio::sync::watch`.
- `axum::serve(...).with_graceful_shutdown(...)` para encerrar a aceitação de novas conexões e aguardar as requisições em andamento.
- `TorrentServerTask` mantém o `JoinHandle`, observa o resultado e aplica timeout de 5 segundos, com interrupção da tarefa como último recurso.
- No `ExitRequested` normal do Tauri, o encerramento é aguardado em tarefa assíncrona antes de solicitar novamente a saída.
- Abertura de torrent e troca de arquivo são recusadas depois que o shutdown começa.
- A remoção do torrent ativo só invalida o estado local depois que a exclusão é confirmada.
- Depois da tentativa de limpeza dos torrents, `Session::stop()` pausa torrents restantes e cancela as tarefas internas do `librqbit`, inclusive quando a remoção falha.
- Qualquer erro ao iniciar ou executar a tarefa do servidor marca `server_failed`, inclusive falhas anteriores à inicialização do Axum.
- A espera por `wait_until_initialized()` e pela preparação do arquivo em `open()` observa o sinal de shutdown e cancela a future em andamento; nos casos tratados, o código tenta remover o torrent recém-adicionado.
- Antes de publicar token e rota HTTP, o fluxo verifica novamente se o shutdown foi solicitado.
- Teste assíncrono valida uma resposta HTTP 404 real, fechamento do listener, idempotência e bloqueio de novas operações após o shutdown.
- Um teste segura uma requisição HTTP ativa com um handler controlado, inicia o shutdown e verifica que o servidor aguarda a resposta antes de encerrar.
- Teste local com torrent de um byte, sem DHT/tracker/LSD, força um erro real de `Session::delete` e verifica que o ID ativo e o token HTTP permanecem registrados.
- Teste da rotina de retry confirma exatamente três tentativas e a propagação do último erro.
- Teste concorrente valida que `close` e shutdown não deixam torrent ativo ou rota órfã nos dois ordenamentos possíveis.
- Teste concorrente valida que `select_file` não recria uma rota depois do sinal de shutdown.
- A espera pelo mutex de uma operação de torrent no shutdown agora tem limite de 5 segundos; timeout preserva o estado e propaga erro.
- Teste com future controlada confirma que uma fase cancelável de `open()` é descartada quando chega o sinal de shutdown.
- Teste controlado confirma que o timeout aplicado à chamada de `session.add_torrent()` descarta a future pendente, cobrindo o cancelamento da operação de resolução de magnet sem depender de rede pública.
- Testes verificam que falhas de limpeza compensatória são registradas e que o retry remove IDs pendentes com sucesso.
- Teste de integração confirma que o shutdown cancela o token de lifecycle da sessão `librqbit`.

## Limitações conhecidas

- `session.add_torrent()` não observa diretamente o canal de shutdown; há timeout de 90 segundos. Na versão 9.1.0 efetivamente travada, magnet resolve metadados antes do registro em `SessionDatabase`; para torrents com metadados, a espera pelo semáforo e a criação síncrona do storage também antecedem o registro. Com `SessionOptions::persistence=None` (configuração atual), depois da inserção não há novo ponto de suspensão assíncrona antes de retornar o handle. Assim, a inspeção do código não encontrou janela de cancelamento que deixe um torrent registrado sem ID/handle. O timeout ainda pode cancelar resolução de magnet em andamento, que não cria entrada na sessão.
- Falhas de limpeza compensatória de torrents cujo ID já é conhecido agora são registradas em memória e tentadas novamente durante o shutdown. O registro não sobrevive ao encerramento do processo; se a remoção do torrent ativo falhar, os IDs pendentes permanecem registrados para uma chamada posterior de shutdown.
- O timeout de 5 segundos do servidor pode interromper conexões HTTP ainda em andamento; nesse caso, a tarefa é abortada e o shutdown retorna erro.
- A espera pelo mutex do torrent também tem limite de 5 segundos. Se uma operação longa ainda possuir o mutex, o shutdown retorna erro e preserva o estado local em vez de aguardar indefinidamente; em seguida, `Session::stop()` ainda cancela as tarefas internas do motor antes do encerramento do processo.
- No reinício programático do Tauri, `prevent_exit` não impede o reinício. O código apenas sinaliza o servidor, sem conseguir aguardar a limpeza nesse fluxo.
- O teste de falha real do `Session::delete` usa um ID já removido da sessão local. A lógica de rastreamento/retry foi extraída para helpers injetáveis e agora tem testes determinísticos de falha persistente, preservação do ID pendente e recuperação posterior; isso simula falhas da operação, não falhas físicas de I/O no sistema de arquivos.
- Testes concorrentes cobrem `open` aguardando o mutex, `select_file` após sinalização e `close` contra shutdown. Ainda falta testar operações de rede/arquivo longas em dispositivo real.

## Validação CI

- CI #1062, no head `6053c4a2149c3bfa22dcdde3ff09b853e0c90912`, passou integralmente: lint, testes, smoke web e builds Android, Linux, macOS e Windows.
- A etapa de release foi ignorada; nenhuma release foi publicada.

## Próximos testes recomendados

- Ampliar testes de keep-alive/conexões interrompidas e falhas de I/O do sistema de arquivos.
- Exercitar `open` e `select_file` já em execução no meio de operações longas, em especial durante leituras/escritas de disco.
- Tornar o registro de limpeza pendente durável entre reinicializações, se houver uma forma segura de reconciliar IDs com a sessão `librqbit` restaurada.
- Validar em dispositivo real o timeout/cancelamento de resolução de magnet e reconciliar o estado da sessão após timeout; a future controlada cobre o descarte, mas não substitui esse teste de integração.
- Avaliar injeção no nível do adaptador de filesystem caso a remoção direta de arquivos passe a fazer parte do shutdown; os testes atuais injetam falhas na operação de exclusão de torrent, não simulam falha física de disco. Evitar testes baseados apenas em permissões do sistema, pois são inconsistentes entre Windows, Linux, macOS e Android.
- Ciclo de vida real no Android/Google TV e desktop, incluindo saída e reinício do aplicativo.

## Critérios de aceite

- Nenhum listener permanece aceitando conexões após shutdown confirmado.
- O resultado da tarefa do servidor é observado e erros são propagados.
- A sessão ativa não é reportada como encerrada se a remoção falhar.
- O shutdown não causa deadlock com o mutex `active`.
- Testes e builds não dependem de rede pública ou serviços pagos.

## Fora de escopo

- Alterar o player Android/ExoPlayer.
- Mudar o protocolo IPC ou a interface de reprodução, salvo necessidade comprovada.
- Deploy, publicação ou alteração de secrets.
