#!/system/bin/sh
# Galaxy Memory Diet の設定読み込み・安全適用・Slab 回収スクリプト
MODDIR=${0%/*}
CONF_DIR="/data/adb/galaxy_memory_diet"
CONF_FILE="$CONF_DIR/config.conf"
LOG_FILE="$MODDIR/last_apply.log"
LOCK_DIR="$MODDIR/.apply.lock"
REASON="${1:-manual}"

# 既定値（速度とメモリ削減のバランスを最優先した推奨プロファイル）
zram_algo="lz4"
vm_swappiness="60"
vm_vfs_cache_pressure="150"
vm_page_cluster_zero="1"
thp_madvise="1"
max_cached_processes="0"
disable_bg_tracing="1"
ram_only_zram="0"

# Slab（dentry/inode）のみを安全に解放する単独モード
if [ "$REASON" = "drop-slab" ]; then
    before_kb=$(awk '/^Slab:/{print $2}' /proc/meminfo 2>/dev/null)
    before_avail=$(awk '/^MemAvailable:/{print $2}' /proc/meminfo 2>/dev/null)
    echo 2 > /proc/sys/vm/drop_caches 2>/dev/null || exit 1
    after_kb=$(awk '/^Slab:/{print $2}' /proc/meminfo 2>/dev/null)
    after_avail=$(awk '/^MemAvailable:/{print $2}' /proc/meminfo 2>/dev/null)
    freed_slab=$(( ${before_kb:-0} - ${after_kb:-0} ))
    echo "SLAB_BEFORE_KB=${before_kb:-0}"
    echo "SLAB_AFTER_KB=${after_kb:-0}"
    echo "SLAB_FREED_KB=${freed_slab}"
    echo "AVAIL_BEFORE_KB=${before_avail:-0}"
    echo "AVAIL_AFTER_KB=${after_avail:-0}"
    exit 0
fi

# 同時実行による ZRAM 再初期化の競合を防ぐ簡易ロック
i=0
while ! mkdir "$LOCK_DIR" 2>/dev/null; do
    i=$((i + 1))
    if [ "$i" -ge 30 ]; then
        rm -rf "$LOCK_DIR"
        mkdir "$LOCK_DIR" 2>/dev/null || exit 1
        break
    fi
    sleep 1
done
trap 'rm -rf "$LOCK_DIR"' EXIT
# シグナル受信時はロック解放後に処理を続けない。
trap 'rm -rf "$LOCK_DIR"; exit 143' INT TERM

# 設定ファイルを読み込み、安全な値のみ受け入れる
if [ -f "$CONF_FILE" ]; then
    while IFS='=' read -r raw_k raw_v; do
        k=$(echo "$raw_k" | tr -d ' \t\r')
        v=$(echo "$raw_v" | sed 's/#.*//' | tr -d ' \t\r')
        [ -z "$k" ] && continue
        case "$k" in
            zram_algo)
                case "$v" in
                    lz4|zstd|lzo-rle|lzo|keep) zram_algo="$v" ;;
                esac
                ;;
            vm_swappiness)
                case "$v" in
                    ''|*[!0-9]*) ;;
                    *) [ "$v" -ge 0 ] && [ "$v" -le 130 ] && vm_swappiness="$v" ;;
                esac
                ;;
            vm_vfs_cache_pressure)
                case "$v" in
                    ''|*[!0-9]*) ;;
                    *) [ "$v" -ge 0 ] && [ "$v" -le 200 ] && vm_vfs_cache_pressure="$v" ;;
                esac
                ;;
            vm_page_cluster_zero)
                [ "$v" = "0" ] || [ "$v" = "1" ] && vm_page_cluster_zero="$v"
                ;;
            thp_madvise)
                [ "$v" = "0" ] || [ "$v" = "1" ] && thp_madvise="$v"
                ;;
            max_cached_processes)
                case "$v" in
                    ''|*[!0-9]*) ;;
                    *) [ "$v" -ge 0 ] && [ "$v" -le 1026 ] && max_cached_processes="$v" ;;
                esac
                ;;
            disable_bg_tracing)
                [ "$v" = "0" ] || [ "$v" = "1" ] && disable_bg_tracing="$v"
                ;;
            ram_only_zram)
                [ "$v" = "0" ] || [ "$v" = "1" ] && ram_only_zram="$v"
                ;;
        esac
    done < "$CONF_FILE"
