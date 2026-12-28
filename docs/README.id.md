# Galaxy Memory Diet

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · **Bahasa Indonesia** · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Memory Diet memadukan modul dengan aplikasi pengelola Material 3 untuk **mengurangi penggunaan RAM dan menjaga responsivitas swap tanpa menonaktifkan fitur** pada perangkat Samsung Galaxy dengan One UI (Android 17 / API 37 atau lebih baru). Mendukung KernelSU, APatch, dan Magisk.

## Instalasi dan pembaruan

Instal atau perbarui versi stabil melalui [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) atau [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest).

APK pengelola sudah menyertakan ZIP modul dengan versi yang sama. Instal APK, berikan izin root, lalu ketuk **Instal modul bawaan** pada kartu status. Aplikasi otomatis mendeteksi penginstal KernelSU (`ksud`), APatch (`apd`), atau Magisk (`magisk`), memasang modul, dan langsung menerapkan pengaturan tanpa perlu mulai ulang.

Saat dibuka, aplikasi otomatis memperbarui modul aktif jika lebih lama daripada versi bawaan. Pembaruan dan perubahan manual dijeda saat penghapusan tertunda. Jika pembaruan gagal, ketuk **Perbarui modul** untuk mencoba lagi. Mengubah atau memulihkan pengaturan memerlukan modul v1.0.11 atau lebih baru agar hasil dapat diverifikasi. Jika pemasangan berhasil tetapi penerapan gagal, periksa log lalu ketuk **Terapkan ulang sekarang**.

Biasanya tidak diperlukan reboot atau pemasangan ZIP terpisah. Untuk pemasangan manual, pasang `dist/galaxy-memory-diet-<version>.zip` hanya melalui pengelola root (pemasangan via recovery tidak didukung).

## Sebelum menghapus modul

1. Setelah Android menyala, ketuk **Pulihkan batas cache dan pelacakan sebelum menghapus** di bawah log pada Galaxy Memory Diet. Jika penghapusan sudah dijadwalkan, batalkan dulu di pengelola root lalu ketuk **Segarkan** di aplikasi.
2. Tunggu konfirmasi bahwa penimpaan batas cache telah dihapus dan pelacakan diaktifkan kembali untuk boot berikutnya. Aplikasi membaca ulang `device_config` dan `persist.traced.enable` lalu mencatat hasilnya di log. Jika gagal, coba lagi sebelum menghapus.
3. Hapus modul melalui pengelola root lalu mulai ulang perangkat. Pengaturan sementara VM dan THP akan kembali ke bawaan saat boot.

Saat boot awal, `uninstall.sh` hanya menghapus berkas konfigurasi dan penanda migrasi. Melewati langkah pemulihan dapat meninggalkan penimpaan cache dan pelacakan permanen.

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
- **Menghentikan Perfetto / atrace selalu aktif**
  - Menghentikan `traced` / `traced_probes` di latar belakang dan mengatur `debug.atrace.tags.enableflags` ke 0, menghemat sekitar 70 MB memori residen serta mengurangi beban pelacakan tiap bingkai.
- **Pembersihan Slab satu ketukan & log penerapan**
  - Membebaskan cache Slab dentry/inode (`drop_caches=2`) dengan aman dari aplikasi dan menampilkan memori yang dibebaskan beserta log terbaru.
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
./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon
python3 scripts/build-zip.py
```

**Keluaran**

- `dist/galaxy-memory-diet-<version>.zip` (pemasangan manual opsional melalui KernelSU, APatch, atau Magisk)
- `dist/galaxy-memory-diet-<version>-release.apk` (aplikasi pengelola dengan ZIP modul bawaan)
- `dist/SHA256SUMS.txt`

## Lisensi dan tautan

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-memory-diet/issues)
