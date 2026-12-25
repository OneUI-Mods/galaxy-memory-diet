#!/system/bin/sh

read_algorithms() {
    IFS= read -r algorithms < "$ZRAM_DIR/comp_algorithm" || return 1
    active_algo=
    supported=0
    # 角括弧のパス名展開を防ぐ。
    set -f
    for token in $algorithms; do
        case "$token" in
            \[*\]) token=${token#\[}; active_algo=${token%\]}; token=$active_algo ;;
        esac
        if [ "$token" = "$zram_algo" ]; then supported=1; fi
    done
    set +f
    [ -n "$active_algo" ]
}

swap_active() {
    awk '$1 == "/dev/block/zram0" || $1 == "/dev/zram0" { found=1 }
        END { exit !found }' /proc/swaps
}

# バイト数は mksh の整数幅を超え得る。
safe_to_swapoff() {
    awk -v size="$old_size" '
        function valid(value) { return value ~ /^[0-9]+$/ && length(value) <= 15 }
        FILENAME == ARGV[1] {
            if (FNR == 1 && NF >= 3 && valid($1) && valid($2) && valid($3)) original = $1
            rows++
        }
        FILENAME == ARGV[2] && $1 == "MemAvailable:" {
            if (NF == 3 && valid($2) && $3 == "kB") available = $2
            samples++
        }
        END {
            if (!valid(size) || size + 0 <= 0 || rows != 1 || samples != 1 ||
                original == "" || available == "" || original + 0 > size + 0) {
                print "zram0: missing or invalid disksize, mm_stat or MemAvailable"
                exit 1
            }
            if (available + 0 <= original / 1024 + 524288) {
                print "zram0: insufficient MemAvailable for swapoff"
                exit 1
            }
        }
    ' "$ZRAM_DIR/mm_stat" /proc/meminfo
}

write_zram() {
    if ! printf '%s\n' "$2" > "$ZRAM_DIR/$1"; then
        echo "zram0: $1 write failed"
        return 1
    fi
}

activate_swap() {
    if ! "$swapon_bin" -p 32758 "$ZRAM_DEVICE"; then
        echo "zram0: swapon failed"
        # 復旧時のみ優先度なしでも試す。
        [ "$recovering" = 1 ] && "$swapon_bin" "$ZRAM_DEVICE" || return 1
    fi
    swap_active || { echo "zram0: not active in /proc/swaps"; return 1; }
}

rebuild_swap() {
    write_zram reset 1 || return 1
    reset_done=1
    # 復旧時は書き戻し先が使えなくても旧方式・容量で再開する。
    attach_backing=$2
    if [ "$attach_backing" = 1 ] && ! write_zram backing_dev "$backing"; then
        [ "$recovering" = 1 ] || return 1
        attach_backing=0
    fi
    write_zram comp_algorithm "$1" || return 1
    write_zram disksize "$old_size" || return 1
    if [ "$attach_backing" = 1 ]; then
        if [ -n "$writeback_enabled" ]; then
            write_zram writeback_limit_enable "$writeback_enabled" || [ "$recovering" = 1 ] || return 1
        fi
        if [ -n "$writeback_limit" ]; then
            write_zram writeback_limit "$writeback_limit" || [ "$recovering" = 1 ] || return 1
        fi
    fi
    "$mkswap_bin" "$ZRAM_DEVICE" >/dev/null || { echo "zram0: mkswap failed"; return 1; }
    activate_swap
}

restore_swap() {
    echo "zram0: recovering [$old_algo] size=$old_size"
    # リセット失敗時は旧領域をそのまま再開できる。
    if swap_active; then
        echo "zram0: already in /proc/swaps; skipping reset"
        return 1
    fi
    recovering=1
    if [ "$reset_done" = 0 ] && read_algorithms && [ "$active_algo" = "$old_algo" ] &&
        read -r current_size < "$ZRAM_DIR/disksize" && [ "$current_size" = "$old_size" ] &&
        activate_swap; then
        return 0
    fi
    rebuild_swap "$old_algo" "$restore_backing"
}

