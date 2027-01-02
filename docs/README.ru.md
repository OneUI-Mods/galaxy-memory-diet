# Galaxy Memory Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-memory-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-memory-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · **Русский** · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Модуль и приложение-менеджер Material 3 для Samsung Galaxy / One UI (Android 17 / API 37 и выше), которые **снижают потребление ОЗУ и поддерживают отзывчивость подкачки без отключения системных функций**. Поддерживаются KernelSU, APatch и Magisk.

## Установка и обновление

Установите или обновите стабильную версию через [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) или [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest).

APK приложения-менеджера уже содержит встроенный ZIP-модуль соответствующей версии. Установите APK, предоставьте root-доступ и нажмите **Установить встроенный модуль** на карточке состояния. Приложение автоматически определит установщик KernelSU (`ksud`), APatch (`apd`) или Magisk (`magisk`), установит модуль и применит параметры сразу, без перезагрузки.

При запуске приложение автоматически обновляет включённый модуль, если он старше встроенного. Пока запланировано удаление, обновления и ручные изменения приостановлены. При ошибке нажмите **Обновить модуль** для повтора. Для изменения и восстановления настроек требуется модуль v1.0.11 или выше, способный подтверждать результат. Если установка прошла успешно, а применение настроек завершилось ошибкой, проверьте журнал и нажмите **Применить снова**.

Обычно перезагрузка и ручная прошивка ZIP не требуются. Для ручной установки используйте автономный архив `dist/galaxy-memory-diet-<version>.zip` только через root-менеджер (установка через recovery не поддерживается).

## Перед удалением модуля

1. После загрузки Android нажмите **Восстановить настройки перед удалением** под журналом в Galaxy Memory Diet. Если удаление уже запланировано, отмените его в root-менеджере и нажмите **Обновить** в Galaxy Memory Diet.
2. Дождитесь подтверждения сброса лимита кэша и времени хранения пустых процессов, а также включения трассировки на следующую загрузку. Приложение считывает обратно `device_config` и `persist.traced.enable` и записывает итог в журнал. При ошибке повторите попытку перед удалением.
3. Удалите модуль в root-менеджере и перезагрузите устройство. Временные параметры VM и THP сбросятся при загрузке.

Запускаемый на раннем этапе `uninstall.sh` удаляет только файл конфигурации и маркер миграции. Пропуск шага восстановления может оставить изменённые настройки лимита кэша, времени хранения пустых процессов и трассировки.

## Основные возможности

- **Переключение алгоритма сжатия ZRAM и защита Samsung VLU** (по умолчанию: `lz4`)
  - `lz4` сочетает хорошую степень сжатия и высокую скорость распаковки; в приложении также доступны `zstd` (высокое сжатие), `lzo-rle` (стандарт), `lzo` и `keep` (без изменений).
  - На раннем этапе загрузки (`post-fs-data`), пока Samsung VLU не подключён, модуль при необходимости переинициализирует `zram0` под выбранный алгоритм. В обычном режиме при активном Samsung VLU Swap (сброс RAM Plus на NAND) сброс пропускается во избежание паники ядра.
- **Режим ZRAM только в ОЗУ (`ram_only_zram`, выключен по умолчанию)**
  - Отключает сброс RAM Plus на NAND (VLU), оставляя ZRAM исключительно в ОЗУ и позволяя менять алгоритм сжатия на лету с сохранением аппаратного сжатия QPaCE.
  - Перед `swapoff` при пересборке проверяется условие `MemAvailable > ZRAM orig + 512 МБ`; при нехватке памяти или отсутствии данных пересборка откладывается. После переключения проверяется активность подкачки, а при ошибке выполняется попытка восстановления прежнего алгоритма и объёма (без повторного подключения VLU).
- **Настройка VM ядра**
  - `vm.swappiness` (рекомендуется: `60`)
  - `vm.vfs_cache_pressure` (рекомендуется: `150`)
  - `vm.page-cluster = 0` (отключает лишнее упреждающее чтение ZRAM)
- **Ограничение THP (Transparent Huge Pages) режимом `madvise`**
  - Снижает внутреннюю фрагментацию `AnonHugePages` блоками по 2 МБ.
