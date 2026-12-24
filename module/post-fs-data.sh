#!/system/bin/sh
# Galaxy Memory Diet 起動初期（post-fs-data）ZRAM 事前設定スクリプト
# - ram_only_zram=1 の場合: 起動直後（スワップほぼ空）の段階で backing_dev（VLU）を付けず
#   純粋な RAM 専用 ZRAM として指定アルゴリズムへ安全に再初期化する（QPaCE は維持）。
# - ram_only_zram=0 の場合: VLU が既にアタッチ済みなら一切触れず純正 VLU を保護する。
MODDIR=${0%/*}
CONF_FILE="/data/adb/galaxy_memory_diet/config.conf"
EARLY_LOG="$MODDIR/early_zram.log"

zram_algo="lz4"
ram_only_zram="0"
if [ -f "$CONF_FILE" ]; then
    while IFS='=' read -r raw_k raw_v; do
        k=$(echo "$raw_k" | tr -d ' \t\r')
        v=$(echo "$raw_v" | sed 's/#.*//' | tr -d ' \t\r')
        case "$k" in
            zram_algo)
                case "$v" in
                    lz4|zstd|lzo-rle|lzo|keep) zram_algo="$v" ;;
                esac
                ;;
            ram_only_zram)
                [ "$v" = "0" ] || [ "$v" = "1" ] && ram_only_zram="$v"
                ;;
        esac
    done < "$CONF_FILE"
fi

{
    echo "=== $(date '+%Y-%m-%d %H:%M:%S') post-fs-data ==="
    if [ "$zram_algo" = "keep" ] && [ "$ram_only_zram" != "1" ]; then
        echo "zram0: keep"
    elif [ ! -w /sys/block/zram0/comp_algorithm ]; then
        echo "zram0: comp_algorithm not writable at post-fs-data"
    elif [ "$zram_algo" != "keep" ] && ! grep -qw "$zram_algo" /sys/block/zram0/comp_algorithm 2>/dev/null; then
        echo "zram0: '$zram_algo' not supported by kernel"
    else
        initstate=$(cat /sys/block/zram0/initstate 2>/dev/null | tr -d ' \t\r\n')
        disksize=$(cat /sys/block/zram0/disksize 2>/dev/null | tr -d ' \t\r\n')
        vlu_active=$(cat /sys/block/zram0/vlu_init 2>/dev/null | tr -d ' \t\r\n')
        backing_now=$(cat /sys/block/zram0/backing_dev 2>/dev/null | tr -d ' \t\r\n')
        is_vlu=0
        if [ "$vlu_active" = "1" ] || echo "$backing_now" | grep -q '^/dev/block/dm-'; then
            is_vlu=1
        fi

        target_algo="$zram_algo"
        if [ "$target_algo" = "keep" ]; then
            target_algo=$(awk '{for(i=1;i<=NF;i++) if($i ~ /^\[.*\]$/){gsub(/[\[\]]/,"",$i); print $i; exit}}' /sys/block/zram0/comp_algorithm 2>/dev/null)
            [ -n "$target_algo" ] || target_algo="lz4"
        fi

        if [ "$initstate" = "0" ] || [ "${disksize:-0}" = "0" ]; then
            if echo "$target_algo" > /sys/block/zram0/comp_algorithm 2>/dev/null; then
                echo "zram0: pre-set before init -> $(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"
            else
                echo "zram0: failed to pre-set $target_algo"
            fi
        elif [ "$ram_only_zram" != "1" ] && [ "$is_vlu" = "1" ]; then
            echo "zram0: VLU active (vlu=$vlu_active backing=$backing_now) and ram_only_zram=0; keeping stock VLU"
        elif grep -q "\[$target_algo\]" /sys/block/zram0/comp_algorithm 2>/dev/null && { [ "$ram_only_zram" != "1" ] || { [ "$is_vlu" = "0" ] && { [ -z "$backing_now" ] || [ "$backing_now" = "none" ]; }; }; }; then
            echo "zram0: already [$target_algo] (ram_only=$ram_only_zram)"
        else
            SWAPOFF_BIN="/system/bin/swapoff"
            [ -x "$SWAPOFF_BIN" ] || SWAPOFF_BIN="swapoff"
            MKSWAP_BIN="/system/bin/mkswap"
            [ -x "$MKSWAP_BIN" ] || MKSWAP_BIN="mkswap"
            SWAPON_BIN="/system/bin/swapon"
            [ -x "$SWAPON_BIN" ] || SWAPON_BIN="swapon"

            # RAM 専用モード以外で、非 VLU の書き戻し制限を退避する。
            if [ "$ram_only_zram" != "1" ] && [ "$is_vlu" = "0" ]; then
                wb_en=$(cat /sys/block/zram0/writeback_limit_enable 2>/dev/null | tr -d ' \t\r\n')
                wb_lim=$(cat /sys/block/zram0/writeback_limit 2>/dev/null | tr -d ' \t\r\n')
            fi

            echo "zram0: early reinit -> [$target_algo] (ram_only=$ram_only_zram disksize=$disksize prev_vlu=${vlu_active:-0})"
            if "$SWAPOFF_BIN" /dev/block/zram0 2>&1; then
                echo 1 > /sys/block/zram0/reset
                # backing_dev は初期化前に戻し、書き戻し制限は容量設定後に戻す。
                if [ "$ram_only_zram" != "1" ] && [ "$is_vlu" = "0" ] &&
                    [ -n "$backing_now" ] && [ "$backing_now" != "none" ] && [ -e "$backing_now" ]; then
                    echo "$backing_now" > /sys/block/zram0/backing_dev 2>/dev/null || true
                fi
                echo "$target_algo" > /sys/block/zram0/comp_algorithm
                echo "${disksize:-12884901888}" > /sys/block/zram0/disksize
                if [ "$ram_only_zram" != "1" ] && [ "$is_vlu" = "0" ]; then
                    [ -n "$wb_en" ] && [ -w /sys/block/zram0/writeback_limit_enable ] && echo "$wb_en" > /sys/block/zram0/writeback_limit_enable 2>/dev/null || true
                    [ -n "$wb_lim" ] && [ -w /sys/block/zram0/writeback_limit ] && echo "$wb_lim" > /sys/block/zram0/writeback_limit 2>/dev/null || true
                fi
                "$MKSWAP_BIN" /dev/block/zram0 >/dev/null 2>&1
                "$SWAPON_BIN" /dev/block/zram0 -p 32758 2>/dev/null || "$SWAPON_BIN" /dev/block/zram0
                echo "zram0: early switched -> $(cat /sys/block/zram0/comp_algorithm 2>/dev/null) (backing=$(cat /sys/block/zram0/backing_dev 2>/dev/null), vlu=$(cat /sys/block/zram0/vlu_init 2>/dev/null || echo 0))"
            else
                echo "zram0: swapoff failed at post-fs-data; kept existing"
            fi
        fi
    fi
} > "$EARLY_LOG" 2>&1
chmod 0644 "$EARLY_LOG" 2>/dev/null || true
