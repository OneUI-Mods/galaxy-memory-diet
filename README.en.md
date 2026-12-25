# Galaxy Memory Diet

[日本語](README.md) · [English](README.en.md)

Galaxy Memory Diet pairs a module with a Material 3 manager app to **reduce RAM usage and keep swap responsive without disabling features** on Samsung Galaxy devices running One UI (Android 17 / API 37 or later). It supports KernelSU / APatch / Magisk.

## Installation and updates

Install or update the stable release through [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) or [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest).

In v1.0.10, the manager APK includes the module ZIP. Install the APK, grant root access, then tap **Install bundled module** on the status card. The app automatically detects the KernelSU (`ksud`), APatch (`apd`), or Magisk (`magisk`) installer, installs the module, and applies your settings immediately without waiting for a reboot.

At launch, the app automatically updates an enabled module if it is older than the bundled version. If the update fails, tap **Update module** to retry.

You normally won’t need to reboot or install a separate ZIP. If you prefer a manual installation, the standalone `dist/galaxy-memory-diet-<version>.zip` is also available.

## Features

- **ZRAM compression algorithm switching & Samsung VLU protection** (default: `lz4`)
  - The default `lz4` balances compression ratio and decompression speed. You can also select `zstd` (high compression), `lzo-rle` (stock), or `keep` (no change) in the app.
  - Early in boot (`post-fs-data`), before Samsung VLU attaches, the module reinitializes `zram0` as needed to apply the selected algorithm. In normal mode, if Samsung VLU Swap (RAM Plus NAND writeback) is already active, the module skips the reset to preserve stock VLU and prevent kernel panics.
- **RAM-Only ZRAM mode (`ram_only_zram`, off by default)**
  - Disables RAM Plus NAND writeback (VLU) so ZRAM uses only RAM. You can switch ZRAM compression algorithms on the fly while keeping QPaCE hardware compression.
  - Before running `swapoff` during a live rebuild, the module checks that `MemAvailable` exceeds `ZRAM orig + 512 MB`. If available memory is too low, it defers the rebuild until the next boot.
- **Kernel VM tuning**
  - `vm.swappiness` (recommended: `60`)
  - `vm.vfs_cache_pressure` (recommended: `150`)
  - `vm.page-cluster = 0` (disables unnecessary ZRAM swap readahead)
- **Restrict THP (Transparent Huge Pages) to `madvise`**
  - Reduces 2 MB internal fragmentation in `AnonHugePages`.
- **Cached background process cap**
  - v1.0.10 defaults to **Stock (Recommended)** (`max_cached_processes=0`). This clears the override so One UI manages the cap automatically. Manual choices are `64`, `96`, `128`, and `256`.
  - On the first upgrade from an older version, the installer changes the saved cap to `0` only if it matches the old default of `48`. Later updates preserve manual settings.
  - To prevent repeated process kills and restarts under One UI 9 DHA, the module restores stock behavior if it detects `CUR_MAX_EMPTY_PROCESSES < 8` immediately after applying a manual cap. It records the reason in `last_apply.log` and checks the saved cap again on the next apply.
- **Stop always-on Perfetto / atrace**
  - Stops background `traced` / `traced_probes` and sets `debug.atrace.tags.enableflags` to 0. This saves about 70 MB of resident memory and reduces per-frame tracing overhead.
- **One-tap Slab reclaim & apply logs**
  - Safely reclaims kernel dentry/inode Slab caches (`drop_caches=2`) from the app and shows freed memory and recent apply logs.
- **Material 3 and Material You**
  - Use the in-app **Material You** switch to instantly toggle between wallpaper-based Dynamic Color (on) and the default blue theme (off).
- **Full-screen licenses**
  - A single list shows the names and licenses of the app and its open-source libraries. Open an entry to check the library ID or copy the full license text.
- **Clean uninstall**
  - `uninstall.sh` restores `max_cached_processes`, THP, and `traced` back to stock defaults on removal.

## Structure & Compatibility

- **Compatibility** — Samsung Galaxy / One UI (Android 17 / API 37 or later) with KernelSU / APatch / Magisk
- `module/` — Module shared by all three platforms (`module.prop`, `customize.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`)
- `app/` — Material 3 manager app written in Kotlin (`net.ryuya_dev.galaxymemorydiet`)
  - The release build keeps the APK small with R8 code shrinking, resource shrinking, and locale resources limited to Japanese and English.
- `scripts/build-zip.py` — Generates the module ZIP and `SHA256SUMS.txt` in `dist/` and copies the signed release APK there if available.

## Build

Make sure `python3` is on your PATH. The APK build uses it to generate the bundled ZIP.

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

**Outputs**

- `dist/galaxy-memory-diet-<version>.zip` (optional manual installation via the KernelSU, APatch, or Magisk manager)
- `dist/galaxy-memory-diet-<version>-release.apk` (manager app with the bundled module ZIP)
- `dist/SHA256SUMS.txt`
