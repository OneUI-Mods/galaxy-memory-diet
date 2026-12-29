#!/bin/sh
# 実機のパスを書き換えた一時コピーだけを実行する。ホストのスワップや設定には触れない。
set -eu
cd "$(dirname "$0")/.."
for script in module/*.sh; do sh -n "$script"; done
sandbox=$(mktemp -d "${TMPDIR:-/tmp}/memory-diet.XXXXXXXX")
trap 'rm -rf "$sandbox"' 0
export sandbox
module="$sandbox/data/adb/modules/galaxy_memory_diet"
update="$sandbox/data/adb/modules_update/galaxy_memory_diet"
config_dir="$sandbox/data/adb/galaxy_memory_diet"
config="$config_dir/config.conf"
lock="$config_dir/.apply.lock"
zram="$sandbox/sys/block/zram0"
log="$module/last_apply.log"
mkdir -p "$module" "$update" "$config_dir" "$zram" "$sandbox/proc" "$sandbox/bin"
for script in module/*.sh; do
    # sysfs の書き込み失敗を模擬する。書き戻し先だけは復旧時も失敗させる。
    sed -e "s|/data/adb/|$sandbox/data/adb/|g" \
        -e "s|/sys/block/|$sandbox/sys/block/|g" -e "s|/sys/kernel/|$sandbox/sys/kernel/|g" \
        -e "s|^ZRAM_DEVICE=/dev/|ZRAM_DEVICE=$sandbox/dev/|" \
        -e "s|/system/bin/|$sandbox/bin/|g" -e "s|/proc/|$sandbox/proc/|g" \
        -e '/^        echo 1 > "\$ZRAM_DIR\/compact"/a\
        if [ -f "$sandbox/after_stat" ]; then mv "$sandbox/after_stat" "$ZRAM_DIR/mm_stat"; fi
' \
        -e '/^write_zram() {/a\
    if [ "$1" = "$failure" ] && { [ "$1" = backing_dev ] || [ ! -f "$sandbox/failed" ]; }; then touch "$sandbox/failed"; set -- "missing/$1" "$2"; fi
' "$script" > "$module/${script##*/}"
done
cp "$module"/*.sh "$update/"
cat > "$sandbox/bin/mock" <<'MOCK'
#!/bin/sh
name=${0##*/}
echo "$name $*" >> "$sandbox/calls"
case "$name" in
    swapoff|mkswap|swapon)
        if [ "$failure" = "$name" ] && [ ! -f "$sandbox/failed" ]; then
            touch "$sandbox/failed"
            exit 1
        fi
        if [ "$name" = swapoff ]; then
            if [ "$failure" != still_active ]; then : > "$sandbox/proc/swaps"; fi
        elif [ "$name" = swapon ]; then
            if [ "$failure" = permanent ]; then exit 1; fi
            if [ "$failure" = priority ] && [ "$1" = "-p" ]; then exit 1; fi
            if [ "$failure" = inactive ] && [ ! -f "$sandbox/failed" ]; then
                touch "$sandbox/failed"
                exit 0
            fi
            echo '/dev/block/zram0 partition 9999 0 32758' > "$sandbox/proc/swaps"
        fi ;;
    getprop)
        case "$1" in
            sys.boot_completed) echo "$boot_complete" ;;
            persist.traced.enable) cat "$sandbox/property" ;;
        esac ;;
    setprop)
        if [ "$failure" != property ]; then echo "$2" > "$sandbox/property"; fi ;;
    device_config)
        case "$3" in
            max_cached_processes) setting="$sandbox/cache" ;;
            max_empty_time_millis) setting="$sandbox/empty_time" ;;
            *) exit 1 ;;
        esac
        case "$1" in
            get) cat "$setting" ;;
            delete)
                if [ "$failure" = delete ] || { [ "$failure" = empty_delete ] && [ "$3" = max_empty_time_millis ]; }; then
                    exit 0
                fi
                echo null > "$setting" ;;
            put)
                if [ "$failure" = empty_put ] && [ "$3" = max_empty_time_millis ]; then exit 1; fi
                echo "$4" > "$setting" ;;
        esac ;;
    dumpsys)
        if [ "$failure" = stale ] || [ ! -f "$sandbox/sampled" ]; then
            touch "$sandbox/sampled"
            echo 'CUR_MAX_CACHED_PROCESSES=1026'
            echo 'CUR_MAX_EMPTY_PROCESSES=512'
        else
            echo 'CUR_MAX_CACHED_PROCESSES=64'
            echo "CUR_MAX_EMPTY_PROCESSES=$empty_limit"
        fi ;;
