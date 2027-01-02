# Galaxy Memory Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-memory-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-memory-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · **Türkçe** · [Español](README.es.md)

Samsung Galaxy / One UI (Android 17 / API 37 ve üzeri) cihazlarda **özellikleri kısıtlamadan RAM kullanımını azaltan ve takas (swap) tepkiselliğini koruyan** modül ve Material 3 yönetim uygulamasıdır. KernelSU, APatch ve Magisk’i destekler.

## Kurulum ve güncelleme

Kararlı sürümü [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) veya [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest) üzerinden kurup güncelleyebilirsiniz.

Yönetim uygulaması APK’sı aynı sürümün modül ZIP paketini içinde barındırır. APK’yı kurup root izni verdikten sonra durum kartındaki **Yerleşik modülü kur** düğmesine dokunun. Uygulama KernelSU (`ksud`), APatch (`apd`) veya Magisk (`magisk`) yükleyicisini otomatik algılayarak modülü kurar ve yeniden başlatmayı beklemeden ayarları uygular.

Açılışta etkin modül yerleşik sürümden eskiyse otomatik güncellenir; kaldırma bekleniyorken güncelleme ve manuel uygulama duraklatılır. Güncelleme başarısız olursa **Modülü güncelle** ile tekrar deneyin. Ayar değiştirme ve geri yükleme için sonuç doğrulayabilen v1.0.11 veya üzeri modül gerekir. Yalnızca uygulama aşaması başarısız olursa günlüğü kontrol edip **Şimdi yeniden uygula** seçeneğini kullanın.

Genellikle yeniden başlatma veya ayrı ZIP kurulumu gerekmez. Manuel kurulum tercih ederseniz bağımsız `dist/galaxy-memory-diet-<version>.zip` dosyasını yalnızca root yöneticisinden kurun (recovery kurulumu desteklenmez).

## Modülü kaldırmadan önce

1. Android başladıktan sonra Galaxy Memory Diet günlüğünün altındaki **Kaldırmadan önce kalıcı ayarları geri yükle** seçeneğine dokunun. Kaldırma zaten planlandıysa root yöneticinizde iptal edip uygulamada **Yenile**’ye dokunun.
2. Önbellek sınırının ve boş süreç saklama süresinin varsayılana döndüğünü ve sonraki açılış için izlemenin etkinleştirildiğini doğrulayan mesajı bekleyin. Uygulama `device_config` ve `persist.traced.enable` değerlerini geri okuyup günlüğe yazar. Doğrulama başarısız olursa kaldırmadan önce tekrar deneyin.
3. Root yöneticinizden modülü kaldırıp cihazı yeniden başlatın. Geçici VM ve THP ayarları açılışta varsayılana döner.

Erken açılışta çalışan `uninstall.sh` yalnızca yapılandırma dosyasını ve geçiş işaretini siler. Geri yükleme adımı atlanırsa önbellek sınırı, boş süreç saklama süresi ve izleme ayarlarındaki değişiklikler kalıcı olabilir.

## Özellikler

- **ZRAM sıkıştırma algoritması seçimi ve Samsung VLU koruması** (varsayılan: `lz4`)
  - Varsayılan `lz4`, sıkıştırma oranı ile açma hızı arasında denge kurar; uygulamadan `zstd` (yüksek sıkıştırma), `lzo-rle` (standart), `lzo` veya `keep` (değiştirme) de seçilebilir.
  - Erken açılışta (`post-fs-data`), Samsung VLU bağlanmadan önce gerekirse `zram0` yeniden başlatılır. Normal modda Samsung VLU Swap (RAM Plus NAND geri yazımı) zaten etkinse çekirdek paniğini önlemek için sıfırlama atlanır ve standart VLU korunur.
- **Yalnızca RAM ZRAM modu (`ram_only_zram`, varsayılan kapalı)**
  - RAM Plus NAND geri yazımını (VLU) devre dışı bırakarak ZRAM’in yalnızca RAM kullanmasını sağlar; QPaCE donanım sıkıştırmasını koruyarak algoritmayı anında değiştirmeye olanak tanır.
  - Çalışırken yeniden oluşturma öncesinde `swapoff` için `MemAvailable > ZRAM orig + 512 MB` koşulunu denetler; yetersiz bellek veya eksik ölçümde işlemi erteler. Geçiş sonrası takas etkinliğini doğrular ve hata durumunda önceki algoritma ile boyuta dönmeyi dener (VLU yeniden bağlanmaz).
- **Çekirdek VM ince ayarı**
  - `vm.swappiness` (önerilen: `60`)
  - `vm.vfs_cache_pressure` (önerilen: `150`)
  - `vm.page-cluster = 0` (gereksiz ZRAM komşu sayfa ön okumasını kapatır)
- **THP (Transparent Huge Pages) ayarını `madvise` ile sınırlama**
  - `AnonHugePages` içindeki 2 MB’lık iç parçalanmayı azaltır.
