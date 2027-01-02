# Galaxy Memory Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-memory-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-memory-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · **繁體中文** · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

專為 Samsung Galaxy / One UI（Android 17 / API 37 以上）設計的模組與 Material 3 管理應用程式，**在不精簡功能的前提下降低 RAM 用量並維持 Swap 回應速度**。支援 KernelSU、APatch 與 Magisk。

## 安裝與更新

穩定版可透過 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest) 安裝與更新。

管理應用程式 APK 內建相同版本的模組 ZIP。安裝 APK 並授予 Root 權限後，點選狀態卡片上的**安裝內建模組**即可。應用程式會自動偵測 KernelSU（`ksud`）、APatch（`apd`）或 Magisk（`magisk`）安裝程式並完成安裝，無需等待重新開機即套用設定。

啟動應用程式時，若已啟用的模組版本低於內建版，將會自動更新；排程移除期間則會暫停更新與手動套用。若更新失敗，可點選**更新模組**重試。變更或還原設定需要可回報套用結果的 v1.0.11 以上模組。若安裝成功但套用設定失敗，請檢視日誌並點選**立即重新套用**。

一般無須重新開機或手動安裝 ZIP。若偏好手動安裝，請僅透過 Root 管理應用程式安裝獨立套件 `dist/galaxy-memory-diet-<version>.zip`（不支援從 Recovery 安裝）。

## 移除模組之前

1. 開機後，點選 Galaxy Memory Diet 套用日誌下方的**移除前還原永久設定**。若已排程移除，請先於 Root 管理應用程式取消排程，再回到 Galaxy Memory Diet 點選**重新整理**。
2. 等待確認快取上限與空行程保留時間的覆寫均已清除且下次開機將恢復追蹤的訊息。應用程式會讀回 `device_config` 與 `persist.traced.enable` 並寫入套用日誌。若驗證失敗，請檢視日誌並於移除前重試。
3. 於 Root 管理應用程式移除模組並重新開機。VM、THP 等暫時設定會在重新開機後回復原廠值。

開機初期執行的 `uninstall.sh` 僅會刪除設定檔與移轉標記。略過還原步驟可能會留下快取上限、空行程保留時間與追蹤的永久覆寫設定。

## 主要功能

- **ZRAM 壓縮演算法切換與 Samsung VLU 安全保護**（預設：`lz4`）
  - 預設 `lz4` 兼顧壓縮率與解壓速度，亦可於應用程式內選擇 `zstd`（高壓縮）、`lzo-rle`（原廠）、`lzo` 或 `keep`（不變更）。
  - 開機早期（`post-fs-data`）在 Samsung VLU 尚未掛載前，視需要重新初始化 `zram0` 並套用目標演算法；一般模式下若 Samsung VLU Swap（RAM Plus NAND 回寫）已啟用，則略過重設以保留原廠 VLU 並防止核心當機。
- **純 RAM ZRAM 模式（`ram_only_zram`，預設關閉）**
  - 停用 RAM Plus 的 NAND 回寫（VLU），讓 ZRAM 僅使用實體記憶體，同時保留 QPaCE 硬體壓縮並支援即時切換 ZRAM 壓縮演算法。
  - 運作中重建前會於 `swapoff` 前確認 `MemAvailable` 高於 `ZRAM orig + 512 MB`，可用記憶體不足或缺少統計資料時將延後重建。切換後會驗證 Swap 是否啟用，失敗時嘗試還原先前演算法與容量（不重新掛載 VLU），即使還原成功亦記錄為切換失敗。
- **核心 VM 調校**
  - `vm.swappiness`（建議：`60`）
  - `vm.vfs_cache_pressure`（建議：`150`）
  - `vm.page-cluster = 0`（停用不必要的 ZRAM 相鄰頁預讀）
- **將 THP（Transparent Huge Pages）限制為 `madvise`**
  - 減少 `AnonHugePages` 以 2 MB 為單位的內部碎片。
- **背景快取程序上限調整**
  - 預設為**原廠（建議）**（`max_cached_processes=0`），清除覆寫交由 One UI 自動管理；手動可選 `64`、`96`、`128`、`256`。
  - 自舊版首次升級時，僅當保存值為舊預設 `48` 才移轉為 `0`，後續更新會保留手動設定。
  - 為避免 One UI 9 DHA 導致程序反覆中止與重啟，新上限生效時若偵測到 `CUR_MAX_EMPTY_PROCESSES < 8` 會回復原廠設定；連續 4 次確認仍未生效亦會嘗試清除覆寫並記錄於 `last_apply.log`。