esac
MOCK
chmod +x "$sandbox/bin/mock"
for name in swapoff swapon mkswap device_config dumpsys setprop getprop start stop sysctl sleep; do
    ln -s mock "$sandbox/bin/$name"
done
# service.sh から呼ばれた子シェルにも固有の /proc エントリを用意する。
test_shell=$(command -v sh)
export test_shell
cat > "$sandbox/bin/sh" <<'SHELL'
#!/bin/sh
mkdir -p "$sandbox/proc/$$"
cp "$sandbox/stat" "$sandbox/proc/$$/stat"
exec "$test_shell" "$@"
SHELL
chmod +x "$sandbox/bin/sh"
PATH="$sandbox/bin:$PATH"
export PATH failure empty_limit boot_complete
reset_mock() {
    failure=
    boot_complete=1
    empty_limit=32
    rm -f "$sandbox/failed" "$sandbox/sampled" "$log" "$module/early_zram.log"
    : > "$sandbox/calls"
    echo null > "$sandbox/cache"
    echo null > "$sandbox/empty_time"
    echo 0 > "$sandbox/property"
    echo '[lz4] lzo-rle zstd' > "$zram/comp_algorithm"
    echo 12884901888 > "$zram/disksize"
    echo '4294967296 1000 2000 0 0' > "$zram/mm_stat"
    echo 0 > "$zram/vlu_init"
    echo none > "$zram/backing_dev"
    echo 'MemAvailable: 8000000 kB' > "$sandbox/proc/meminfo"
    echo '/dev/block/zram0 partition 9999 0 32758' > "$sandbox/proc/swaps"
    printf 'zram_algo=zstd' > "$config"
}

# macOS にもテスト用のプロセス開始時刻を用意する。
write_stat() {
    mkdir -p "$sandbox/proc/$1"
    printf '%s (test ) shell) S 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 %s 20\n' "$1" "$2" > "$sandbox/proc/$1/stat"
}
run_module() {
    sh "$@" > "$sandbox/output" 2> "$sandbox/errors"
}
write_stat "$$" 9000
cp "$sandbox/proc/$$/stat" "$sandbox/stat"
fail() {
    echo "失敗: $*" >&2
    cat "$sandbox/output" "$sandbox/errors" "$log" "$module/early_zram.log" >&2 2>/dev/null || :
    exit 1
}
contains() { grep -Fq "$2" "$1" || fail "$1 に $2 がありません"; }
no_swapoff() { if grep -q '^swapoff ' "$sandbox/calls"; then fail "予期しない swapoff"; fi; }
expect_failure() { if run_module "$@"; then fail "失敗扱いになりませんでした: $* ($failure)"; fi; }

reset_mock
printf ' zram_algo = lzo-rle # コメント\r\nvm_swappiness=0080\r\nvm_vfs_cache_pressure=201\nvm_page_cluster_zero=0\nthp_madvise=0\nmax_cached_processes = 64\ndisable_bg_tracing=0\n\tram_only_zram = 1' > "$config"
(
    . "$module/common.sh"
    PATH=/missing
    read_config
    [ "$zram_algo $vm_swappiness $vm_vfs_cache_pressure $vm_page_cluster_zero $thp_madvise $max_cached_processes $disable_bg_tracing $ram_only_zram" = "lzo-rle 80 150 0 0 64 0 1" ]
) || fail "組み込み設定パーサ"
echo "設定パーサと改行なしの最終行を確認"

