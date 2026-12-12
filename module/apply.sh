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
max_cached_processes="48"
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

# 呼び出し元（管理アプリの su など）から切り離した子プロセスで本処理を実行する。
# アプリのタイムアウトやアプリ終了で呼び出し元が kill されても、swapoff → reset → swapon の
# 途中で止まって zram0 がスワップ無しのまま残ることを防ぐ。呼び出し元は完了を待って終了コードを返す。
if [ "$GMD_APPLY_CHILD" != "1" ]; then
    export GMD_APPLY_CHILD=1
    if command -v setsid >/dev/null 2>&1; then
        setsid sh "$0" "$@" </dev/null >/dev/null 2>&1 &
    else
        sh "$0" "$@" </dev/null >/dev/null 2>&1 &
    fi
    child=$!
    wait "$child"
    rc=$?
    if [ "$rc" -eq 75 ]; then
        echo "ERROR: another apply is still running (lock busy for 600s)" >&2
    elif [ "$rc" -ne 0 ]; then
        grep '^ERROR:' "$LOG_FILE" >&2 2>/dev/null || echo "ERROR: apply exited with $rc" >&2
    fi
    exit "$rc"
fi

# アプリのプロセスグループ（cgroup）ごと kill されても巻き込まれないよう、ルート cgroup へ移動する（ベストエフォート）
echo $$ > /sys/fs/cgroup/cgroup.procs 2>/dev/null || true
echo $$ > /acct/cgroup.procs 2>/dev/null || true

# 同時実行による ZRAM 再初期化の競合を防ぐロック。
# 保持者が生存中は奪わない（長い swapoff 中の二重再初期化を防ぐ）。保持者が死んでいる場合のみ引き継ぐ。
BOOT_ID=$(cat /proc/sys/kernel/random/boot_id 2>/dev/null)
i=0
while ! mkdir "$LOCK_DIR" 2>/dev/null; do
    holder=$(cat "$LOCK_DIR/pid" 2>/dev/null)
    holder_boot=$(cat "$LOCK_DIR/boot_id" 2>/dev/null)
    i=$((i + 1))
    # 前回起動時の残骸 / pid 未記録のまま数秒経過 / 保持者が既に終了 → 古いロックとして引き継ぐ
    if [ -n "$holder" ] && [ "$holder_boot" != "$BOOT_ID" ]; then
        rm -rf "$LOCK_DIR"; continue
    fi
    if [ -z "$holder" ] && [ "$i" -ge 5 ]; then
        rm -rf "$LOCK_DIR"; continue
    fi
    if [ -n "$holder" ] && ! kill -0 "$holder" 2>/dev/null; then
        rm -rf "$LOCK_DIR"; continue
    fi
    if [ "$i" -ge 600 ]; then
        # 実行中の適用のログを壊さないよう、ログには書かず専用の終了コードで知らせる
        exit 75
    fi
    sleep 1
done
echo "$BOOT_ID" > "$LOCK_DIR/boot_id"
echo $$ > "$LOCK_DIR/pid"
trap 'rm -rf "$LOCK_DIR"' EXIT
trap 'exit 1' INT TERM HUP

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

# 失敗を数えて終了コードへ反映する
fail=0
ng() {
    echo "ERROR: $*"
    fail=$((fail + 1))
}

# zram0 を指定アルゴリズムで再構築した結果を検証する
verify_zram() {
    if ! grep -q "\[$1\]" /sys/block/zram0/comp_algorithm 2>/dev/null; then
        ng "zram0: algorithm is $(cat /sys/block/zram0/comp_algorithm 2>/dev/null), expected [$1]"
    fi
    if ! grep -q '^/dev/block/zram0[[:space:]]' /proc/swaps 2>/dev/null; then
        ng "zram0: not active in /proc/swaps after rebuild (swap is OFF)"
    fi
}

{
    echo "=== $(date '+%Y-%m-%d %H:%M:%S') apply ($REASON) ==="
    echo "config: zram=$zram_algo swap=$vm_swappiness vfs=$vm_vfs_cache_pressure pc0=$vm_page_cluster_zero thp=$thp_madvise cached=$max_cached_processes notrace=$disable_bg_tracing ramonly=$ram_only_zram"

    # 1. VM パラメータ
    if [ "$vm_swappiness" -gt 0 ]; then
        sysctl -w "vm.swappiness=$vm_swappiness" 2>&1 || ng "vm.swappiness=$vm_swappiness"
    fi
    if [ "$vm_vfs_cache_pressure" -gt 0 ]; then
        sysctl -w "vm.vfs_cache_pressure=$vm_vfs_cache_pressure" 2>&1 || ng "vm.vfs_cache_pressure=$vm_vfs_cache_pressure"
    fi
    if [ "$vm_page_cluster_zero" = "1" ]; then
        sysctl -w vm.page-cluster=0 2>&1 || ng "vm.page-cluster=0"
    else
        sysctl -w vm.page-cluster=3 2>&1 || ng "vm.page-cluster=3"
    fi

    # 2. Transparent Huge Pages (THP)
    if [ -w /sys/kernel/mm/transparent_hugepage/enabled ]; then
        if [ "$thp_madvise" = "1" ]; then
            echo madvise > /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null || ng "thp: failed to set madvise"
        else
            echo always > /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null || ng "thp: failed to set always"
        fi
        echo "thp: $(cat /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null)"
    fi

    # 3. キャッシュ済み背景プロセス上限（起動直後の Binder 準備待ちリトライ付き）
    if [ "$max_cached_processes" -gt 0 ]; then
        dc_ok=0
        dc_try=0
        while [ "$dc_try" -lt 5 ]; do
            if device_config put activity_manager max_cached_processes "$max_cached_processes" >/dev/null 2>&1; then
                dc_ok=1
                break
            fi
            dc_try=$((dc_try + 1))
            sleep 2
        done
        if [ "$dc_ok" = "1" ]; then
            echo "max_cached_processes: $max_cached_processes"
        else
            ng "max_cached_processes: failed to set $max_cached_processes"
        fi
    else
        device_config delete activity_manager max_cached_processes >/dev/null 2>&1 || true
        echo "max_cached_processes: stock (deleted override)"
    fi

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
        ng "zram0: algorithm '$zram_algo' not supported by kernel"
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
                    verify_zram "$TARGET_ALGO"
                else
                    ng "zram0: swapoff failed; kept existing zram0"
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
            echo "zram0: switched -> $(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"
            verify_zram "$zram_algo"
        else
            ng "zram0: swapoff failed; kept existing zram0"
        fi
    fi

    echo "done: MemAvailable=$(awk '/^MemAvailable:/{print $2}' /proc/meminfo)kB Slab=$(awk '/^Slab:/{print $2}' /proc/meminfo)kB"
    if [ "$fail" -eq 0 ]; then
        echo "result: ok"
    else
        echo "result: FAILED ($fail error(s))"
    fi
} > "$LOG_FILE" 2>&1
chmod 0644 "$LOG_FILE" 2>/dev/null || true
[ "$fail" -eq 0 ] || exit 1
exit 0
