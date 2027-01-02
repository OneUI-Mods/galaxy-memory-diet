# Galaxy Memory Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-memory-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-memory-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest)

[日本語](README.md) · **English** · [한국어](docs/README.ko.md) · [简体中文](docs/README.zh-CN.md) · [繁體中文](docs/README.zh-TW.md) · [Русский](docs/README.ru.md) · [Português (Brasil)](docs/README.pt-BR.md) · [Bahasa Indonesia](docs/README.id.md) · [Türkçe](docs/README.tr.md) · [Español](docs/README.es.md)

Galaxy Memory Diet pairs a module with a Material 3 manager app to **reduce RAM usage and keep swap responsive without disabling features** on Samsung Galaxy devices running One UI (Android 17 / API 37 or later). It supports KernelSU, APatch, and Magisk.

## Installation and updates

Install or update the stable release through [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) or [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest).

The manager APK includes the matching module ZIP. Install the APK, grant root access, then tap **Install bundled module** on the status card. The app automatically detects the KernelSU (`ksud`), APatch (`apd`), or Magisk (`magisk`) installer, installs the module, and applies your settings immediately without waiting for a reboot.

At launch, the app automatically updates an enabled module if it is older than the bundled version. Updates and manual changes pause while removal is pending. If an update fails, tap **Update module** to retry. Changing or restoring settings requires module v1.0.11 or later so the app can verify the result. If installation succeeds but applying settings fails, check the log and tap **Reapply Now**.

You normally won’t need to reboot or install a separate ZIP. If you prefer manual installation, the standalone `dist/galaxy-memory-diet-<version>.zip` is for installation through a root manager only. Recovery installation is unsupported.

## Before removing the module

1. After Android has started, tap **Restore persistent settings before removal** below the log in Galaxy Memory Diet. If removal is already pending, cancel it in your root manager and tap **Refresh** in Galaxy Memory Diet.
2. Wait for confirmation that the cache cap and empty process retention overrides were cleared and tracing was enabled for the next boot. The app reads back `device_config` and `persist.traced.enable` and logs the result. If verification fails, check the log and retry before removing the module.
3. Remove the module in your root manager and reboot. The device initializes temporary VM and THP settings at boot.

During early boot, `uninstall.sh` only removes the configuration file and migration marker. Skipping the restore step may leave the cache cap, retention and tracing overrides in place.

## Features

- **ZRAM compression algorithm switching & Samsung VLU protection** (default: `lz4`)
  - The default `lz4` balances compression ratio and decompression speed. You can also select `zstd` (high compression), `lzo-rle` (stock), `lzo`, or `keep` (no change) in the app.
  - Early in boot (`post-fs-data`), before Samsung VLU attaches, the module reinitializes `zram0` as needed to apply the selected algorithm. In normal mode, if Samsung VLU Swap (RAM Plus NAND writeback) is already active, the module skips the reset to preserve stock VLU and prevent kernel panics.
- **RAM-Only ZRAM mode (`ram_only_zram`, off by default)**
  - Disables RAM Plus NAND writeback (VLU) so ZRAM uses only RAM. You can switch ZRAM compression algorithms on the fly while keeping QPaCE hardware compression.
  - Before running `swapoff` during a live rebuild, the module checks that `MemAvailable` exceeds `ZRAM orig + 512 MB`. It defers rebuilding if available memory is low or required measurements are missing. It verifies swap activity and attempts to recover the previous algorithm and size on failure. Recovery leaves VLU detached. A failed switch is reported even if recovery succeeds.
- **Kernel VM tuning**
  - `vm.swappiness` (recommended: `60`)
  - `vm.vfs_cache_pressure` (recommended: `150`)
  - `vm.page-cluster = 0` (disables unnecessary ZRAM swap readahead)
- **Restrict THP (Transparent Huge Pages) to `madvise`**
  - Reduces 2 MB internal fragmentation in `AnonHugePages`.