- **空行程保留時間** (v1.0.14)
  - 選擇「預設」（`max_empty_time_millis=0`）會清除 `activity_manager` 的覆寫設定，交由 One UI 管理。可選 30 分鐘、6 小時、1 天、**2 天（建議）**或 7 天。縮短時間可減少閒置空行程占用 ZRAM 的時間，但應用程式可能更常重新載入。
  - 設定會儲存在 `/data/adb/galaxy_memory_diet/config.conf`，開機時會重新套用。可設定 `0` 至 `3600000000` 毫秒。2 天對應 `max_empty_time_millis=172800000`。狀態卡顯示目前生效的值，例如 One UI 9 測試裝置的預設值顯示為 `41.7d`，2 天則顯示為 `2d`。
- **停止常駐 Perfetto / atrace**
  - 停止背景 `traced` / `traced_probes` 並將 `debug.atrace.tags.enableflags` 設為 0，節省約 70 MB 常駐記憶體並降低每影格追蹤負擔。
- **回收 Slab 和 ZRAM** (v1.0.14)
  - 回收 dentry / inode Slab 快取（`drop_caches=2`）後，支援此功能的裝置會將 `1` 寫入 `/sys/block/zram0/compact`，重整 zsmalloc 碎片。此操作不會結束已換出的應用程式，也不會變更 ZRAM 容量、快取上限或 `vm.swappiness`。
  - 若 `mm_stat` 的第三個欄位（`mem_used_total`）減少，應用程式會分別顯示 Slab 和 ZRAM 的釋放量。S26 Ultra 曾在一次測試中釋放約 500 MB，實際效果取決於碎片狀況。不支援重整的裝置仍可回收 Slab。
- **Material 3 與 Material You**
  - 透過應用程式內的 **Material You** 開關，在隨桌布變化的動態色彩（開）與預設藍色主題（關）之間即時切換。
- **全螢幕授權條款畫面**
  - 統一列出應用程式本體與開源函式庫名稱與授權，開啟項目即可檢視函式庫 ID 並複製完整授權全文。

## 支援語言

管理應用程式 UI 支援以下 10 種語言：

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

可透過 Android 13 以上系統的個別應用程式語言設定（**設定 → 應用程式 → Galaxy Memory Diet → 語言**）獨立切換語言。

## 結構與支援環境

- **支援環境** — 搭載 One UI（Android 17 / API 37 以上，`minSdk 37` / `targetSdk 37`）並使用 KernelSU / APatch / Magisk 的 Samsung Galaxy 裝置
- `module/` — 三平台共用模組本體（`module.prop`、`customize.sh`、`common.sh`、`zram.sh`、`post-fs-data.sh`、`service.sh`、`action.sh`、`apply.sh`、`uninstall.sh`）
- `app/` — Kotlin 撰寫的 Material 3 管理應用程式（`net.ryuya_dev.galaxymemorydiet`）
  - 正式版 APK 啟用 R8 程式碼與資源壓縮，並將收錄語言限定為支援的 10 種語言以維持輕量。
- `scripts/build-zip.py` — 需搭配正式版 APK 與 `output-metadata.json`，驗證版本名稱、代碼與內建／獨立 ZIP 位元一致後，將 APK、ZIP 與校驗檔輸出至 `dist/`。

## 建置

需要 Android SDK 37.2、Build Tools 37.0.0、JDK 17 以上，並將 `python3` 加入 `PATH`（建置 APK 時產生內建 ZIP 用）。

```bash
./gradlew --no-daemon -Dkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
python3 scripts/build-zip.py
```

**輸出檔案**

- `dist/galaxy-memory-diet-<version>.zip`（透過 KernelSU / APatch / Magisk 手動安裝用）
- `dist/galaxy-memory-diet-<version>-release.apk`（內建模組 ZIP 的管理應用程式）
- `dist/SHA256SUMS.txt`

## 授權與相關連結

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-memory-diet/issues)

## 支持開發

如果這個專案對你有幫助，歡迎透過 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的開發工作。

[![支持開發](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
