#!/system/bin/sh
# Galaxy Memory Diet 起動初期（post-fs-data）ZRAM アルゴリズム事前設定スクリプト
# Samsung VLU Swap（vlu_init）を破壊せず安全に圧縮方式を切り替えるため、
# zram0 が初期化（disksize 設定・swapon）される前に comp_algorithm のみを指定する。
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
    else
        initstate=$(cat /sys/block/zram0/initstate 2>/dev/null)
        disksize=$(cat /sys/block/zram0/disksize 2>/dev/null)
        if [ "$initstate" = "0" ] || [ "${disksize:-0}" = "0" ]; then
            if grep -qw "$zram_algo" /sys/block/zram0/comp_algorithm 2>/dev/null; then
                if echo "$zram_algo" > /sys/block/zram0/comp_algorithm 2>/dev/null; then
                    echo "zram0: early pre-set -> $(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"
                else
                    echo "zram0: failed to pre-set $zram_algo"
                fi
            else
                echo "zram0: '$zram_algo' not supported by kernel"
            fi
        else
            echo "zram0: already initialized (initstate=$initstate disksize=$disksize comp=$(cat /sys/block/zram0/comp_algorithm 2>/dev/null))"
        fi
    fi
} > "$EARLY_LOG" 2>&1
chmod 0644 "$EARLY_LOG" 2>/dev/null || true