- **Önbellekli arka plan işlem sınırı**
  - Varsayılan **Standart (Önerilen)** (`max_cached_processes=0`) seçeneği geçersiz kılmayı temizler ve yönetimi One UI’a bırakır. Manuel seçenekler: `64`, `96`, `128`, `256`.
  - Eski sürümden ilk yükseltmede yalnızca eski varsayılan `48` değeri `0`’a taşınır; manuel ayarlar korunur.
  - One UI 9 DHA kaynaklı sürekli işlem kapatma/yeniden başlatma döngülerini önlemek için sınır etkinleştiğinde `CUR_MAX_EMPTY_PROCESSES < 8` algılanırsa standart davranış geri yüklenir; dört denetimde onaylanamazsa geçersiz kılma temizlenir ve `last_apply.log` dosyasına kaydedilir.
- **Boş süreç saklama süresi** (v1.0.14)
  - **Varsayılan** (`max_empty_time_millis=0`) seçeneği `activity_manager` içindeki özel değeri siler ve süreyi One UI belirler. 30 dakika, 6 saat, 1 gün, **2 gün (önerilen)** veya 7 gün seçebilirsiniz. Kısa süreler boş süreçlerin ZRAM kullanım süresini azaltır ancak uygulamalar daha sık yeniden yüklenebilir.
  - Modül seçimi `/data/adb/galaxy_memory_diet/config.conf` dosyasına kaydeder ve açılışta yeniden uygular. Geçerli aralık `0` ile `3600000000` ms arasındadır. İki gün için `max_empty_time_millis=172800000` ayarını kullanın. Durum kartı geçerli süreyi gösterir. Örneğin One UI 9 test cihazının varsayılan süresi `41.7d`, iki gün ise `2d` olarak görünür.
- **Sürekli açık Perfetto / atrace’i durdurma**
  - Arka plandaki `traced` / `traced_probes` servislerini durdurur ve `debug.atrace.tags.enableflags` değerini 0 yapar; yaklaşık 70 MB yerleşik bellek tasarrufu ve kare başına izleme yükü azalması sağlar.
- **Slab ve ZRAM temizle** (v1.0.14)
  - Modül, dentry ve inode Slab önbelleklerini temizledikten (`drop_caches=2`) sonra desteklenen cihazlarda `/sys/block/zram0/compact` dosyasına `1` yazar. Böylece zsmalloc sayfalarını birleştirir. Takas alanındaki uygulamalar açık kalır, ZRAM kapasitesi, önbellek sınırı ve `vm.swappiness` değişmez.
  - `mm_stat` içindeki üçüncü alan (`mem_used_total`) azalırsa uygulama Slab ve ZRAM için boşaltılan belleği ayrı ayrı gösterir. S26 Ultra ile yapılan bir testte yaklaşık 500 MB boşaltıldı. Sonuç parçalanma düzeyine bağlıdır. Birleştirmeyi desteklemeyen cihazlarda yalnızca Slab temizlenir.
- **Material 3 ve Material You**
  - **Material You** anahtarı duvar kağıdına dayalı dinamik renkler ile standart mavi tema arasında anında geçiş yapar.
- **Tam ekran lisans görüntüleyici**
  - Uygulama ve açık kaynak kitaplık lisanslarını tek listede sunar; kitaplık kimliğini görmenizi ve tam metni kopyalamanızı sağlar.

## Desteklenen diller

Yönetim uygulaması arayüzü şu 10 dili destekler:

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Android 13+ uygulama bazlı dil ayarları (**Ayarlar → Uygulamalar → Galaxy Memory Diet → Dil**) üzerinden uygulama dilini ayrı olarak seçebilirsiniz.

## Yapı ve uyumluluk

- **Uyumluluk** — KernelSU, APatch veya Magisk ile Samsung Galaxy / One UI (Android 17 / API 37 veya üzeri, `minSdk 37` / `targetSdk 37`)
- `module/` — Üç platform için ortak modül (`module.prop`, `customize.sh`, `common.sh`, `zram.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`)
- `app/` — Kotlin ile yazılmış Material 3 yönetim uygulaması (`net.ryuya_dev.galaxymemorydiet`)
  - Sürüm APK’sı R8 kod ve kaynak küçültme ile desteklenen 10 dil kaynağını koruyarak hafif tutulur.
- `scripts/build-zip.py` — Sürüm APK’sı ve `output-metadata.json` gerektirir; sürüm bilgilerini ve yerleşik/bağımsız ZIP bayt eşitliğini doğrulayarak APK, ZIP ve sağlama toplamlarını `dist/` klasörüne yazar.

## Derleme

Android SDK 37.2, Build Tools 37.0.0, JDK 17+ ve `PATH` üzerinde `python3` (APK derlemesi sırasında yerleşik ZIP oluşturmak için) gereklidir.

```bash
./gradlew --no-daemon -Dkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
python3 scripts/build-zip.py
```

**Çıktılar**

- `dist/galaxy-memory-diet-<version>.zip` (KernelSU, APatch veya Magisk ile isteğe bağlı manuel kurulum)
- `dist/galaxy-memory-diet-<version>-release.apk` (yerleşik modül ZIP’li yönetim uygulaması)
- `dist/SHA256SUMS.txt`

## Lisans ve bağlantılar

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-memory-diet/issues)

## Geliştirmeye destek olun

Bu projeyi yararlı bulduysanız çalışmalarıma [GitHub Sponsors](https://github.com/sponsors/ryuya0124) üzerinden destek olabilirsiniz.

[![Geliştirmeye destek olun](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
