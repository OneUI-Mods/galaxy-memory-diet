# Galaxy Memory Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-memory-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-memory-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · **Español**

Galaxy Memory Diet combina un módulo con una app administradora Material 3 para **reducir el uso de RAM y mantener el swap ágil sin desactivar funciones** en dispositivos Samsung Galaxy con One UI (Android 17 / API 37 o posterior). Compatible con KernelSU, APatch y Magisk.

## Instalación y actualizaciones

Instala o actualiza la versión estable desde [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) o [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest).

El APK de la app administradora incluye el ZIP del módulo de la misma versión. Instala el APK, concede acceso root y toca **Instalar módulo integrado** en la tarjeta de estado. La app detecta automáticamente el instalador de KernelSU (`ksud`), APatch (`apd`) o Magisk (`magisk`), instala el módulo y aplica los ajustes de inmediato sin reiniciar.

Al abrirse, la app actualiza automáticamente un módulo activo si es anterior a la versión integrada. Las actualizaciones y cambios manuales se pausan mientras la eliminación esté pendiente. Si falla una actualización, toca **Actualizar módulo** para reintentar. Modificar o restaurar ajustes requiere el módulo v1.0.11 o posterior para verificar el resultado. Si solo falla la aplicación de ajustes, revisa el registro y toca **Volver a aplicar ahora**.

Normalmente no es necesario reiniciar ni instalar un ZIP aparte. Si prefieres instalarlo manualmente, utiliza el archivo independiente `dist/galaxy-memory-diet-<version>.zip` únicamente desde tu gestor de root (la instalación por recovery no es compatible).

## Antes de eliminar el módulo

1. Tras iniciar Android, toca **Restaurar ajustes persistentes antes de eliminar** debajo del registro en Galaxy Memory Diet. Si la eliminación ya está programada, cancélala en tu gestor de root y toca **Actualizar** en la app.
2. Espera la confirmación de que se restablecieron el límite de caché y el tiempo de retención de procesos vacíos y se reactivó el rastreo para el próximo arranque. La app vuelve a leer `device_config` y `persist.traced.enable` y guarda el resultado en el registro. Si falla la comprobación, reinténtalo antes de eliminar.
3. Elimina el módulo en tu gestor de root y reinicia el dispositivo. Los ajustes temporales de VM y THP vuelven a sus valores predeterminados al iniciar.

En el arranque temprano, `uninstall.sh` solo borra el archivo de configuración y la marca de migración. Omitir la restauración puede dejar activas las modificaciones persistentes del límite de caché, del tiempo de retención y del rastreo.

## Funciones principales

- **Cambio de algoritmo de compresión ZRAM y protección Samsung VLU** (predeterminado: `lz4`)
  - `lz4` equilibra relación de compresión y velocidad de descompresión; también puedes elegir `zstd` (alta compresión), `lzo-rle` (original), `lzo` o `keep` (sin cambios).
  - En el arranque temprano (`post-fs-data`), antes de que Samsung VLU se acople, reinicializa `zram0` si hace falta. En modo normal, si Samsung VLU Swap (escritura NAND de RAM Plus) ya está activo, omite el reinicio para conservar VLU y evitar kernel panics.
- **Modo ZRAM solo en RAM (`ram_only_zram`, desactivado por defecto)**
  - Desactiva el writeback NAND de RAM Plus (VLU) para que ZRAM use solo RAM, manteniendo la compresión por hardware QPaCE y permitiendo cambiar el algoritmo en vivo.
  - Antes de ejecutar `swapoff` en una reconstrucción en vivo, comprueba que `MemAvailable` supere `ZRAM orig + 512 MB`; pospone el cambio si falta memoria o datos. Verifica que el swap quede activo y, si falla, intenta recuperar el algoritmo y tamaño previos (sin reconectar VLU).
- **Ajuste de VM del kernel**
  - `vm.swappiness` (recomendado: `60`)
  - `vm.vfs_cache_pressure` (recomendado: `150`)
  - `vm.page-cluster = 0` (desactiva lecturas anticipadas innecesarias en ZRAM)
- **Restringir THP (Transparent Huge Pages) a `madvise`**
  - Reduce la fragmentación interna en bloques de 2 MB en `AnonHugePages`.