fi

# 起動直後の Binder 準備待ち。標準への復帰と安全ガードでも同じ回数だけ再試行する。
set_cached_limit() {
    for dc_try in 1 2 3 4 5; do
        [ "$dc_try" -eq 1 ] || sleep 2
        if [ "$1" -gt 0 ]; then
            device_config put activity_manager max_cached_processes "$1" >/dev/null 2>&1 && return 0
        elif device_config delete activity_manager max_cached_processes >/dev/null 2>&1; then
            return 0
        elif dc_value=$(device_config get activity_manager max_cached_processes 2>/dev/null) &&
            [ "$dc_value" = "null" ]; then
            # 未設定のキーを削除すると失敗扱いになる端末にも対応する。
            return 0
        fi
    done
    return 1
}

apply_cached_limit() {
    if ! set_cached_limit "$max_cached_processes"; then
        echo "max_cached_processes: failed to apply (requested=$max_cached_processes)"
        return 1
    fi

    # 同じ時点の上限を取得し、取得不能と実測値 0 を区別する。
    limits=$(dumpsys activity settings 2>/dev/null | awk -F '[[:space:]]*=[[:space:]]*' '
        NF == 2 && $2 ~ /^-?[0-9]+[[:space:]]*$/ {
            if ($1 ~ /^[[:space:]]*CUR_MAX_CACHED_PROCESSES$/) cached = $2 + 0
            if ($1 ~ /^[[:space:]]*CUR_MAX_EMPTY_PROCESSES$/) empty = $2 + 0
        }
        END { print cached ":" empty }
    ')
    cur=${limits%:*}
    empty=${limits#*:}
    if [ "$max_cached_processes" -eq 0 ]; then
        applied=stock
    elif [ -n "$empty" ] && [ "$empty" -lt 8 ]; then
        # One UI 9 の初期 DHA で空プロセスの終了と再起動が繰り返されるのを防ぐ。
        cause="requested=$max_cached_processes caused CUR_MAX_EMPTY_PROCESSES=$empty < 8"
        if set_cached_limit 0; then
            echo "max_cached_processes: auto-reverted to stock ($cause)"
        else
            echo "max_cached_processes: failed to revert to stock ($cause)"
            return 1
        fi
        return 0
    else
        applied=$max_cached_processes
    fi
    echo "max_cached_processes: $applied (cur=${cur:-?} empty=${empty:-?})"
}

{
    echo "=== $(date '+%Y-%m-%d %H:%M:%S') apply ($REASON) ==="
    echo "config: zram=$zram_algo swap=$vm_swappiness vfs=$vm_vfs_cache_pressure pc0=$vm_page_cluster_zero thp=$thp_madvise cached=$max_cached_processes notrace=$disable_bg_tracing ramonly=$ram_only_zram"

    # 1. VM パラメータ
    if [ "$vm_swappiness" -gt 0 ]; then
        sysctl -w "vm.swappiness=$vm_swappiness" 2>&1 || true
    fi
    if [ "$vm_vfs_cache_pressure" -gt 0 ]; then
        sysctl -w "vm.vfs_cache_pressure=$vm_vfs_cache_pressure" 2>&1 || true
    fi
    if [ "$vm_page_cluster_zero" = "1" ]; then
        sysctl -w vm.page-cluster=0 2>&1 || true
    else
        sysctl -w vm.page-cluster=3 2>&1 || true
    fi

    # 2. Transparent Huge Pages (THP)
    if [ -w /sys/kernel/mm/transparent_hugepage/enabled ]; then
        if [ "$thp_madvise" = "1" ]; then
            echo madvise > /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null || true
        else
            echo always > /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null || true
        fi
        echo "thp: $(cat /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null)"
    fi

    # 3. キャッシュ済み背景プロセス上限
    cached_status=0
    apply_cached_limit || cached_status=$?

    # 4. 常時 Perfetto / atrace の制御
    if [ "$disable_bg_tracing" = "1" ]; then
        setprop persist.traced.enable 0 2>/dev/null || true
        setprop debug.atrace.tags.enableflags 0 2>/dev/null || true
        stop traced 2>/dev/null || true
        stop traced_probes 2>/dev/null || true
        echo "bg_tracing: disabled (traced=$(getprop init.svc.traced))"
    else
        setprop persist.traced.enable 1 2>/dev/null || true
        start traced 2>/dev/null || true
        start traced_probes 2>/dev/null || true
        echo "bg_tracing: enabled (traced=$(getprop init.svc.traced))"
    fi

    # 5. ZRAM 圧縮アルゴリズム切り替え（Samsung VLU 安全ガード / RAM 専用 ZRAM モード対応）
    VLU_ACTIVE=$(cat /sys/block/zram0/vlu_init 2>/dev/null | tr -d ' \t\r\n')
    BACKING_NOW=$(cat /sys/block/zram0/backing_dev 2>/dev/null | tr -d ' \t\r\n')
    IS_VLU_BACKED=0
    if [ "$VLU_ACTIVE" = "1" ] || echo "$BACKING_NOW" | grep -q '^/dev/block/dm-'; then
        IS_VLU_BACKED=1
    fi

    if [ "$zram_algo" = "keep" ] && [ "$ram_only_zram" != "1" ]; then
        echo "zram0: keep ($(cat /sys/block/zram0/comp_algorithm 2>/dev/null))"
    elif [ ! -e /sys/block/zram0/comp_algorithm ]; then
        echo "zram0: unavailable"
    elif [ "$zram_algo" != "keep" ] && ! grep -qw "$zram_algo" /sys/block/zram0/comp_algorithm 2>/dev/null; then
        echo "zram0: algorithm '$zram_algo' not supported by kernel"
    elif [ "$ram_only_zram" = "1" ]; then
        # RAM 専用 ZRAM モード:
        # backing_dev（VLU / RAM Plus NAND 退避）を再接続せず純粋な RAM ZRAM として再構築する。
        # zram->backing_dev == NULL となるため zram_wb_available() での NULL 参照パニックは起きず、
        # QPaCE ハードウェア圧縮（zram->use_qpace）も reset を跨いでそのまま維持される。
        TARGET_ALGO="$zram_algo"
        if [ "$TARGET_ALGO" = "keep" ]; then
            TARGET_ALGO=$(awk '{for(i=1;i<=NF;i++) if($i ~ /^\[.*\]$/){gsub(/[\[\]]/,"",$i); print $i; exit}}' /sys/block/zram0/comp_algorithm 2>/dev/null)
            [ -n "$TARGET_ALGO" ] || TARGET_ALGO="lz4"
        fi
        if grep -q "\[$TARGET_ALGO\]" /sys/block/zram0/comp_algorithm 2>/dev/null && [ "$IS_VLU_BACKED" = "0" ] && { [ -z "$BACKING_NOW" ] || [ "$BACKING_NOW" = "none" ]; }; then
            echo "zram0: already ram-only [$TARGET_ALGO]"
        else
            DISKSIZE=$(cat /sys/block/zram0/disksize 2>/dev/null)
            ZRAM_ORIG_BYTES=$(awk '{print $1}' /sys/block/zram0/mm_stat 2>/dev/null)
            MEM_AVAIL_KB=$(awk '/^MemAvailable:/{print $2}' /proc/meminfo 2>/dev/null)
            ZRAM_ORIG_KB=$(( ${ZRAM_ORIG_BYTES:-0} / 1024 ))
            NEED_KB=$(( ZRAM_ORIG_KB + 524288 ))
            echo "zram0: switching to ram-only [$TARGET_ALGO] (orig=${ZRAM_ORIG_KB}KB avail=${MEM_AVAIL_KB}KB prev_vlu=${VLU_ACTIVE:-0})"
            if [ "${MEM_AVAIL_KB:-0}" -le "$NEED_KB" ]; then
                echo "zram0: skipped (insufficient MemAvailable for safe swapoff; will apply on next boot)"
            else
                SWAPOFF_BIN="/system/bin/swapoff"
                [ -x "$SWAPOFF_BIN" ] || SWAPOFF_BIN="swapoff"
                MKSWAP_BIN="/system/bin/mkswap"
                [ -x "$MKSWAP_BIN" ] || MKSWAP_BIN="mkswap"
                SWAPON_BIN="/system/bin/swapon"
                [ -x "$SWAPON_BIN" ] || SWAPON_BIN="swapon"
                if "$SWAPOFF_BIN" /dev/block/zram0; then
                    echo 1 > /sys/block/zram0/reset
                    echo "$TARGET_ALGO" > /sys/block/zram0/comp_algorithm
                    echo "${DISKSIZE:-12884901888}" > /sys/block/zram0/disksize
                    "$MKSWAP_BIN" /dev/block/zram0 >/dev/null
                    "$SWAPON_BIN" /dev/block/zram0 -p 32758 2>/dev/null || "$SWAPON_BIN" /dev/block/zram0
                    echo "zram0: ram-only active -> $(cat /sys/block/zram0/comp_algorithm 2>/dev/null) (backing=$(cat /sys/block/zram0/backing_dev 2>/dev/null), vlu=$(cat /sys/block/zram0/vlu_init 2>/dev/null || echo 0))"
                else
                    echo "zram0: swapoff failed; kept existing zram0"
                fi
            fi
        fi
    elif grep -q "\[$zram_algo\]" /sys/block/zram0/comp_algorithm 2>/dev/null; then
        echo "zram0: already [$zram_algo] (vlu=${VLU_ACTIVE:-0})"
    elif [ "$IS_VLU_BACKED" = "1" ]; then
        # Samsung VLU Swap（vlu_init=1 / dm-vlu_swap）稼働中の live reset は
        # zram_vlu_deinit() 後に zram_wb_available() で NULL 参照パニックを起こすため禁止する。
        echo "zram0: VLU active (vlu=${VLU_ACTIVE:-0}, backing=${BACKING_NOW:-none}); keeping stock VLU (enable ram_only_zram to switch without VLU)"
    else
        DISKSIZE=$(cat /sys/block/zram0/disksize 2>/dev/null)
        WB_EN=$(cat /sys/block/zram0/writeback_limit_enable 2>/dev/null)
        WB_LIM=$(cat /sys/block/zram0/writeback_limit 2>/dev/null)
        ZRAM_ORIG_BYTES=$(awk '{print $1}' /sys/block/zram0/mm_stat 2>/dev/null)
        MEM_AVAIL_KB=$(awk '/^MemAvailable:/{print $2}' /proc/meminfo 2>/dev/null)
        ZRAM_ORIG_KB=$(( ${ZRAM_ORIG_BYTES:-0} / 1024 ))
        NEED_KB=$(( ZRAM_ORIG_KB + 524288 ))
        echo "zram0: switching -> $zram_algo (orig=${ZRAM_ORIG_KB}KB avail=${MEM_AVAIL_KB}KB)"
        if [ "${MEM_AVAIL_KB:-0}" -le "$NEED_KB" ]; then
            echo "zram0: skipped (insufficient MemAvailable for safe swapoff; will apply on next boot)"
        elif swapoff /dev/block/zram0; then
            echo 1 > /sys/block/zram0/reset
            if [ -n "$BACKING_NOW" ] && [ "$BACKING_NOW" != "none" ] && [ -e "$BACKING_NOW" ]; then
                echo "$BACKING_NOW" > /sys/block/zram0/backing_dev 2>/dev/null || true
            fi
            echo "$zram_algo" > /sys/block/zram0/comp_algorithm
            echo "${DISKSIZE:-12884901888}" > /sys/block/zram0/disksize
            [ -n "$WB_EN" ] && [ -w /sys/block/zram0/writeback_limit_enable ] && echo "$WB_EN" > /sys/block/zram0/writeback_limit_enable 2>/dev/null || true
            [ -n "$WB_LIM" ] && [ -w /sys/block/zram0/writeback_limit ] && echo "$WB_LIM" > /sys/block/zram0/writeback_limit 2>/dev/null || true
            MKSWAP_BIN="/system/bin/mkswap"
            [ -x "$MKSWAP_BIN" ] || MKSWAP_BIN="mkswap"
            SWAPON_BIN="/system/bin/swapon"
            [ -x "$SWAPON_BIN" ] || SWAPON_BIN="swapon"
            "$MKSWAP_BIN" /dev/block/zram0 >/dev/null
            "$SWAPON_BIN" /dev/block/zram0 -p 32758 2>/dev/null || "$SWAPON_BIN" /dev/block/zram0
            echo "zram0: switched successfully -> $(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"
        else
            echo "zram0: swapoff failed; kept existing zram0"
        fi
    fi

    echo "done: MemAvailable=$(awk '/^MemAvailable:/{print $2}' /proc/meminfo)kB Slab=$(awk '/^Slab:/{print $2}' /proc/meminfo)kB"
} > "$LOG_FILE" 2>&1
chmod 0644 "$LOG_FILE" 2>/dev/null || true
exit "$cached_status"
