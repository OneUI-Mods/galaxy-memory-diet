#!/system/bin/sh
# Galaxy Memory Diet 起動初期（post-fs-data）ZRAM アルゴリズム事前設定スクリプト
# Samsung NandswapManager が VLU（vlu_init=1 / backing_dev=/dev/block/dm-*）を
# アタッチする前の post-fs-data 段階で comp_algorithm を切り替えることで、
# VLU 機能を 100% 維持したまま安全に希望の圧縮方式で起動する。
MODDIR=${0%/*}
CONF_FILE="/data/adb/galaxy_memory_diet/config.conf"
EARLY_LOG="$MODDIR/early_zram.log"

zram_algo="lz4"
if [ -f "$CONF_FILE" ]; then
    while IFS='=' read -r raw_k raw_v; do
        k=$(echo "$raw_k" | tr -d ' \t\r')
        v=$(echo "$raw_v" | sed 's/#.*//' | tr -d ' \t\r')
        if [ "$k" = "zram_algo" ]; then
            case "$v" in
                lz4|zstd|lzo-rle|lzo|keep) zram_algo="$v" ;;
            esac
        fi
    done < "$CONF_FILE"
fi

{
    echo "=== $(date '+%Y-%m-%d %H:%M:%S') post-fs-data ==="
    if [ "$zram_algo" = "keep" ]; then
        echo "zram0: keep"
    elif [ ! -w /sys/block/zram0/comp_algorithm ]; then
        echo "zram0: comp_algorithm not writable at post-fs-data"
    elif grep -q "\[$zram_algo\]" /sys/block/zram0/comp_algorithm 2>/dev/null; then
        echo "zram0: already [$zram_algo]"
    elif ! grep -qw "$zram_algo" /sys/block/zram0/comp_algorithm 2>/dev/null; then
        echo "zram0: '$zram_algo' not supported by kernel"
    else
        initstate=$(cat /sys/block/zram0/initstate 2>/dev/null | tr -d ' \t\r\n')
        disksize=$(cat /sys/block/zram0/disksize 2>/dev/null | tr -d ' \t\r\n')
        vlu_active=$(cat /sys/block/zram0/vlu_init 2>/dev/null | tr -d ' \t\r\n')
        backing_now=$(cat /sys/block/zram0/backing_dev 2>/dev/null | tr -d ' \t\r\n')

        if [ "$initstate" = "0" ] || [ "${disksize:-0}" = "0" ]; then
            if echo "$zram_algo" > /sys/block/zram0/comp_algorithm 2>/dev/null; then
                echo "zram0: pre-set before init -> $(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"
            else
                echo "zram0: failed to pre-set $zram_algo"
            fi
        elif [ "$vlu_active" = "1" ] || echo "$backing_now" | grep -q '^/dev/block/dm-'; then
            echo "zram0: VLU already attached at post-fs-data (vlu=$vlu_active backing=$backing_now); skipped reset"
        else
            # NandswapManager の VLU アタッチ前（backing_dev=none / vlu_init=0）のため安全に再初期化可能
            SWAPOFF_BIN="/system/bin/swapoff"
            [ -x "$SWAPOFF_BIN" ] || SWAPOFF_BIN="swapoff"
            MKSWAP_BIN="/system/bin/mkswap"
            [ -x "$MKSWAP_BIN" ] || MKSWAP_BIN="mkswap"
            SWAPON_BIN="/system/bin/swapon"
            [ -x "$SWAPON_BIN" ] || SWAPON_BIN="swapon"

            echo "zram0: pre-VLU reinit -> $zram_algo (disksize=$disksize backing=${backing_now:-none} vlu=${vlu_active:-0})"
            if "$SWAPOFF_BIN" /dev/block/zram0 2>&1; then
                echo 1 > /sys/block/zram0/reset
                echo "$zram_algo" > /sys/block/zram0/comp_algorithm
                echo "${disksize:-12884901888}" > /sys/block/zram0/disksize
                "$MKSWAP_BIN" /dev/block/zram0 >/dev/null 2>&1
                "$SWAPON_BIN" /dev/block/zram0 -p 32758 2>/dev/null || "$SWAPON_BIN" /dev/block/zram0
                echo "zram0: pre-VLU switched -> $(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"
            else
                echo "zram0: swapoff failed at post-fs-data; kept existing"
            fi
        fi
    fi
} > "$EARLY_LOG" 2>&1
chmod 0644 "$EARLY_LOG" 2>/dev/null || true
