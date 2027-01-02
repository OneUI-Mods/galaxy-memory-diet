# Galaxy Memory Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-memory-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-memory-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · **简体中文** · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

面向 Samsung Galaxy / One UI（Android 17 / API 37 及以上）的优化模块与 Material 3 管理应用，**在不精简系统功能的前提下降低内存占用并保持 Swap 响应速度**。支持 KernelSU、APatch 与 Magisk。

## 安装与更新

可通过 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest) 安装和更新稳定版。

管理应用 APK 内置了对应版本的模块 ZIP。安装 APK 并授予 Root 权限后，点击状态卡片上的**安装内置模块**即可。应用会自动检测 KernelSU（`ksud`）、APatch（`apd`）或 Magisk（`magisk`）安装器完成安装，并立即应用配置而无需等待重启。

启动应用时，若已启用的模块旧于内置版本，应用会自动更新；处于待删除状态时则会暂停更新与手动应用。若更新失败，可点击**更新模块**重试。更改或恢复配置需要支持返回应用结果的 v1.0.11 及以上模块。若模块安装成功但仅配置应用失败，请查看日志并点击**立即重新应用**。

通常无需重启或手动刷入 ZIP。如需手动安装，请仅通过 Root 管理应用刷入独立包 `dist/galaxy-memory-diet-<version>.zip`（不支持从 Recovery 刷入）。

## 卸载模块之前

1. 开机后，在 Galaxy Memory Diet 应用日志下方点击**卸载前恢复持久化设置**。若已预约卸载，请先在 Root 管理应用中取消预约，再在 Galaxy Memory Diet 中点击**刷新**。
2. 等待提示确认已清除缓存上限和空进程保留时间的覆盖设置并在下次启动时恢复追踪。应用会回读 `device_config` 与 `persist.traced.enable` 并将结果记录到应用日志。若校验失败，请查看日志并在卸载前重试。
3. 在 Root 管理应用中删除模块并重启设备。VM、THP 等临时参数会在重启后恢复默认。

开机早期运行的 `uninstall.sh` 仅清理配置文件和迁移标记。若跳过恢复步骤，缓存上限、空进程保留时间和追踪的持久化覆盖可能会残留。

## 主要功能

- **ZRAM 压缩算法切换与 Samsung VLU 安全保护**（默认：`lz4`）
  - 默认 `lz4` 兼顾压缩率与解压速度，也可在应用中选择 `zstd`（高压缩）、`lzo-rle`（系统默认）、`lzo` 或 `keep`（不修改）。
  - 在启动早期（`post-fs-data`）Samsung VLU 尚未挂载前，按需重新初始化 `zram0` 并应用目标算法；普通模式下若 Samsung VLU Swap（RAM Plus NAND 回写）已激活，则跳过重置以保留原生 VLU，避免内核崩溃。
- **纯内存 ZRAM 模式（`ram_only_zram`，默认关闭）**
  - 禁用 RAM Plus 的 NAND 回写（VLU），使 ZRAM 仅使用物理内存，同时保留 QPaCE 硬件压缩并支持实时切换 ZRAM 压缩算法。
  - 运行期重建前会在 `swapoff` 之前校验 `MemAvailable` 是否高于 `ZRAM orig + 512 MB`，可用内存不足或读取统计失败时将延迟重建。切换后会校验 Swap 活性，失败时尝试恢复旧算法与容量（不重新挂载 VLU）；即便恢复成功也会记为切换失败。
- **内核 VM 参数调优**
  - `vm.swappiness`（推荐：`60`）
  - `vm.vfs_cache_pressure`（推荐：`150`）
  - `vm.page-cluster = 0`（关闭无意义的 ZRAM 邻近页预读）
- **将 THP（透明大页）限制为 `madvise`**
  - 减少 `AnonHugePages` 以 2 MB 为单位产生的内部碎片。
- **后台缓存进程上限调整**
  - 默认为**系统默认（推荐）**（`max_cached_processes=0`），清除覆盖并交由 One UI 自动管理；手动可选 `64`、`96`、`128`、`256`。
  - 从旧版首次升级时，仅当原保存值为旧默认值 `48` 时迁移为 `0`，后续更新保留手动设定。
  - 为防止 One UI 9 DHA 引发进程反复被杀与重启，新上限生效后若检测到 `CUR_MAX_EMPTY_PROCESSES < 8` 会自动回退为系统默认；连续 4 次检测未确认生效时同样尝试清除覆盖并记录到 `last_apply.log`。