- **Лимит кэшированных фоновых процессов**
  - По умолчанию выбрано **Стандартно (рекомендуется)** (`max_cached_processes=0`) — переопределение снимается, и лимитом управляет One UI. Вручную доступны `64`, `96`, `128` и `256`.
  - При первом обновлении со старой версии прежнее значение по умолчанию `48` автоматически переводится в `0`; пользовательские значения сохраняются.
  - Во избежание циклических перезапусков процессов под управлением DHA в One UI 9 при обнаружении `CUR_MAX_EMPTY_PROCESSES < 8` после применения лимита восстанавливается стандартное поведение. Если за 4 проверки подтвердить новые пределы не удаётся, переопределение снимается с записью ошибки в `last_apply.log`.
- **Время хранения пустых процессов** (v1.0.14)
  - Вариант «По умолчанию» (`max_empty_time_millis=0`) удаляет переопределение в `activity_manager` и передаёт управление One UI. Доступны 30 минут, 6 часов, 1 день, **2 дня (рекомендуется)** и 7 дней. При меньшем сроке пустые процессы занимают ZRAM меньше времени, но приложения могут чаще загружаться заново.
  - Модуль сохраняет выбор в `/data/adb/galaxy_memory_diet/config.conf` и применяет его при загрузке. Допустимы значения от `0` до `3600000000` мс. Для двух дней укажите `max_empty_time_millis=172800000`. Карточка состояния показывает текущее значение, например `41.7d` для стандартного срока на тестовом устройстве с One UI 9 или `2d` для двух дней.
- **Отключение постоянного Perfetto / atrace**
  - Останавливает фоновые `traced` / `traced_probes` и задаёт `debug.atrace.tags.enableflags = 0`, экономя около 70 МБ резидентной памяти и снижая накладные расходы трассировки на каждом кадре.
- **Освободить Slab и ZRAM** (v1.0.14)
  - После очистки кэшей Slab для dentry и inode (`drop_caches=2`) модуль записывает `1` в `/sys/block/zram0/compact`, если устройство это поддерживает. Уплотнение страниц zsmalloc сохраняет выгруженные в ZRAM приложения и не меняет объём ZRAM, лимит кэша или `vm.swappiness`.
  - Если третье поле `mm_stat` (`mem_used_total`) уменьшилось, приложение отдельно показывает, сколько памяти освободилось в Slab и в ZRAM. В одном из тестов на S26 Ultra удалось освободить около 500 МБ. Результат зависит от фрагментации. Без поддержки уплотнения очищается только Slab.
- **Material 3 и Material You**
  - Переключатель **Material You** мгновенно меняет цветовую схему между Dynamic Color из обоев и стандартной синей темой.
- **Полноэкранный просмотр лицензий**
  - Единый список лицензий приложения и библиотек с просмотром ID библиотеки и копированием текста лицензии.

## Поддерживаемые языки

Интерфейс приложения-менеджера поддерживает 10 языков:

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Язык можно выбрать отдельно для приложения через системные настройки Android 13+ (**Настройки → Приложения → Galaxy Memory Diet → Язык**).

## Структура и совместимость

- **Совместимость** — Samsung Galaxy / One UI (Android 17 / API 37 и выше, `minSdk 37` / `targetSdk 37`) с KernelSU, APatch или Magisk
- `module/` — общий модуль для всех трёх платформ (`module.prop`, `customize.sh`, `common.sh`, `zram.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`)
- `app/` — приложение-менеджер Material 3 на Kotlin (`net.ryuya_dev.galaxymemorydiet`)
  - Релизный APK уменьшен с помощью сжатия кода и ресурсов R8 и содержит только локализации 10 поддерживаемых языков.
- `scripts/build-zip.py` — требует релизный APK и `output-metadata.json`; проверяет имя/код версии и побайтовое совпадение встроенного и автономного ZIP перед сохранением APK, ZIP и контрольных сумм в `dist/`.

## Сборка

Требуются Android SDK 37.2, Build Tools 37.0.0, JDK 17+ и `python3` в `PATH` (для генерации встроенного ZIP при сборке APK).

```bash
./gradlew --no-daemon -Dkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
python3 scripts/build-zip.py
```

**Результаты сборки**

- `dist/galaxy-memory-diet-<version>.zip` (для ручной установки через KernelSU, APatch или Magisk)
- `dist/galaxy-memory-diet-<version>-release.apk` (приложение-менеджер со встроенным ZIP-модулем)
- `dist/SHA256SUMS.txt`

## Лицензия и ссылки

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-memory-diet/issues)

## Поддержать разработку

Если этот проект вам полезен, вы можете поддержать мою работу через [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Поддержать разработку](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
