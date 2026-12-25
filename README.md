# Galaxy Memory Diet

[日本語](README.md) · [English](README.en.md)

Samsung Galaxy / One UI（Android 17 / API 37 以降）向けに、**機能を削らずに RAM 使用量を抑え、スワップの応答性を保つ**モジュールと Material 3 管理アプリです。KernelSU / APatch / Magisk に対応しています。

## 導入と更新

安定版は [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) または [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest) から導入・更新できます。

v1.0.10 では管理アプリの APK にモジュール ZIP が内蔵されています。APK をインストールして Root 権限を許可したら、ステータスカードの「**内蔵モジュールを導入**」をタップするだけです。アプリが KernelSU（`ksud`）・APatch（`apd`）・Magisk（`magisk`）のインストーラを自動検出してモジュールを導入し、再起動を待たずに設定を適用します。

アプリ起動時に、有効なモジュールが内蔵版より古ければ自動更新します。失敗した場合は「**モジュールを更新**」で再試行できます。

通常は再起動も ZIP の手動導入も不要です。手動で導入したい場合は、単体の `dist/galaxy-memory-diet-<version>.zip` も利用できます。

## 主な機能

- **ZRAM 圧縮アルゴリズム切替 & Samsung VLU 安全保護**（既定: `lz4`）
  - 既定の `lz4` は圧縮率と展開速度のバランスを重視しています。アプリから `zstd`（高圧縮）・`lzo-rle`（標準）・`keep`（変更しない）も選べます。
  - 起動初期（`post-fs-data`）に Samsung VLU がまだ接続されていなければ、必要に応じて `zram0` を再初期化し、指定の圧縮方式を適用します。通常モードで Samsung VLU Swap（RAM Plus の NAND 退避）が稼働中の場合は、カーネルパニックを防ぐため再初期化せず、純正 VLU を維持します。
- **RAM 専用 ZRAM モード（`ram_only_zram`、既定オフ）**
  - RAM Plus の NAND 退避（VLU）を無効化し、ZRAM に RAM だけを使います。QPaCE ハードウェア圧縮を維持したまま、ZRAM 圧縮アルゴリズムを即時に切り替えられます。
  - 動作中に再構築する際は、`swapoff` 前に `MemAvailable` が `ZRAM orig + 512 MB` を超えていることを確認します。空きメモリが足りない場合は、次回起動時まで再構築を見送ります。
- **カーネル VM チューニング**
  - `vm.swappiness`（推奨: `60`）
  - `vm.vfs_cache_pressure`（推奨: `150`）
  - `vm.page-cluster = 0`（ZRAM の無駄な隣接ページ先読みを無効化）
- **THP（Transparent Huge Pages）の `madvise` 限定**
  - `AnonHugePages` の 2MB 単位の内部断片化を抑制します。
- **背景キャッシュプロセス上限の調整**
  - v1.0.10 の既定は「標準（推奨）」（`max_cached_processes=0`）です。上書きを解除し、One UI に自動調整を任せます。手動では `64`・`96`・`128`・`256` を選べます。
  - 旧版からの初回更新時に、保存値が旧既定値の `48` なら `0` に移行します。以降の更新では手動設定を維持します。
  - One UI 9 の DHA によるプロセスの終了・再起動の繰り返しを防ぐため、手動適用直後に `CUR_MAX_EMPTY_PROCESSES < 8` を検出すると標準に戻し、理由を `last_apply.log` に記録します。保存値は維持され、次回適用時に再判定します。
- **常時 Perfetto / atrace の停止**
  - バックグラウンドの `traced` / `traced_probes` を停止し、`debug.atrace.tags.enableflags` を 0 に設定します。常駐メモリを約 70 MB 節約し、毎フレームの計測負荷を抑えます。
- **ワンタップ Slab 回収 & ログ閲覧**
  - 管理アプリから dentry / inode Slab のみ（`drop_caches=2`）を安全に回収し、解放量と直近の適用ログを確認できます。
- **Material 3 と Material You**
  - アプリ内の **Material You** スイッチで、壁紙の色に合わせる Dynamic Color（オン）と標準のブルーテーマ（オフ）をすぐに切り替えられます。
- **フルスクリーンのライセンス画面**
  - アプリ本体とオープンソースライブラリの名前・ライセンスをまとめて一覧表示します。詳細画面ではライブラリの ID を確認でき、ライセンス本文をコピーできます。
- **安全なアンインストール**
  - モジュール削除時の `uninstall.sh` で `max_cached_processes`・THP・`traced` を標準設定へ戻します。

## 構成・対応環境

- **対応環境** — Samsung Galaxy / One UI（Android 17 / API 37 以降）で KernelSU / APatch / Magisk のいずれかを使用
- `module/` — 3 環境共通のモジュール本体（`module.prop`, `customize.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`）
- `app/` — Kotlin 製の Material 3 管理アプリ（`net.ryuya_dev.galaxymemorydiet`）
  - リリース APK は R8 によるコード圧縮とリソース縮小に加え、提供ロケールを日本語・英語に絞って軽量化しています。
- `scripts/build-zip.py` — モジュール ZIP と `SHA256SUMS.txt` を `dist/` に生成し、署名済みのリリース APK があれば同じ場所にコピーします。

## ビルド

APK のビルド時にも内蔵 ZIP を生成するため、`python3` を PATH に追加してください。

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

**生成物**

- `dist/galaxy-memory-diet-<version>.zip`（KernelSU / APatch / Magisk の各マネージャーから手動導入する場合）
- `dist/galaxy-memory-diet-<version>-release.apk`（モジュール ZIP 内蔵の管理アプリ）
- `dist/SHA256SUMS.txt`