(
    . "$module/common.sh"
    PATH=/missing
    for value in 0 1 172800000 2147483648 3599999999 3600000000; do
        printf ' max_empty_time_millis = 000%s # test' "$value" > "$CONF_FILE"
        read_config
        [ "$max_empty_time_millis" = "$value" ] || exit 1
    done
    for value in '' +1 -1 1.5 18x '1 2' '12=' 3600000001 4294967296 10000000000 99999999999999999999; do
        printf 'max_empty_time_millis=%s' "$value" > "$CONF_FILE"
        read_config
        [ "$max_empty_time_millis" = 0 ] || exit 1
    done
) || fail "空プロセス保持時間の境界値"

reset_mock
mkdir -p "$sandbox/proc/sys/vm"
echo 'Slab: 4096 kB' >> "$sandbox/proc/meminfo"
echo '777 888 5368709120' > "$zram/mm_stat"
echo '777 888 4844421120' > "$sandbox/after_stat"
touch "$zram/compact"
run_module "$module/apply.sh" drop-slab || fail "Slab・ZRAM 回収"
contains "$sandbox/proc/sys/vm/drop_caches" 2
contains "$zram/compact" 1
contains "$sandbox/output" 'SLAB_AFTER_KB=4096'
contains "$sandbox/output" 'AVAIL_BEFORE_KB=8000000'
contains "$sandbox/output" 'ZRAM_BEFORE_KB=5242880'
contains "$sandbox/output" 'ZRAM_AFTER_KB=4730880'
contains "$sandbox/output" 'ZRAM_FREED_KB=512000'
echo '777 888 2048' > "$zram/mm_stat"
echo '777 888 1025' > "$sandbox/after_stat"
run_module "$module/apply.sh" drop-slab || fail "ZRAM のバイト差"
contains "$sandbox/output" 'ZRAM_FREED_KB=0'
echo '777 888 0' > "$sandbox/after_stat"
run_module "$module/apply.sh" drop-slab || fail "ZRAM 使用量がゼロに減少"
contains "$sandbox/output" 'ZRAM_FREED_KB=1'
echo '777 888 5368709120' > "$sandbox/after_stat"
run_module "$module/apply.sh" drop-slab || fail "ZRAM 使用量増加"
contains "$sandbox/output" 'ZRAM_FREED_KB=0'
echo '777 888 unreadable' > "$sandbox/after_stat"
run_module "$module/apply.sh" drop-slab || fail "ZRAM 回収後の計測失敗"
contains "$sandbox/output" 'ZRAM_AFTER_KB=0'
contains "$sandbox/output" 'ZRAM_FREED_KB=0'
rm "$zram/compact"
mkdir "$zram/compact"
run_module "$module/apply.sh" drop-slab || fail "compact 書き込み不可"
rmdir "$zram/compact"
mv "$zram" "$sandbox/no_zram"
run_module "$module/apply.sh" drop-slab || fail "ZRAM 非搭載"
mv "$sandbox/no_zram" "$zram"
contains "$sandbox/output" 'ZRAM_BEFORE_KB=0'
contains "$sandbox/output" 'ZRAM_FREED_KB=0'
[ ! -s "$sandbox/calls" ] || fail "回収時に他の設定を変更"
echo "Slab・ZRAM の回収量と ZRAM 非搭載時の動作を確認"

reset_mock
printf 'zram_algo=keep\nmax_empty_time_millis=0172800000' | run_module "$module/apply.sh" test save || fail "保持時間の保存"
contains "$sandbox/empty_time" 172800000
contains "$log" 'max_empty_time_millis: 172800000'
contains "$sandbox/output" 'EMPTY_TIME_RESULT=APPLIED'
echo null > "$sandbox/empty_time"
run_module "$module/service.sh" || fail "保持時間の起動時再適用"
contains "$sandbox/empty_time" 172800000
failure=empty_delete
expect_failure "$module/apply.sh" restore-stock
contains "$sandbox/output" 'EMPTY_TIME_RESULT=FAILED'
contains "$log" 'max_empty_time_millis: failed'
contains "$config" 'max_empty_time_millis=0'
failure=
run_module "$module/apply.sh" restore-stock || fail "保持時間の復元"
contains "$sandbox/empty_time" null
contains "$log" 'max_empty_time_millis: stock'
printf 'zram_algo=keep\nmax_empty_time_millis=3600000000' > "$config"
failure=empty_put
: > "$sandbox/calls"
expect_failure "$module/apply.sh"
[ "$(grep -c '^device_config put activity_manager max_empty_time_millis 3600000000$' "$sandbox/calls")" = 5 ] || fail "保持時間の試行回数"
contains "$sandbox/output" 'EMPTY_TIME_RESULT=FAILED'
contains "$sandbox/output" 'CACHE_RESULT=APPLIED'
failure=
rm "$config"
echo 3600000000 > "$sandbox/empty_time"
run_module "$module/apply.sh" restore-stock || fail "設定ファイルなしの復元"
contains "$config" 'max_empty_time_millis=0'
contains "$sandbox/empty_time" null
no_swapoff
echo "保持時間の保存・再試行・削除後の読み戻しを確認"

