# Galaxy Memory Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-memory-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-memory-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest)

**日本語** · [English](README.en.md) · [한국어](docs/README.ko.md) · [简体中文](docs/README.zh-CN.md) · [繁體中文](docs/README.zh-TW.md) · [Русский](docs/README.ru.md) · [Português (Brasil)](docs/README.pt-BR.md) · [Bahasa Indonesia](docs/README.id.md) · [Türkçe](docs/README.tr.md) · [Español](docs/README.es.md)

Samsung Galaxy / One UI（Android 17 / API 37 以降）向けに、**機能を削らずに RAM 使用量を抑え、スワップの応答性を保つ**モジュールと Material 3 管理アプリです。KernelSU / APatch / Magisk に対応しています。

## 導入と更新

安定版は [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) または [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest) から導入・更新できます。

管理アプリの APK には同じ版のモジュール ZIP が内蔵されています。APK をインストールして Root 権限を許可したら、ステータスカードの「**内蔵モジュールを導入**」をタップするだけです。アプリが KernelSU（`ksud`）・APatch（`apd`）・Magisk（`magisk`）のインストーラを自動検出してモジュールを導入し、再起動を待たずに設定を適用します。

アプリ起動時に、有効なモジュールが内蔵版より古ければ自動更新します。削除予約中は更新と手動適用を停止します。更新に失敗した場合は「**モジュールを更新**」で再試行できます。設定の変更や復元には適用結果を返せる v1.0.11 以降のモジュールが必要です。導入後に設定の適用だけが失敗した場合は、ログを確認して「**今すぐ再適用**」を使ってください。

通常は再起動も ZIP の手動導入も不要です。手動で導入したい場合は、単体の `dist/galaxy-memory-diet-<version>.zip` を Root 管理アプリから導入してください。リカバリーからの導入には対応していません。

## モジュールを削除する前に

1. 端末の起動後、Galaxy Memory Diet の適用ログ下にある「**削除前に永続設定を復元**」を押します。すでに削除を予約している場合は Root 管理アプリで予約を取り消し、Galaxy Memory Diet で「更新」を押します。
2. キャッシュ上限と空プロセス保持時間が標準に戻り、次回起動時のトレースが有効になったことをメッセージで確認します。アプリは `device_config` と `persist.traced.enable` を読み戻し、結果を適用ログに記録します。復元に失敗した場合はログを確認し、削除前に再試行してください。
3. Root 管理アプリからモジュールを削除し、再起動します。VM・THP などの一時設定は再起動時に端末の初期設定に戻ります。

起動初期に実行される `uninstall.sh` は設定ファイルと移行記録のみを削除します。復元操作を省くとキャッシュ上限・空プロセス保持時間・トレースの永続設定が残ることがあります。

## 主な機能

- **ZRAM 圧縮アルゴリズム切替 & Samsung VLU 安全保護**（既定: `lz4`）
  - 既定の `lz4` は圧縮率と展開速度のバランスを重視しています。アプリから `zstd`（高圧縮）・`lzo-rle`（標準）・`lzo`・`keep`（変更しない）も選べます。
  - 起動初期（`post-fs-data`）に Samsung VLU がまだ接続されていなければ、必要に応じて `zram0` を再初期化し、指定の圧縮方式を適用します。通常モードで Samsung VLU Swap（RAM Plus の NAND 退避）が稼働中の場合は、カーネルパニックを防ぐため再初期化せず、純正 VLU を維持します。
- **RAM 専用 ZRAM モード（`ram_only_zram`、既定オフ）**
  - RAM Plus の NAND 退避（VLU）を無効化し、ZRAM に RAM だけを使います。QPaCE ハードウェア圧縮を維持したまま、ZRAM 圧縮アルゴリズムを即時に切り替えられます。
  - 動作中に再構築する際は、`swapoff` 前に `MemAvailable` が `ZRAM orig + 512 MB` を超えていることを確認します。空きメモリ不足や使用量・容量の取得失敗時は再構築を延期します。切り替え後にスワップの稼働を確認し、失敗時には旧方式と容量での復旧を試みます。VLU の再接続は行いません。復旧できても切り替え失敗として記録します。
- **カーネル VM チューニング**
  - `vm.swappiness`（推奨: `60`）
  - `vm.vfs_cache_pressure`（推奨: `150`）
  - `vm.page-cluster = 0`（ZRAM の無駄な隣接ページ先読みを無効化）
- **THP（Transparent Huge Pages）の `madvise` 限定**
  - `AnonHugePages` の 2 MB 単位の内部断片化を抑制します。