apply_zram() {
    zram_result=DEFERRED
    if [ "$zram_algo" = keep ] && [ "$ram_only_zram" = 0 ]; then
        zram_result=UNCHANGED
        return 0
    fi
    if [ ! -e "$ZRAM_DIR/comp_algorithm" ]; then
        echo "zram0: unavailable"
        zram_result=UNSUPPORTED
        return 0
    fi
    if ! read_algorithms || [ ! -w "$ZRAM_DIR/comp_algorithm" ]; then
        echo "zram0: cannot read active algorithm or change comp_algorithm"
        return 0
    fi
    old_algo=$active_algo
    target_algo=$zram_algo
    if [ "$target_algo" = keep ]; then
        target_algo=$old_algo
    elif [ "$supported" != 1 ]; then
        echo "zram0: unsupported [$target_algo]"
        zram_result=UNSUPPORTED
        return 0
    fi

    vlu=0
    backing=none
    if [ -e "$ZRAM_DIR/vlu_init" ]; then
        read -r vlu < "$ZRAM_DIR/vlu_init" || return 0
        case "$vlu" in 0|1) ;; *) return 0 ;; esac
    fi
    if [ -e "$ZRAM_DIR/backing_dev" ]; then
        read -r backing < "$ZRAM_DIR/backing_dev" && [ -n "$backing" ] || return 0
    fi
    is_vlu=$vlu
    case "$backing" in /dev/block/dm-*) is_vlu=1 ;; esac
    if [ "$old_algo" = "$target_algo" ] &&
        { [ "$ram_only_zram" = 0 ] || { [ "$is_vlu" = 0 ] && [ "$backing" = none ]; }; }; then
        if [ "$1" = live ] && ! swap_active; then
            echo "zram0: selected but not active in /proc/swaps"
            return 0
        fi
        zram_result=UNCHANGED
        return 0
    fi
    if [ "$ram_only_zram" = 0 ] && [ "$is_vlu" = 1 ]; then
        echo "zram0: protecting active VLU"
        return 0
    fi
    if ! read -r old_size < "$ZRAM_DIR/disksize"; then
        echo "zram0: cannot read disksize"
        return 0
    fi

    case "$old_size" in
        ''|*[!0-9]*) echo "zram0: invalid disksize"; return 0 ;;
    esac

    if [ "$1" = early ] && [ "$old_size" = 0 ] &&
        read -r init_state < "$ZRAM_DIR/initstate" && [ "$init_state" = 0 ]; then
        write_zram comp_algorithm "$target_algo" || return 1
        echo "zram0: pre-set [$target_algo]"
        zram_result=APPLIED
        return 0
    fi

    writeback_enabled=
    writeback_limit=
    keep_backing=0
    restore_backing=0
    # VLU は復旧時にも再接続しない。
    if [ "$is_vlu" = 0 ] && [ "$backing" != none ]; then
        restore_backing=1
        if [ "$ram_only_zram" = 0 ]; then keep_backing=1; fi
        if [ -e "$ZRAM_DIR/writeback_limit_enable" ]; then
            read -r writeback_enabled < "$ZRAM_DIR/writeback_limit_enable" || return 0
        fi
        if [ -e "$ZRAM_DIR/writeback_limit" ]; then
            read -r writeback_limit < "$ZRAM_DIR/writeback_limit" || return 0
        fi
    fi
    swapoff_bin=/system/bin/swapoff
    mkswap_bin=/system/bin/mkswap
    swapon_bin=/system/bin/swapon
    [ -x "$swapoff_bin" ] || swapoff_bin=swapoff
    [ -x "$mkswap_bin" ] || mkswap_bin=mkswap
    [ -x "$swapon_bin" ] || swapon_bin=swapon
    for binary in "$swapoff_bin" "$mkswap_bin" "$swapon_bin"; do
        if ! command -v "$binary" >/dev/null 2>&1; then
            echo "zram0: missing $binary"
            return 1
        fi
    done
    safe_to_swapoff || return 0
    if ! swap_active; then
        echo "zram0: cannot confirm active swap before rebuild"
        return 0
    fi

    echo "zram0: [$old_algo] -> [$target_algo] size=$old_size ram_only=$ram_only_zram"
    # 切断時も復旧まで続行する。
    reset_done=0
    recovering=0
    trap '' HUP INT TERM
    if ! "$swapoff_bin" "$ZRAM_DEVICE" || swap_active; then
        echo "zram0: swapoff failed"
        return 1
    fi
    if ! rebuild_swap "$target_algo" "$keep_backing"; then
        if restore_swap; then
            echo "zram0: recovered [$old_algo] size=$old_size"
        else
            echo "zram0: recovery failed"
        fi
        return 1
    fi
    zram_result=APPLIED
    echo "zram0: active [$target_algo]"
}

run_zram() {
    if ! apply_zram "$1"; then zram_result=FAILED; fi
    echo "ZRAM_RESULT=$zram_result"
    [ "$zram_result" != FAILED ]
}