- **空进程保留时间** (v1.0.14)
  - 选择“默认”（`max_empty_time_millis=0`）会清除 `activity_manager` 的覆盖设置，交由 One UI 管理。可选 30 分钟、6 小时、1 天、**2 天（推荐）**或 7 天。缩短时间能减少闲置空进程占用 ZRAM 的时间，但应用可能更常重新加载。
  - 设置保存在 `/data/adb/galaxy_memory_diet/config.conf` 中，开机时会重新应用。取值范围为 `0` 至 `3600000000` 毫秒。2 天对应 `max_empty_time_millis=172800000`。状态卡显示当前生效值，例如 One UI 9 测试机的默认值显示为 `41.7d`，2 天显示为 `2d`。
- **停止常驻 Perfetto / atrace**
  - 停止后台 `traced` / `traced_probes` 并将 `debug.atrace.tags.enableflags` 设为 0，可节省约 70 MB 常驻内存并降低每帧追踪开销。
- **回收 Slab 和 ZRAM** (v1.0.14)
  - 回收 dentry / inode Slab 缓存（`drop_caches=2`）后，支持此功能的设备会向 `/sys/block/zram0/compact` 写入 `1`，整理 zsmalloc 碎片。此操作不会结束已换出的应用，也不会更改 ZRAM 容量、缓存上限或 `vm.swappiness`。
  - 当 `mm_stat` 第三个字段（`mem_used_total`）减小时，应用会分别显示 Slab 和 ZRAM 的释放量。S26 Ultra 的一次测试释放了约 500 MB，实际效果取决于碎片情况。不支持整理的设备仍可回收 Slab。
- **Material 3 与 Material You**
  - 通过应用内的 **Material You** 开关，在跟随壁纸的动态配色（开）与默认蓝色主题（关）之间即时切换。
- **全屏许可协议界面**
  - 集中列出应用本体与开源库名称及许可协议，点开可查看库 ID 并复制完整协议文本。

## 支持语言

管理应用界面支持以下 10 种语言：

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

支持通过 Android 13 及以上系统的应用独立语言设置（**设置 → 应用程序 → Galaxy Memory Diet → 语言**）按应用切换语言。

## 结构与支持环境

- **支持环境** — 运行 One UI（Android 17 / API 37 及以上，`minSdk 37` / `targetSdk 37`）并使用 KernelSU / APatch / Magisk 的 Samsung Galaxy 设备
- `module/` — 三平台通用模块本体（`module.prop`、`customize.sh`、`common.sh`、`zram.sh`、`post-fs-data.sh`、`service.sh`、`action.sh`、`apply.sh`、`uninstall.sh`）
- `app/` — Kotlin 编写的 Material 3 管理应用（`net.ryuya_dev.galaxymemorydiet`）
  - 正式版 APK 启用 R8 代码与资源压缩，并将内置语言资源限定为支持的 10 种语言以保持精简。
- `scripts/build-zip.py` — 依赖正式版 APK 及其 `output-metadata.json`，校验版本名、版本号以及内置与独立 ZIP 的字节一致性后，将 APK、ZIP 与校验文件输出至 `dist/`。

## 构建

需要 Android SDK 37.2、Build Tools 37.0.0、JDK 17 及以上，并将 `python3` 加入 `PATH`（APK 构建期间用于生成内置 ZIP）。

```bash
./gradlew --no-daemon -Dkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
python3 scripts/build-zip.py
```

**构建产物**

- `dist/galaxy-memory-diet-<version>.zip`（通过 KernelSU / APatch / Magisk 手动刷入用）
- `dist/galaxy-memory-diet-<version>-release.apk`（内置模块 ZIP 的管理应用）
- `dist/SHA256SUMS.txt`

## 许可协议与相关链接

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-memory-diet/issues)

## 支持开发

如果这个项目对你有帮助，欢迎通过 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的开发工作。

[![支持开发](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