- **Cached background process cap**
  - The default is **Stock (Recommended)** (`max_cached_processes=0`). This clears the override so One UI manages the cap automatically. Manual choices are `64`, `96`, `128`, and `256`.
  - On the first upgrade from an older version, the installer changes the saved cap to `0` only if it matches the old default of `48`. Later updates preserve manual settings.
  - To prevent repeated process kills and restarts under One UI 9 DHA, the module restores stock behavior if it detects `CUR_MAX_EMPTY_PROCESSES < 8` once the requested cap takes effect. If four checks cannot confirm the new limits, it tries to clear the override and logs the failure in `last_apply.log`. The saved cap is checked again on the next apply.
- **Empty process retention** (v1.0.14)
  - **Stock** (`max_empty_time_millis=0`) clears the `activity_manager` override and lets One UI decide. Choose 30 minutes, 6 hours, 1 day, **2 days (recommended)** or 7 days. Shorter times can reduce the time unused empty processes occupy ZRAM, but apps may reload more often.
  - The module saves the selection in `/data/adb/galaxy_memory_diet/config.conf` and reapplies it at boot. Valid values range from `0` to `3600000000` ms. Use `max_empty_time_millis=172800000` for two days. The status card shows the current value, for example `41.7d` for the stock value observed on One UI 9 or `2d` for two days.
- **Stop always-on Perfetto / atrace**
  - Stops background `traced` / `traced_probes` and sets `debug.atrace.tags.enableflags` to 0. This saves about 70 MB of resident memory and reduces per-frame tracing overhead.
- **Reclaim Slab & ZRAM** (v1.0.14)
  - After reclaiming dentry and inode Slab caches (`drop_caches=2`), the module writes `1` to `/sys/block/zram0/compact` where supported. This compacts fragmented zsmalloc pages without closing swapped apps or changing ZRAM capacity, the cache cap or `vm.swappiness`.
  - If the third field of `mm_stat` (`mem_used_total`) decreases, the app shows the Slab and ZRAM savings separately. One S26 Ultra test recovered about 500 MB. Results depend on fragmentation. Devices without compaction support still reclaim Slab.
- **Material 3 and Material You**
  - Use the in-app **Material You** switch to instantly toggle between wallpaper-based Dynamic Color (on) and the default blue theme (off).
- **Full-screen licenses**
  - A single list shows the names and licenses of the app and its open-source libraries. Open an entry to check the library ID or copy the full license text.

## Supported languages

The manager app UI supports 10 languages:

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

You can choose a language per app using Android 13+ system settings (**Settings → Apps → Galaxy Memory Diet → Language**).

## Structure & Compatibility

- **Compatibility** — Samsung Galaxy / One UI (Android 17 / API 37 or later, `minSdk 37` / `targetSdk 37`) with KernelSU, APatch, or Magisk
- `module/` — Module shared by all three platforms (`module.prop`, `customize.sh`, `common.sh`, `zram.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`)
- `app/` — Material 3 manager app written in Kotlin (`net.ryuya_dev.galaxymemorydiet`)
  - The release build keeps the APK small with R8 code shrinking, resource shrinking, and locale resources limited to the 10 supported languages.
- `scripts/build-zip.py` — Requires a release APK and its `output-metadata.json`. It checks the version name and code and compares the bundled and standalone ZIPs byte for byte before writing the APK, ZIP, and checksums to `dist/`.

## Build

Requires Android SDK 37.2, Build Tools 37.0.0, JDK 17 or later, and `python3` on your `PATH` (used to generate the bundled ZIP during the APK build).

```bash
./gradlew --no-daemon -Dkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
python3 scripts/build-zip.py
```

**Outputs**

- `dist/galaxy-memory-diet-<version>.zip` (optional manual installation via the KernelSU, APatch, or Magisk manager)
- `dist/galaxy-memory-diet-<version>-release.apk` (manager app with the bundled module ZIP)
- `dist/SHA256SUMS.txt`

## License and links

[MIT License](LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-memory-diet/issues)

## Support development

If this project helps you, consider supporting my work on [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Support development](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
