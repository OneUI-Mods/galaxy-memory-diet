# Galaxy Memory Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-memory-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-memory-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · **Bahasa Indonesia** · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Memory Diet memadukan modul dengan aplikasi pengelola Material 3 untuk **mengurangi penggunaan RAM dan menjaga responsivitas swap tanpa menonaktifkan fitur** pada perangkat Samsung Galaxy dengan One UI (Android 17 / API 37 atau lebih baru). Mendukung KernelSU, APatch, dan Magisk.

## Instalasi dan pembaruan

Instal atau perbarui versi stabil melalui [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) atau [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest).

APK pengelola sudah menyertakan ZIP modul dengan versi yang sama. Instal APK, berikan izin root, lalu ketuk **Instal modul bawaan** pada kartu status. Aplikasi otomatis mendeteksi penginstal KernelSU (`ksud`), APatch (`apd`), atau Magisk (`magisk`), memasang modul, dan langsung menerapkan pengaturan tanpa perlu mulai ulang.

Saat dibuka, aplikasi otomatis memperbarui modul aktif jika lebih lama daripada versi bawaan. Pembaruan dan perubahan manual dijeda saat penghapusan tertunda. Jika pembaruan gagal, ketuk **Perbarui modul** untuk mencoba lagi. Mengubah atau memulihkan pengaturan memerlukan modul v1.0.11 atau lebih baru agar hasil dapat diverifikasi. Jika pemasangan berhasil tetapi penerapan gagal, periksa log lalu ketuk **Terapkan ulang sekarang**.

Biasanya tidak diperlukan reboot atau pemasangan ZIP terpisah. Untuk pemasangan manual, pasang `dist/galaxy-memory-diet-<version>.zip` hanya melalui pengelola root (pemasangan via recovery tidak didukung).

## Sebelum menghapus modul

1. Setelah Android menyala, ketuk **Pulihkan setelan permanen sebelum menghapus modul** di bawah log pada Galaxy Memory Diet. Jika penghapusan sudah dijadwalkan, batalkan dulu di pengelola root lalu ketuk **Segarkan** di aplikasi.
2. Tunggu konfirmasi bahwa batas cache dan masa simpan proses kosong telah kembali ke nilai bawaan dan pelacakan diaktifkan kembali untuk boot berikutnya. Aplikasi membaca ulang `device_config` dan `persist.traced.enable` lalu mencatat hasilnya di log. Jika gagal, coba lagi sebelum menghapus.
3. Hapus modul melalui pengelola root lalu mulai ulang perangkat. Pengaturan sementara VM dan THP akan kembali ke bawaan saat boot.

Saat boot awal, `uninstall.sh` hanya menghapus berkas konfigurasi dan penanda migrasi. Melewati langkah pemulihan dapat meninggalkan perubahan permanen pada batas cache, masa simpan proses kosong, dan pelacakan.

## Fitur utama

- **Pengalihan algoritma kompresi ZRAM & perlindungan Samsung VLU** (default: `lz4`)
  - Default `lz4` menyeimbangkan rasio kompresi dan kecepatan dekompresi; Anda juga dapat memilih `zstd` (kompresi tinggi), `lzo-rle` (bawaan), `lzo`, atau `keep` (tidak diubah).
  - Pada awal boot (`post-fs-data`) sebelum Samsung VLU terpasang, modul menginisialisasi ulang `zram0` bila perlu. Pada mode normal, jika Samsung VLU Swap (writeback NAND RAM Plus) sudah aktif, reset dilewati demi menjaga VLU bawaan dan mencegah kernel panic.
- **Mode ZRAM khusus RAM (`ram_only_zram`, nonaktif secara default)**
  - Menonaktifkan writeback NAND RAM Plus (VLU) sehingga ZRAM hanya memakai RAM, sembari mempertahankan kompresi perangkat keras QPaCE dan memungkinkan pergantian algoritma secara langsung.
  - Sebelum `swapoff` saat pembangunan ulang langsung, modul memastikan `MemAvailable` melebihi `ZRAM orig + 512 MB`; jika memori kurang atau pengukuran tidak lengkap, proses ditunda. Aktivitas swap diverifikasi setelah pergantian, dan pemulihan ke algoritma/ukuran lama dicoba bila gagal (tanpa menyambung ulang VLU).
- **Penyetelan VM kernel**
  - `vm.swappiness` (disarankan: `60`)
  - `vm.vfs_cache_pressure` (disarankan: `150`)
  - `vm.page-cluster = 0` (menonaktifkan readahead ZRAM yang tidak perlu)
- **Membatasi THP (Transparent Huge Pages) ke `madvise`**
  - Mengurangi fragmentasi internal 2 MB pada `AnonHugePages`.
