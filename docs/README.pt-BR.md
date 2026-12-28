# Galaxy Memory Diet

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · **Português (Brasil)** · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Memory Diet combina um módulo com um app gerenciador Material 3 para **reduzir o uso de RAM e manter o swap responsivo sem desativar recursos** em dispositivos Samsung Galaxy com One UI (Android 17 / API 37 ou superior). Compatível com KernelSU, APatch e Magisk.

## Instalação e atualizações

Instale ou atualize a versão estável pelo [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) ou em [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest).

O APK do gerenciador já traz o ZIP do módulo da mesma versão embutido. Instale o APK, conceda acesso root e toque em **Instalar módulo embutido** no cartão de status. O app detecta automaticamente o instalador do KernelSU (`ksud`), APatch (`apd`) ou Magisk (`magisk`), instala o módulo e aplica as configurações imediatamente sem exigir reinicialização.

Ao iniciar, o app atualiza automaticamente um módulo ativo se ele for anterior à versão embutida. Atualizações e alterações manuais ficam pausadas enquanto a remoção estiver pendente. Em caso de falha, toque em **Atualizar módulo** para tentar novamente. Alterar ou restaurar ajustes exige o módulo v1.0.11 ou posterior para verificação do resultado. Se apenas a aplicação falhar, confira o log e toque em **Reaplicar agora**.

Normalmente não é necessário reiniciar nem instalar um ZIP separado. Caso prefira a instalação manual, instale o `dist/galaxy-memory-diet-<version>.zip` somente pelo gerenciador de root (instalação via recovery não é suportada).

## Antes de remover o módulo

1. Após a inicialização do Android, toque em **Restaurar limite de cache e rastreamento antes de remover** abaixo do log no Galaxy Memory Diet. Se a remoção já estiver pendente, cancele-a no gerenciador de root e toque em **Atualizar** no app.
2. Aguarde a confirmação de que a substituição do limite de cache foi removida e o rastreamento foi reativado para o próximo boot. O app lê novamente `device_config` e `persist.traced.enable` e registra o resultado no log. Se a verificação falhar, tente novamente antes de remover.
3. Remova o módulo pelo gerenciador de root e reinicie o aparelho. Os ajustes temporários de VM e THP voltam ao padrão no boot.

No boot inicial, `uninstall.sh` remove apenas o arquivo de configuração e o marcador de migração. Pular a restauração pode manter as alterações persistentes de cache e rastreamento.

## Recursos

- **Troca de algoritmo ZRAM e proteção Samsung VLU** (padrão: `lz4`)
  - O padrão `lz4` equilibra taxa de compressão e velocidade de descompressão; também é possível escolher `zstd` (alta compressão), `lzo-rle` (padrão de fábrica), `lzo` ou `keep` (sem alteração).
  - No início do boot (`post-fs-data`), antes do vínculo do Samsung VLU, o módulo reinicializa `zram0` conforme necessário. No modo normal, se o Samsung VLU Swap (gravação NAND do RAM Plus) já estiver ativo, o reset é pulado para preservar o VLU original e evitar kernel panic.
- **Modo ZRAM somente RAM (`ram_only_zram`, desativado por padrão)**
  - Desativa o writeback NAND do RAM Plus (VLU) para que o ZRAM use apenas RAM, mantendo a compressão por hardware QPaCE e permitindo trocar o algoritmo de compressão em tempo real.
  - Antes do `swapoff` em uma reconstrução ativa, verifica se `MemAvailable` supera `ZRAM orig + 512 MB`, adiando se houver pouca memória ou falha de leitura. Confirma o funcionamento do swap após a troca e tenta restaurar o algoritmo/tamanho anteriores em caso de erro (sem reconectar o VLU).
- **Ajustes de VM do kernel**
  - `vm.swappiness` (recomendado: `60`)
  - `vm.vfs_cache_pressure` (recomendado: `150`)
  - `vm.page-cluster = 0` (desativa leitura antecipada desnecessária no ZRAM)
- **Restringir THP (Transparent Huge Pages) a `madvise`**
  - Reduz a fragmentação interna em blocos de 2 MB em `AnonHugePages`.
- **Limite de processos em cache em segundo plano**
  - O padrão é **Padrão de fábrica (Recomendado)** (`max_cached_processes=0`), removendo a substituição para que a One UI gerencie automaticamente. As opções manuais são `64`, `96`, `128` e `256`.
  - Na primeira atualização a partir de uma versão antiga, o antigo padrão `48` é migrado para `0`; configurações manuais são mantidas em atualizações seguintes.
  - Para evitar ciclos de encerramento e reinício pelo DHA da One UI 9, se `CUR_MAX_EMPTY_PROCESSES < 8` for detectado após aplicar o limite, o comportamento padrão é restaurado. Se quatro verificações não confirmarem o limite, o módulo tenta limpar a substituição e registra a falha em `last_apply.log`.
- **Desativar Perfetto / atrace contínuo**
  - Para `traced` / `traced_probes` em segundo plano e define `debug.atrace.tags.enableflags` como 0, economizando cerca de 70 MB de memória residente e reduzindo a sobrecarga por quadro.
- **Liberação de Slab em um toque e logs de aplicação**
  - Libera com segurança o cache Slab de dentry/inode (`drop_caches=2`) pelo app e exibe a memória liberada e os logs recentes.
- **Material 3 e Material You**
  - A chave **Material You** alterna instantaneamente entre cores dinâmicas do papel de parede (ligado) e o tema azul padrão (desligado).
- **Licenças em tela cheia**
  - Lista unificada com os nomes e licenças do app e das bibliotecas de código aberto, com visualização do ID e cópia do texto completo.

## Idiomas suportados

A interface do gerenciador oferece suporte a 10 idiomas:

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Você pode escolher o idioma individualmente nas configurações de idioma por aplicativo do Android 13+ (**Configurações → Aplicativos → Galaxy Memory Diet → Idioma**).

## Estrutura e compatibilidade

- **Compatibilidade** — Samsung Galaxy / One UI (Android 17 / API 37 ou superior, `minSdk 37` / `targetSdk 37`) com KernelSU, APatch ou Magisk
- `module/` — Módulo compartilhado pelas três plataformas (`module.prop`, `customize.sh`, `common.sh`, `zram.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`)
- `app/` — App gerenciador Material 3 em Kotlin (`net.ryuya_dev.galaxymemorydiet`)
  - A compilação de lançamento reduz o APK com compactação de código e recursos R8 e inclui apenas os 10 idiomas suportados.
- `scripts/build-zip.py` — Exige o APK de lançamento e seu `output-metadata.json`, verifica versão e equivalência byte a byte entre o ZIP embutido e o avulso e grava APK, ZIP e checksums em `dist/`.

## Compilação

Requer Android SDK 37.2, Build Tools 37.0.0, JDK 17+ e `python3` no `PATH` (usado para gerar o ZIP embutido durante a compilação do APK).

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

**Arquivos gerados**

- `dist/galaxy-memory-diet-<version>.zip` (instalação manual opcional via KernelSU, APatch ou Magisk)
- `dist/galaxy-memory-diet-<version>-release.apk` (app gerenciador com o ZIP do módulo embutido)
- `dist/SHA256SUMS.txt`

## Licença e links

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-memory-diet/issues)