- **Límite de procesos en caché en segundo plano**
  - Por defecto usa **Original (Recomendado)** (`max_cached_processes=0`), eliminando la sobreescritura para que One UI lo gestione automáticamente. Opciones manuales: `64`, `96`, `128` y `256`.
  - Al actualizar por primera vez desde una versión anterior, migra únicamente el antiguo valor predeterminado `48` a `0`; conserva los ajustes manuales en actualizaciones posteriores.
  - Para evitar cierres y reinicios repetidos por DHA en One UI 9, restaura el comportamiento original si detecta `CUR_MAX_EMPTY_PROCESSES < 8` al aplicarse el límite. Si cuatro comprobaciones no confirman el cambio, limpia la sobreescritura y lo registra en `last_apply.log`.
- **Retención de procesos vacíos** (v1.0.14)
  - **Original** (`max_empty_time_millis=0`) elimina el ajuste personalizado de `activity_manager` y deja que One UI decida el plazo. Puedes elegir 30 minutos, 6 horas, 1 día, **2 días (recomendado)** o 7 días. Un plazo más corto reduce el tiempo que los procesos vacíos ocupan ZRAM, aunque las apps podrían recargarse con más frecuencia.
  - El módulo guarda la selección en `/data/adb/galaxy_memory_diet/config.conf` y la vuelve a aplicar al arrancar. Admite valores de `0` a `3600000000` ms. Para dos días, usa `max_empty_time_millis=172800000`. La tarjeta de estado muestra el valor actual, por ejemplo `41.7d` para el valor original observado en One UI 9 o `2d` para dos días.
- **Detener Perfetto / atrace siempre activos**
  - Detiene `traced` / `traced_probes` en segundo plano y ajusta `debug.atrace.tags.enableflags` a 0, ahorrando unos 70 MB de memoria residente y reduciendo la sobrecarga por fotograma.
- **Liberar Slab y ZRAM** (v1.0.14)
  - Tras liberar las cachés Slab de dentry e inode (`drop_caches=2`), el módulo escribe `1` en `/sys/block/zram0/compact` en los dispositivos compatibles. Así compacta las páginas de zsmalloc sin cerrar las apps en el área de intercambio ni cambiar la capacidad de ZRAM, el límite de caché o `vm.swappiness`.
  - Si disminuye el tercer campo de `mm_stat` (`mem_used_total`), la app muestra por separado la memoria liberada de Slab y ZRAM. En una prueba con el S26 Ultra se recuperaron unos 500 MB. El resultado depende de la fragmentación. En dispositivos sin soporte para la compactación se sigue liberando Slab.
- **Material 3 y Material You**
  - El interruptor **Material You** alterna al instante entre Dynamic Color basado en el fondo de pantalla y el tema azul predeterminado.
- **Licencias a pantalla completa**
  - Muestra en una sola lista las licencias de la app y sus bibliotecas de código abierto, con ID de biblioteca y copia del texto completo.

## Idiomas compatibles

La interfaz de la app administradora es compatible con 10 idiomas:

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Puedes cambiar el idioma de forma independiente mediante los ajustes de idioma por aplicación de Android 13+ (**Ajustes → Aplicaciones → Galaxy Memory Diet → Idioma**).

## Estructura y compatibilidad

- **Compatibilidad** — Samsung Galaxy / One UI (Android 17 / API 37 o posterior, `minSdk 37` / `targetSdk 37`) con KernelSU, APatch o Magisk
- `module/` — Módulo compartido para las tres plataformas (`module.prop`, `customize.sh`, `common.sh`, `zram.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`)
- `app/` — App administradora Material 3 en Kotlin (`net.ryuya_dev.galaxymemorydiet`)
  - La compilación de lanzamiento reduce el APK con R8 para código y recursos y conserva únicamente los 10 idiomas compatibles.
- `scripts/build-zip.py` — Requiere el APK de lanzamiento y su `output-metadata.json`; valida versión y coincidencia byte a byte entre el ZIP integrado y el independiente antes de escribir APK, ZIP y sumas de verificación en `dist/`.

## Compilación

Requiere Android SDK 37.2, Build Tools 37.0.0, JDK 17+ y `python3` en `PATH` (usado para generar el ZIP integrado durante la compilación del APK).

```bash
./gradlew --no-daemon -Dkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
python3 scripts/build-zip.py
```

**Salidas**

- `dist/galaxy-memory-diet-<version>.zip` (instalación manual opcional desde KernelSU, APatch o Magisk)
- `dist/galaxy-memory-diet-<version>-release.apk` (app administradora con el ZIP del módulo integrado)
- `dist/SHA256SUMS.txt`

## Licencia y enlaces

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-memory-diet/issues)

## Apoya el desarrollo

Si este proyecto te resulta útil, puedes apoyar mi trabajo a través de [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoya el desarrollo](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
