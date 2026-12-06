# Galaxy Memory Diet

Samsung Galaxy（KernelSU 環境）向けに、**機能削減なしで RAM 使用量とスワップ応答速度を両立**する KernelSU モジュール＋Material 3 管理アプリです。

## 主な機能

- **ZRAM 圧縮アルゴリズム切替**（既定: `lz4`）
  - 圧縮倍率だけでなく展開速度も重視した `lz4` を既定とし、`zstd`（高圧縮）・`lzo-rle`（標準）・`keep`（変更しない）をアプリから安全に切り替え可能。
  - `swapoff` 前に `MemAvailable` の安全マージン（`ZRAM orig + 512 MB`）を確認し、`backing_dev` / `disksize` / `writeback_limit` を保持したまま再構築します。
- **カーネル VM チューニング**
  - `vm.swappiness`（推奨: `60`）
  - `vm.vfs_cache_pressure`（推奨: `150`）
  - `vm.page-cluster = 0`（ZRAM の無駄な隣接ページ先読みを無効化）
- **THP（Transparent Huge Pages）の `madvise` 限定**
  - `AnonHugePages` の 2MB 単位の内部断片化を抑制します。
- **背景キャッシュプロセス上限の調整**
  - `device_config put activity_manager max_cached_processes`（推奨: `48`、`0` で標準へ復帰）。
- **常時 Perfetto / atrace の停止**
  - バックグラウンドの `traced` / `traced_probes` と `debug.atrace.tags.enableflags` を停止し、約 70 MB の常駐メモリと毎フレームの計測オーバーヘッドを削減します。
- **ワンタップ Slab 回収 & ログ閲覧**
  - 管理アプリから dentry / inode Slab のみ（`drop_caches=2`）を安全に回収し、解放量と直近の適用ログを確認できます。
- **安全なアンインストール**
  - モジュール削除時の `uninstall.sh` で `max_cached_processes`・THP・`traced` を標準設定へ戻します。

## 構成・対応環境

- **対応環境**: Samsung Galaxy / One UI（Android 17 / API 37 以降、KernelSU 環境）
- `module/`: KernelSU モジュール本体（`module.prop`, `customize.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`）
- `app/`: Kotlin 製 Material 3 管理アプリ（`net.ryuya_dev.galaxymemorydiet`）
- `scripts/build-zip.py`: KernelSU 用 ZIP・署名済み release APK・`SHA256SUMS.txt` を `dist/` へ生成

## ビルド

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

生成物:
- `dist/galaxy-memory-diet-v1.0.0.zip`（KernelSU マネージャーから導入）
- `dist/galaxy-memory-diet-v1.0.0-release.apk`（管理アプリ）
- `dist/SHA256SUMS.txt`