- **背景キャッシュプロセス上限の調整**
  - 既定は「標準（推奨）」（`max_cached_processes=0`）です。上書きを解除し、One UI に自動調整を任せます。手動では `64`・`96`・`128`・`256` を選べます。
  - 旧版からの初回更新時に、保存値が旧既定値の `48` なら `0` に移行します。以降の更新では手動設定を維持します。
  - One UI 9 の DHA によるプロセスの終了・再起動の繰り返しを防ぐため、要求した上限が反映された時点で `CUR_MAX_EMPTY_PROCESSES < 8` を検出すると標準に戻します。4 回の確認で反映を確認できない場合も上書きの解除を試み、適用失敗として `last_apply.log` に記録します。保存値は維持され、次回適用時に再判定します。
- **空プロセスの保持時間** (v1.0.14)
  - 既定の「標準」（`max_empty_time_millis=0`）では `activity_manager` の上書きを削除し、One UI に任せます。30分・6時間・1日・**2日（推奨）**・7日から選べます。短くすると、長時間使っていない空プロセスが ZRAM を占有する時間を減らせますが、アプリの再読み込みが増えることがあります。
  - 選択は `/data/adb/galaxy_memory_diet/config.conf` に保存し、起動時に再適用します。指定範囲は `0`〜`3600000000` ms、2日は `max_empty_time_millis=172800000` です。ステータスカードには有効な保持時間を表示します。One UI 9 で確認した標準値は `41.7d`、2日なら `2d` と表示されます。
- **常時 Perfetto / atrace の停止**
  - バックグラウンドの `traced` / `traced_probes` を停止し、`debug.atrace.tags.enableflags` を 0 に設定します。常駐メモリを約 70 MB 節約し、毎フレームの計測負荷を抑えます。
- **Slab・ZRAM を回収** (v1.0.14)
  - dentry / inode の Slab を回収（`drop_caches=2`）した後、対応端末では `/sys/block/zram0/compact` に `1` を書き込み、スワップ中のアプリを終了せずに zsmalloc の断片化を解消します。ZRAM 容量、キャッシュ上限、`vm.swappiness` は変更しません。
  - `mm_stat` の第3項目（`mem_used_total`）が減った場合は、Slab と ZRAM の解放量を別々に表示します。S26 Ultra では約 500 MB が戻った例があります。回収量は断片化の状態によって変わり、非対応端末では Slab のみ回収します。
- **Material 3 と Material You**
  - アプリ内の **Material You** スイッチで、壁紙の色に合わせる Dynamic Color（オン）と標準のブルーテーマ（オフ）をすぐに切り替えられます。
- **フルスクリーンのライセンス画面**
  - アプリ本体とオープンソースライブラリの名前・ライセンスをまとめて一覧表示します。詳細画面ではライブラリの ID を確認でき、ライセンス本文をコピーできます。

## 対応言語

管理アプリの UI は以下の 10 言語に対応しています。

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Android 13 以降の OS「アプリの言語」設定（**設定 → アプリ → Galaxy Memory Diet → 言語**）からアプリ単位で言語を切り替えられます。

## 構成・対応環境

- **対応環境** — Samsung Galaxy / One UI（Android 17 / API 37 以降、`minSdk 37` / `targetSdk 37`）で KernelSU / APatch / Magisk のいずれかを使用
- `module/` — 3 環境共通のモジュール本体（`module.prop`, `customize.sh`, `common.sh`, `zram.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`）
- `app/` — Kotlin 製の Material 3 管理アプリ（`net.ryuya_dev.galaxymemorydiet`）
  - リリース APK は R8 によるコード圧縮とリソース縮小に加え、提供ロケールを対応する 10 言語に絞って軽量化しています。
- `scripts/build-zip.py` — リリース APK とその `output-metadata.json` が必要です。バージョン名・コードと内蔵 ZIP のバイト一致を検査し、合格した場合に APK・ZIP・チェックサムを `dist/` に配置します。

## ビルド

Android SDK 37.2、Build Tools 37.0.0、JDK 17 以上と `python3`（APK ビルド時の内蔵 ZIP 生成用）が必要です。

```bash
./gradlew --no-daemon -Dkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
python3 scripts/build-zip.py
```

**生成物**

- `dist/galaxy-memory-diet-<version>.zip`（KernelSU / APatch / Magisk の各マネージャーから手動導入する場合）
- `dist/galaxy-memory-diet-<version>-release.apk`（モジュール ZIP 内蔵の管理アプリ）
- `dist/SHA256SUMS.txt`

## ライセンス・関連リンク

[MIT License](LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-memory-diet/issues)

## 開発を応援する

このプロジェクトが役に立ったら、[GitHub Sponsors](https://github.com/sponsors/ryuya0124) で開発を応援していただけるとうれしいです。

[![開発を応援する](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
