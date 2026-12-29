#!/system/bin/sh
CONF_DIR=/data/adb/galaxy_memory_diet
CONF_FILE="$CONF_DIR/config.conf"
LOCK_DIR="$CONF_DIR/.apply.lock"
ZRAM_DIR=/sys/block/zram0
ZRAM_DEVICE=/dev/block/zram0

# プロセス名を最後の閉じ括弧まで除き、開始時刻（第 22 項）を読む。
process_start() {
    IFS= read -r process_stat < "/proc/$1/stat" || return 1
    set -- ${process_stat##*) }
    case ${20} in ''|*[!0-9]*) return 1 ;; esac
    printf '%s\n' "${20}"
}

# 所有者固有の印を消せた場合だけロックを解放する。
release_lock() {
    if rmdir "$LOCK_DIR/$owner_key" 2>/dev/null; then
        rmdir "$LOCK_DIR" 2>/dev/null
    fi
}

reclaim_stale_lock() {
    set -- "$LOCK_DIR"/owner-*
    [ "$#" -eq 1 ] && [ -d "$1" ] || return 1
    owner=${1##*/owner-}
    owner_pid=${owner%%-*}
    owner_start=${owner#*-}
    case "$owner_pid" in ''|0*|*[!0-9]*) return 1 ;; esac
    case "$owner_start" in ''|*[!0-9]*) return 1 ;; esac
    [ "$owner" = "$owner_pid-$owner_start" ] || return 1
    if [ -d "/proc/$owner_pid" ]; then
        current_start=$(process_start "$owner_pid" 2>/dev/null) || return 1
        [ "$current_start" != "$owner_start" ] || return 1
    elif kill -0 "$owner_pid" 2>/dev/null; then
        return 1
    fi
    rmdir "$1" 2>/dev/null && rmdir "$LOCK_DIR" 2>/dev/null
}

acquire_lock() {
    mkdir -p "$CONF_DIR" || return 1
    self_start=$(process_start "$$") || return 1
    owner_key="owner-$$-$self_start"
    remaining=$1
    while ! mkdir "$LOCK_DIR" 2>/dev/null; do
        if reclaim_stale_lock; then
            continue
        fi
        if [ "$remaining" -le 0 ]; then
            echo "apply lock busy" >&2
            return 1
        fi
        remaining=$((remaining - 1))
        sleep 1
    done
    trap 'release_lock' 0
    trap 'exit 143' HUP INT TERM
    mkdir "$LOCK_DIR/$owner_key" || return 1
}

check_removal() {
    if [ -e /data/adb/modules/galaxy_memory_diet/remove ] ||
        [ -e /data/adb/modules_update/galaxy_memory_diet/remove ]; then
        echo "module removal pending" >&2
        return 1
    fi
}

strip_spaces() {
    compact=$1
    while :; do
        case "$compact" in
            *[[:space:]]*) compact=${compact%%[[:space:]]*}${compact#*[[:space:]]} ;;
            *) break ;;
        esac
    done
}

read_config() {
    zram_algo=lz4
    vm_swappiness=60
    vm_vfs_cache_pressure=150
    vm_page_cluster_zero=1
    thp_madvise=1
    max_cached_processes=0
    max_empty_time_millis=0
    disable_bg_tracing=1
    ram_only_zram=0
    [ -f "$CONF_FILE" ] || return 0
    [ -r "$CONF_FILE" ] || return 1
    # read の IFS に '=' を指定すると不正な末尾の '=' が消えるため、最初の '=' で分割する。
    while IFS= read -r line || [ -n "$line" ]; do
        case "$line" in *=*) ;; *) continue ;; esac
        strip_spaces "${line%%=*}"
        key=$compact
        raw_v=${line#*=}
        raw_v=${raw_v%%#*}
        strip_spaces "$raw_v"
        value=$compact
        case "$key" in
            zram_algo)
                case "$value" in lz4|zstd|lzo-rle|lzo|keep) zram_algo=$value ;; esac
                ;;
            vm_swappiness|vm_vfs_cache_pressure|max_cached_processes|max_empty_time_millis)
                case "$value" in ''|*[!0-9]*) continue ;; esac
                while [ "${value#0}" != "$value" ] && [ "$value" != 0 ]; do value=${value#0}; done
                if [ "$key" = max_empty_time_millis ]; then
                    case "$raw_v" in *[0-9][[:space:]]*[0-9]*) continue ;; esac
                    # mksh の符号付き 32 bit 演算を避け、10 桁のときだけ上限を判定する。
                    [ "${#value}" -le 10 ] || continue
                    if [ "${#value}" -eq 10 ]; then
                        case "$value" in [12]*|3[0-5]*|3600000000) ;; *) continue ;; esac
                    fi
                    max_empty_time_millis=$value
                    continue
                fi
                [ "${#value}" -le 4 ] || continue
                case "$key" in
                    vm_swappiness) [ "$value" -le 130 ] && vm_swappiness=$value ;;
                    vm_vfs_cache_pressure) [ "$value" -le 200 ] && vm_vfs_cache_pressure=$value ;;
                    max_cached_processes) [ "$value" -le 1026 ] && max_cached_processes=$value ;;
                esac
                ;;
            *)
                case "$value" in 0|1) ;; *) continue ;; esac
                case "$key" in
                    vm_page_cluster_zero) vm_page_cluster_zero=$value ;;
                    thp_madvise) thp_madvise=$value ;;
                    disable_bg_tracing) disable_bg_tracing=$value ;;
                    ram_only_zram) ram_only_zram=$value ;;
                esac
                ;;
        esac
    done < "$CONF_FILE"
    return 0
}