for script in apply.sh post-fs-data.sh; do
    result_log="$module/early_zram.log"
    if [ "$script" = apply.sh ]; then result_log="$sandbox/output"; fi
    for phase in reset comp_algorithm disksize mkswap swapon inactive priority; do
        reset_mock
        failure=$phase
        expect_failure "$module/$script"
        contains "$result_log" 'ZRAM_RESULT=FAILED'
        contains "$sandbox/proc/swaps" '/dev/block/zram0'
        contains "$zram/comp_algorithm" lz4
        contains "$zram/disksize" 12884901888
        if [ "$script" = apply.sh ]; then contains "$log" 'recovered'; else contains "$result_log" 'recovered'; fi
    done
    reset_mock
    echo /dev/block/sda1 > "$zram/backing_dev"
    failure=backing_dev
    expect_failure "$module/$script"
    contains "$result_log" 'ZRAM_RESULT=FAILED'
    contains "$sandbox/proc/swaps" '/dev/block/zram0'
    contains "$zram/comp_algorithm" lz4
    reset_mock
    failure=permanent
    expect_failure "$module/$script"
    contains "$result_log" 'ZRAM_RESULT=FAILED'
    reset_mock
    for failure in swapoff still_active; do
        expect_failure "$module/$script"
        contains "$result_log" 'ZRAM_RESULT=FAILED'
        contains "$zram/comp_algorithm" '[lz4]'
    done
    reset_mock
    printf 'zram_algo=lzo' > "$config"
    run_module "$module/$script" || fail "$script 非対応"
    contains "$result_log" 'ZRAM_RESULT=UNSUPPORTED'
    no_swapoff
    echo '[lz4] lzo-rle lzo' > "$zram/comp_algorithm"
    run_module "$module/$script" || fail "$script lzo"
    contains "$result_log" 'ZRAM_RESULT=APPLIED'
    [ "$(cat "$zram/comp_algorithm")" = lzo ] || fail "$script lzo 完全一致"
    reset_mock
    echo 1 > "$zram/vlu_init"
    run_module "$module/$script" || fail "$script VLU"
    contains "$result_log" 'ZRAM_RESULT=DEFERRED'
    no_swapoff
    printf 'zram_algo=zstd\nram_only_zram=1' > "$config"
    run_module "$module/$script" || fail "$script RAM 専用"
    contains "$result_log" 'ZRAM_RESULT=APPLIED'
    echo "$script の再構築、復旧、稼働確認、方式の完全一致、VLU 保護を確認"
done

reset_mock
echo 0 > "$zram/disksize"
echo 0 > "$zram/initstate"
run_module "$module/post-fs-data.sh" || fail "未初期化時の予約"
contains "$module/early_zram.log" 'pre-set [zstd]'
no_swapoff
reset_mock
echo '0 0 0 0 0' > "$zram/mm_stat"
run_module "$module/apply.sh" || fail "計測済みの使用量ゼロ"
contains "$sandbox/output" 'ZRAM_RESULT=APPLIED'

