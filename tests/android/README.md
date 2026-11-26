# Android torrent resource profiling

Este harness coleta snapshots de `dumpsys meminfo` do processo `com.cinehub.app`, além de diagnóstico térmico, CPU e erros recentes do logcat. Ele **não gera carga BitTorrent automaticamente** e não substitui testes em um dispositivo físico.

## Requisitos

- Android/Google TV com CineHub instalado.
- Android Platform Tools (`adb`) no PATH.
- Depuração USB/rede autorizada.
- Um único dispositivo conectado ao ADB.

## Captura

Na raiz do repositório:

```bash
bash tests/android/profile-torrent-memory.sh 900 5
```

Argumentos: duração em segundos (padrão 600), intervalo entre amostras em segundos (padrão 5) e diretório de saída opcional. O pacote é obtido do identificador atual do Tauri (`com.cinehub.app`).

## Cenário manual reproduzível

Faça uma captura separada por cenário, sem alterar qualidade/resolução entre execuções:

1. **Idle/base:** CineHub aberto, sem reprodução, por 60 s.
2. **Torrent inicial:** iniciar um torrent de teste legal e controlado; aguardar metadata e início da reprodução.
3. **Playback contínuo:** manter reprodução por 5–10 min sem interagir.
4. **Seek:** executar 30 seeks alternados entre pontos já baixados e pontos ainda não baixados, aguardando a estabilização entre eles.
5. **Troca/cancelamento:** trocar ou cancelar a reprodução 10 vezes, aguardando o encerramento de cada operação.
6. **Pós-playback:** parar o player e capturar mais 60 s para observar se memória/threads retornam ao patamar ocioso.

Registre no relatório:
- modelo da TV Box/celular, RAM física, versão Android e versão/commit do CineHub;
- torrent de teste, tamanho, número aproximado de peers e condições da rede;
- horário UTC de cada etapa (o arquivo `index.txt` fornece os horários das amostras);
- pico e tendência de PSS, não apenas uma amostra isolada;
- temperatura/thermal status e mensagens de erro relevantes.

## Interpretação e limites

- `dumpsys meminfo` fornece PSS/heap e categorias do processo; compare snapshots do mesmo dispositivo.
- PSS não equivale ao consumo total de RAM do sistema nem mede diretamente cache de arquivos/kernel.
- `thermalservice` e `cpuinfo` são amostras finais, não séries temporais.
- A ausência do PID em uma amostra pode indicar encerramento/crash ou mudança de processo; investigue o logcat e não descarte a amostra.
- Emulador/CI é útil para regressões funcionais, mas não substitui uma TV Box de entrada para validar pressão de memória, I/O e throttling.
- Não há limite universal de PSS definido neste script. Estabeleça baseline por dispositivo antes de criar gates automáticos.

O diretório de saída pode conter identificadores do dispositivo e logs locais; revise antes de compartilhar publicamente.