- **Batas proses latar belakang yang di-cache**
  - Default adalah **Bawaan (Disarankan)** (`max_cached_processes=0`) agar One UI mengelola otomatis. Pilihan manual: `64`, `96`, `128`, `256`.
  - Pada peningkatan pertama dari versi lama, nilai default lama `48` dimigrasikan ke `0`; pengaturan manual tetap dipertahankan.
  - Untuk mencegah siklus penghentian dan mulai ulang proses oleh DHA One UI 9, perilaku bawaan dipulihkan jika `CUR_MAX_EMPTY_PROCESSES < 8` terdeteksi setelah batas berlaku. Jika empat pemeriksaan gagal memastikan batas baru, penimpaan dihapus dan kegagalan dicatat di `last_apply.log`.
- **Masa simpan proses kosong** (v1.0.14)
  - **Bawaan** (`max_empty_time_millis=0`) menghapus setelan khusus di `activity_manager` dan menyerahkan pengaturan ke One UI. Pilih 30 menit, 6 jam, 1 hari, **2 hari (disarankan)**, atau 7 hari. Durasi yang lebih singkat mengurangi waktu proses kosong menempati ZRAM, tetapi aplikasi mungkin lebih sering dimuat ulang.
  - Modul menyimpan pilihan di `/data/adb/galaxy_memory_diet/config.conf` dan menerapkannya kembali saat boot. Nilai yang didukung berkisar dari `0` hingga `3600000000` ms. Untuk dua hari, gunakan `max_empty_time_millis=172800000`. Kartu status menampilkan nilai yang berlaku, misalnya `41.7d` untuk nilai bawaan pada perangkat uji One UI 9 atau `2d` untuk dua hari.
- **Menghentikan Perfetto / atrace selalu aktif**
  - Menghentikan `traced` / `traced_probes` di latar belakang dan mengatur `debug.atrace.tags.enableflags` ke 0, menghemat sekitar 70 MB memori residen serta mengurangi beban pelacakan tiap bingkai.
- **Bersihkan Slab dan ZRAM** (v1.0.14)
  - Setelah membersihkan cache Slab dentry dan inode (`drop_caches=2`), modul menulis `1` ke `/sys/block/zram0/compact` pada perangkat yang mendukungnya. Pemadatan halaman zsmalloc tidak menutup aplikasi di swap atau mengubah kapasitas ZRAM, batas cache, maupun `vm.swappiness`.
  - Jika nilai kolom ketiga `mm_stat` (`mem_used_total`) turun, aplikasi menampilkan jumlah memori yang dibebaskan dari Slab dan ZRAM secara terpisah. Satu pengujian pada S26 Ultra membebaskan sekitar 500 MB. Hasilnya bergantung pada fragmentasi. Perangkat tanpa dukungan pemadatan tetap dapat membersihkan Slab.
- **Material 3 dan Material You**
  - Sakelar **Material You** mengganti tema secara instan antara Dynamic Color dari wallpaper (aktif) dan tema biru standar (nonaktif).
- **Layar lisensi layar penuh**
  - Menampilkan daftar lisensi aplikasi dan pustaka sumber terbuka secara terpadu, lengkap dengan ID pustaka dan salin teks penuh.

## Bahasa yang didukung

Antarmuka aplikasi pengelola mendukung 10 bahasa:

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Anda dapat mengganti bahasa khusus aplikasi melalui pengaturan bahasa per aplikasi Android 13+ (**Pengaturan → Aplikasi → Galaxy Memory Diet → Bahasa**).

## Struktur & Kompatibilitas

- **Kompatibilitas** — Samsung Galaxy / One UI (Android 17 / API 37 atau lebih baru, `minSdk 37` / `targetSdk 37`) dengan KernelSU, APatch, atau Magisk
- `module/` — Modul bersama untuk ketiga platform (`module.prop`, `customize.sh`, `common.sh`, `zram.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`)
- `app/` — Aplikasi pengelola Material 3 dalam Kotlin (`net.ryuya_dev.galaxymemorydiet`)
  - APK rilis diperkecil dengan R8 code & resource shrinking serta hanya menyertakan 10 bahasa yang didukung.
- `scripts/build-zip.py` — Memerlukan APK rilis dan `output-metadata.json`, memverifikasi versi serta kesesuaian byte-per-byte ZIP bawaan dan mandiri sebelum menulis APK, ZIP, dan checksum ke `dist/`.

## Build

Memerlukan Android SDK 37.2, Build Tools 37.0.0, JDK 17+, dan `python3` di `PATH` (digunakan untuk membuat ZIP bawaan saat build APK).

```bash
./gradlew --no-daemon -Dkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
python3 scripts/build-zip.py
```

**Keluaran**

- `dist/galaxy-memory-diet-<version>.zip` (pemasangan manual opsional melalui KernelSU, APatch, atau Magisk)
- `dist/galaxy-memory-diet-<version>-release.apk` (aplikasi pengelola dengan ZIP modul bawaan)
- `dist/SHA256SUMS.txt`

## Lisensi dan tautan

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-memory-diet/issues)

## Dukung pengembangan

Jika proyek ini bermanfaat bagi Anda, Anda bisa mendukung pengembangannya melalui [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Dukung pengembangan](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