for invalid in empty missing malformed truncated overflow size zero available low; do
    reset_mock
    case "$invalid" in
        empty) : > "$zram/mm_stat" ;;
        missing) rm "$zram/mm_stat" ;;
        truncated) echo 0 > "$zram/mm_stat" ;;
        malformed) echo '-1 2 3' > "$zram/mm_stat" ;;
        overflow) echo '99999999999999999999 2 3' > "$zram/mm_stat" ;;
        size) echo 'a123' > "$zram/disksize" ;;
        zero) echo '0' > "$zram/disksize" ;;
        available) echo 'MemAvailable: unknown kB' > "$sandbox/proc/meminfo" ;;
        low) echo 'MemAvailable: 4718592 kB' > "$sandbox/proc/meminfo" ;;
    esac
    run_module "$module/apply.sh" || fail "$invalid"
    contains "$sandbox/output" 'ZRAM_RESULT=DEFERRED'
    no_swapoff
done
echo "計測不能・空きメモリ不足時の延期を確認"

reset_mock
printf 'zram_algo=keep\nmax_cached_processes=64' > "$config"
run_module "$module/apply.sh" || fail "DHA 再取得"
contains "$log" '64 (empty=32)'
[ "$(grep -c '^dumpsys ' "$sandbox/calls")" = 2 ] || fail "再取得回数"
empty_limit=0
run_module "$module/apply.sh" || fail "DHA 安全判定"
contains "$sandbox/output" 'CACHE_RESULT=REVERTED'
failure=stale
expect_failure "$module/apply.sh"
contains "$sandbox/output" 'CACHE_RESULT=FAILED'
contains "$sandbox/cache" null
echo "DHA の遅延反映・危険値・未反映時の復帰を確認"

reset_mock
mkdir -p "$lock/owner-$$-9000"
expect_failure "$update/apply.sh"
expect_failure "$module/uninstall.sh"
[ -d "$lock/owner-$$-9000" ] && [ -f "$config" ] || fail "既存ロックを破壊"
no_swapoff
rm "$sandbox/proc/$$/stat"
expect_failure "$module/apply.sh"
[ -d "$lock/owner-$$-9000" ] || fail "所有者の開始時刻を確認できないロックを破壊"
write_stat "$$" 9001
run_module "$module/apply.sh" || fail "PID 再利用"
[ ! -d "$lock" ] || fail "解放漏れ"
mkdir -p "$lock/owner-99999999-999"
run_module "$update/apply.sh" || fail "終了済みの所有者"
(
    . "$module/common.sh"
    acquire_lock 0 || exit 1
    mv "$lock" "$config_dir/previous"
    mkdir -p "$lock/owner-123-456"
)
[ -d "$lock/owner-123-456" ] || fail "終了処理で別所有者のロックを破壊"
rmdir "$lock/owner-123-456" "$lock"
echo "通常版と更新版の共有ロック、回収、解放時の所有者照合を確認"

reset_mock
for path in "$update" "$module"; do
    touch "$path/remove"
    expect_failure "$module/apply.sh"
    expect_failure "$module/post-fs-data.sh"
    no_swapoff
    rm "$path/remove"
done
boot_complete=0
run_module "$module/service.sh" || fail "起動タイムアウト"
contains "$log" 'apply deferred'
no_swapoff
boot_complete=1
run_module "$module/service.sh" || fail "起動完了時の適用"
contains "$log" 'apply (boot)'
printf 'zram_algo=keep\nmax_cached_processes=64' | run_module "$module/apply.sh" test save || fail "設定保存"
contains "$sandbox/output" 'ZRAM_RESULT=UNCHANGED'
failure=delete
expect_failure "$module/apply.sh" restore-stock
echo 0 > "$sandbox/property"
failure=property
expect_failure "$module/apply.sh" restore-stock
failure=
run_module "$module/apply.sh" restore-stock || fail "削除前の復元"
contains "$log" 'restore-stock: exit=0'
contains "$config" 'disable_bg_tracing=0'
contains "$config" 'max_cached_processes=0'
contains "$config" 'max_empty_time_millis=0'
: > "$sandbox/calls"
run_module "$module/uninstall.sh" || fail "削除"
[ ! -e "$config" ] && [ ! -s "$sandbox/calls" ] || fail "削除時のサービス呼び出し"
echo "削除予約、起動待ち、永続設定の復元と削除を確認"
