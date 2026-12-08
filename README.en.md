# Galaxy Memory Diet

[日本語](README.md) · [English](README.en.md)

A KernelSU module and Kotlin Material 3 manager app for Samsung Galaxy (KernelSU) that **balances RAM usage and swap responsiveness without disabling features**.

## Features

- **ZRAM compression algorithm switching & Samsung VLU protection** (default: `lz4`)
  - Defaults to `lz4` for a balance of decompression speed and ratio, with safe switching between `lz4`, `zstd` (high ratio), `lzo-rle` (stock), and `keep` (unchanged) from the manager app.
  - Safely reinitializes `zram0` at `post-fs-data` before Samsung VLU attaches so the target algorithm can be applied cleanly. When Samsung VLU Swap (RAM Plus NAND writeback) is already active, live resets are blocked to prevent kernel panics.
- **RAM-Only ZRAM mode (`ram_only_zram`, off by default)**
  - When enabled, detaches Samsung VLU / RAM Plus NAND writeback to run pure RAM-backed ZRAM while preserving QPaCE hardware compression, allowing safe live ZRAM algorithm switching with zero kernel panic risk.
  - Before any live `swapoff`, verifies a `MemAvailable` safety margin (`ZRAM orig + 512 MB`).
- **Kernel VM tuning**
  - `vm.swappiness` (recommended: `60`)
  - `vm.vfs_cache_pressure` (recommended: `150`)
  - `vm.page-cluster = 0` (disables unnecessary ZRAM swap readahead)
- **Restrict THP (Transparent Huge Pages) to `madvise`**
  - Reduces 2 MB internal fragmentation in `AnonHugePages`.
- **Cached background process cap**
  - Configures `device_config put activity_manager max_cached_processes` (recommended: `48`; set `0` to restore stock).
- **Stop always-on Perfetto / atrace**
  - Stops background `traced` / `traced_probes` and clears `debug.atrace.tags.enableflags`, saving ~70 MB of resident memory and per-frame tracing overhead.
- **One-tap Slab reclaim & apply logs**
  - Safely reclaims kernel dentry/inode Slab caches (`drop_caches=2`) from the app and shows freed memory and recent apply logs.
- **Clean uninstall**
  - `uninstall.sh` restores `max_cached_processes`, THP, and `traced` back to stock defaults on removal.

## Structure & Compatibility

- **Compatibility**: Samsung Galaxy / One UI (Android 17 / API 37 or later, KernelSU)
- `module/`: KernelSU module (`module.prop`, `customize.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`)
- `app/`: Kotlin Material 3 manager app (`net.ryuya_dev.galaxymemorydiet`)
- `scripts/build-zip.py`: Packages the KernelSU ZIP, signed release APK, and `SHA256SUMS.txt` into `dist/`

## Build

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

Outputs:
- `dist/galaxy-memory-diet-<version>.zip` (install via KernelSU Manager)
- `dist/galaxy-memory-diet-<version>-release.apk` (manager app)
- `dist/SHA256SUMS.txt`
