# Galaxy Memory Diet

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/galaxy-memory-diet/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/galaxy-memory-diet/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/galaxy-memory-diet?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest)

[日本語](../README.md) · [English](../README.en.md) · **한국어** · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Samsung Galaxy / One UI(Android 17 / API 37 이상) 환경에서 **기능을 줄이지 않고 RAM 사용량을 낮추며 스왑 응답성을 유지**하는 모듈과 Material 3 관리 앱입니다. KernelSU, APatch, Magisk를 지원합니다.

## 설치 및 업데이트

안정 버전은 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 또는 [GitHub Releases](https://github.com/OneUI-Mods/galaxy-memory-diet/releases/latest)에서 설치·업데이트할 수 있습니다.

관리 앱 APK에는 동일 버전의 모듈 ZIP이 내장되어 있습니다. APK를 설치하고 Root 권한을 허용한 뒤 상태 카드의 **내장 모듈 설치**를 탭하세요. 앱이 KernelSU(`ksud`), APatch(`apd`), Magisk(`magisk`) 설치기를 자동 감지해 모듈을 설치하고 재부팅을 기다리지 않고 설정을 즉시 적용합니다.

앱 실행 시 활성화된 모듈이 내장 버전보다 오래되었으면 자동으로 업데이트합니다. 삭제가 예약된 상태에서는 업데이트와 수동 적용이 중단됩니다. 업데이트에 실패하면 **모듈 업데이트**로 재시도할 수 있습니다. 설정 변경과 복원에는 적용 결과를 검증할 수 있는 v1.0.11 이상 모듈이 필요합니다. 설치 후 설정 적용만 실패했다면 로그를 확인하고 **지금 다시 적용**을 누르세요.

일반적으로는 재부팅이나 별도 ZIP 수동 설치가 필요 없습니다. 수동으로 설치하려면 단일 `dist/galaxy-memory-diet-<version>.zip`을 Root 관리 앱에서 설치하세요. 리커버리 설치는 지원하지 않습니다.

## 모듈을 삭제하기 전에

1. 기기 부팅 후 Galaxy Memory Diet 적용 로그 아래의 **제거 전 영구 설정 복원**을 누르세요. 이미 삭제가 예약되어 있다면 Root 관리 앱에서 예약을 취소한 뒤 Galaxy Memory Diet에서 **새로고침**을 누릅니다.
2. 캐시 상한 및 빈 프로세스 유지 시간 덮어쓰기 해제와 다음 부팅 시 트레이스 활성화 확인 메시지를 기다립니다. 앱은 `device_config`와 `persist.traced.enable`을 다시 읽어 적용 로그에 기록합니다. 복원에 실패하면 로그를 확인하고 삭제 전에 재시도하세요.
3. Root 관리 앱에서 모듈을 삭제하고 재부팅합니다. VM·THP 등의 임시 설정은 재부팅 시 기본값으로 초기화됩니다.

부팅 초기에 실행되는 `uninstall.sh`는 설정 파일과 마이그레이션 기록만 삭제합니다. 복원 단계를 생략하면 캐시 상한, 빈 프로세스 유지 시간 및 트레이스 영구 설정이 남을 수 있습니다.

## 주요 기능

- **ZRAM 압축 알고리즘 전환 및 Samsung VLU 보호**(기본값: `lz4`)
  - 기본 `lz4`는 압축률과 해제 속도의 균형을 중시합니다. 앱에서 `zstd`(고압축), `lzo-rle`(순정), `lzo`, `keep`(변경 안 함)을 선택할 수 있습니다.
  - 부팅 초기(`post-fs-data`)에 Samsung VLU가 연결되기 전 필요에 따라 `zram0`를 재초기화해 선택한 압축 방식을 적용합니다. 일반 모드에서 Samsung VLU Swap(RAM Plus NAND 쓰기백)이 이미 동작 중이라면 커널 패닉 방지를 위해 재초기화를 건너뛰고 순정 VLU를 유지합니다.
- **RAM 전용 ZRAM 모드(`ram_only_zram`, 기본 꺼짐)**
  - RAM Plus NAND 쓰기백(VLU)을 비활성화해 ZRAM이 RAM만 사용하도록 합니다. QPaCE 하드웨어 압축을 유지한 채 ZRAM 압축 알고리즘을 즉시 전환할 수 있습니다.
  - 실행 중 재구성 시 `swapoff` 전에 `MemAvailable`이 `ZRAM orig + 512 MB`를 초과하는지 확인하며, 여유 메모리 부족이나 측정값 누락 시 재구성을 연기합니다. 전환 후 스왑 동작을 검증하고 실패 시 이전 방식과 용량으로 복구를 시도합니다(VLU 재연결 없음). 복구에 성공해도 전환 실패로 기록합니다.
- **커널 VM 튜닝**
  - `vm.swappiness`(권장: `60`)
  - `vm.vfs_cache_pressure`(권장: `150`)
  - `vm.page-cluster = 0`(불필요한 ZRAM 인접 페이지 미리 읽기 비활성화)
- **THP(Transparent Huge Pages)를 `madvise`로 제한**
  - `AnonHugePages`의 2 MB 단위 내부 단편화를 억제합니다.
- **백그라운드 캐시 프로세스 상한 조정**
  - 기본값은 **순정(권장)**(`max_cached_processes=0`)으로, 덮어쓰기를 해제해 One UI 자동 관리에 맡깁니다. 수동으로 `64`, `96`, `128`, `256`을 선택할 수 있습니다.
  - 구버전에서의 첫 업데이트 시 저장 값이 예전 기본값 `48`이면 `0`으로 마이그레이션하고, 이후 업데이트에서는 수동 설정을 유지합니다.
  - One UI 9 DHA로 인한 프로세스 종료·재시작 반복을 막기 위해 반영 후 `CUR_MAX_EMPTY_PROCESSES < 8`이 감지되면 순정으로 복원합니다. 4회 확인에서도 반영이 확인되지 않으면 덮어쓰기 해제를 시도하고 `last_apply.log`에 실패로 기록합니다.
- **빈 프로세스 유지 시간** (v1.0.14)
  - 기본값(`max_empty_time_millis=0`)은 `activity_manager` 재정의를 삭제하고 One UI에 맡깁니다. 30분, 6시간, 1일, **2일(권장)**, 7일 중 선택할 수 있습니다. 시간을 줄이면 빈 프로세스가 ZRAM을 점유하는 시간이 짧아지지만 앱이 더 자주 다시 로드될 수 있습니다.
  - 선택한 값은 `/data/adb/galaxy_memory_diet/config.conf`에 저장되며 부팅 시 다시 적용됩니다. 허용 범위는 `0`~`3600000000` ms이고 2일은 `max_empty_time_millis=172800000`입니다. 상태 카드에는 현재 값이 표시됩니다. One UI 9에서 확인된 기본값은 `41.7d`, 2일은 `2d`로 표시됩니다.
- **상시 Perfetto / atrace 중지**
  - 백그라운드 `traced` / `traced_probes`를 중지하고 `debug.atrace.tags.enableflags`를 0으로 설정해 상주 메모리를 약 70 MB 절약하고 프레임당 추적 부하를 줄입니다.
- **Slab 및 ZRAM 회수** (v1.0.14)
  - dentry/inode Slab 회수(`drop_caches=2`) 후 지원 기기에서는 `/sys/block/zram0/compact`에 `1`을 써서 zsmalloc 단편화를 해소합니다. 스왑된 앱을 종료하거나 ZRAM 용량, 캐시 상한, `vm.swappiness`를 변경하지 않습니다.
  - `mm_stat`의 세 번째 필드(`mem_used_total`)가 감소하면 Slab과 ZRAM 회수량을 각각 표시합니다. S26 Ultra에서 약 500 MB를 회수한 사례가 있으며 실제 회수량은 단편화 상태에 따라 달라집니다. 미지원 기기에서는 Slab만 회수합니다.
- **Material 3 및 Material You**
  - 앱 내 **Material You** 스위치로 배경화면 기반 Dynamic Color(켜짐)와 기본 블루 테마(꺼짐)를 즉시 전환할 수 있습니다.
- **전체 화면 라이선스 화면**
  - 앱 본체와 오픈소스 라이브러리의 이름·라이선스를 한 목록에 표시하며, 상세 화면에서 라이브러리 ID 확인과 전문 복사가 가능합니다.

## 지원 언어

관리 앱 UI는 다음 10개 언어를 지원합니다.

- 日本語 / English / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Android 13 이상 OS의 앱별 언어 설정(**설정 → 애플리케이션 → Galaxy Memory Diet → 언어**)에서 앱 단위로 언어를 전환할 수 있습니다.

## 구성 및 지원 환경

- **지원 환경** — Samsung Galaxy / One UI(Android 17 / API 37 이상, `minSdk 37` / `targetSdk 37`) + KernelSU / APatch / Magisk
- `module/` — 3개 플랫폼 공통 모듈(`module.prop`, `customize.sh`, `common.sh`, `zram.sh`, `post-fs-data.sh`, `service.sh`, `action.sh`, `apply.sh`, `uninstall.sh`)
- `app/` — Kotlin 기반 Material 3 관리 앱(`net.ryuya_dev.galaxymemorydiet`)
  - 릴리스 APK는 R8 코드·리소스 축소와 더불어 지원되는 10개 언어 로캘만 포함해 경량화했습니다.
- `scripts/build-zip.py` — 릴리스 APK와 `output-metadata.json`이 필요하며, 버전명·코드와 내장 ZIP 바이트 일치를 검증한 뒤 APK, ZIP, 체크섬을 `dist/`에 출력합니다.

## 빌드

Android SDK 37.2, Build Tools 37.0.0, JDK 17 이상 및 `PATH`에 `python3`(APK 빌드 시 내장 ZIP 생성용)가 필요합니다.

```bash
./gradlew --no-daemon -Dkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
python3 scripts/build-zip.py
```

**생성물**

- `dist/galaxy-memory-diet-<version>.zip`(KernelSU / APatch / Magisk에서 수동 설치 시)
- `dist/galaxy-memory-diet-<version>-release.apk`(모듈 ZIP 내장 관리 앱)
- `dist/SHA256SUMS.txt`

## 라이선스 및 관련 링크

[MIT License](../LICENSE) · [OneUI Mods](https://github.com/OneUI-Mods) · [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) · [Issues](https://github.com/OneUI-Mods/galaxy-memory-diet/issues)

## 개발 후원하기

이 프로젝트가 도움이 되었다면 [GitHub Sponsors](https://github.com/sponsors/ryuya0124)를 통해 개발을 후원해 주세요.

[![개발 후원하기](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
