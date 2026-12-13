# Galaxy Memory Diet

[日本語](README.md) · [English](README.en.md)

Samsung Galaxy（KernelSU 環境）向けに、**機能削減なしで RAM 使用量とスワップ応答速度を両立**する KernelSU モジュール＋Material 3 管理アプリです。

## 導入と更新

APK をインストールして Root 権限を許可し、ステータスカードの「内蔵モジュールを導入」をタップします。アプリが KernelSU、APatch、Magisk のインストーラを検出し、導入後すぐに設定を適用します。

アプリ起動時に、有効なモジュールが内蔵版より古ければ自動更新します。失敗した場合は「モジュールを更新」で再試行できます。通常は再起動も ZIP の手動導入も不要です。

## 主な機能

- **ZRAM 圧縮アルゴリズム切替 & Samsung VLU 安全保護**（既定: `lz4`）
  - 圧縮倍率だけでなく展開速度も重視した `lz4` を既定とし、`zstd`（高圧縮）・`lzo-rle`（標準）・`keep`（変更しない）をアプリから安全に切り替え可能。
  - 起動初期（`post-fs-data` 段階）で Samsung VLU 未アタッチ状態の `zram0` を安全に再初期化して指定アルゴリズムへ切り替えます。Samsung VLU Swap（RAM Plus の NAND 退避）が既に稼働している場合は、ライブ再初期化によるカーネルパニックを防ぐため純正 VLU を保護します。
- **RAM 専用 ZRAM モード（`ram_only_zram`、既定オフ）**
  - オンにすると RAM Plus の NAND 退避（VLU）を無効化して純粋な RAM 専用 ZRAM として運用し、QPaCE ハードウェア圧縮を維持したまま、パニックなしで ZRAM 圧縮アルゴリズムを即時切り替えできます。
  - ライブ再構築時は `swapoff` 前に `MemAvailable` の安全マージン（`ZRAM orig + 512 MB`）を確認したうえで安全に再初期化します。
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
- `module/`: KernelSU モジュール本体（`module.prop`, `customize.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`）
- `app/`: Kotlin 製 Material 3 管理アプリ（`net.ryuya_dev.galaxymemorydiet`）
- `scripts/build-zip.py`: KernelSU 用 ZIP・署名済み release APK・`SHA256SUMS.txt` を `dist/` へ生成

## ビルド

APK のビルド時にも内蔵 ZIP を生成するため、`python3` を PATH に追加してください。

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

生成物:
- `dist/galaxy-memory-diet-<version>.zip`（KernelSU マネージャーから導入）
- `dist/galaxy-memory-diet-<version>-release.apk`（管理アプリ）
- `dist/SHA256SUMS.txt`
