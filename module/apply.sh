#!/system/bin/sh
MODDIR=${0%/*}
. "$MODDIR/common.sh" || exit 1
. "$MODDIR/zram.sh" || exit 1
LOG_FILE="$MODDIR/last_apply.log"
REASON=${1:-manual}

acquire_lock 10 || exit 1
check_removal || exit 1

zram_used_bytes() {
    # 未計測と実測 0 を区別し、片方だけ読めた場合の誤報を防ぐ。
    awk 'NR == 1 && $3 ~ /^[0-9]+$/ && length($3) <= 15 { print $3 }' "$ZRAM_DIR/mm_stat" 2>/dev/null
}

if [ "$REASON" = "drop-slab" ]; then
    before_kb=$(awk '/^Slab:/{print $2}' /proc/meminfo 2>/dev/null)
    before_avail=$(awk '/^MemAvailable:/{print $2}' /proc/meminfo 2>/dev/null)
    before_zram=$(zram_used_bytes)
    echo 2 > /proc/sys/vm/drop_caches 2>/dev/null || exit 1
    if [ -w "$ZRAM_DIR/compact" ]; then
        echo 1 > "$ZRAM_DIR/compact" 2>/dev/null || true
    fi
    after_zram=$(zram_used_bytes)
    after_kb=$(awk '/^Slab:/{print $2}' /proc/meminfo 2>/dev/null)
    after_avail=$(awk '/^MemAvailable:/{print $2}' /proc/meminfo 2>/dev/null)
    freed_slab=$(( ${before_kb:-0} - ${after_kb:-0} ))
    echo "SLAB_BEFORE_KB=${before_kb:-0}"
    echo "SLAB_AFTER_KB=${after_kb:-0}"
    echo "SLAB_FREED_KB=${freed_slab}"
    echo "AVAIL_BEFORE_KB=${before_avail:-0}"
    echo "AVAIL_AFTER_KB=${after_avail:-0}"
    awk -v before="$before_zram" -v after="$after_zram" 'BEGIN {
        diff = (before != "" && after != "") ? before - after : 0
        printf "ZRAM_BEFORE_KB=%.0f\n", int(before / 1024)
        printf "ZRAM_AFTER_KB=%.0f\n", int(after / 1024)
        printf "ZRAM_FREED_KB=%.0f\n", (diff > 0 ? int(diff / 1024) : 0)
    }'
    exit 0
fi

if [ "${2:-}" = save ]; then
    temporary="$CONF_FILE.tmp.$$"
    if ! (umask 077; cat > "$temporary") || [ ! -s "$temporary" ] ||
        ! chmod 0644 "$temporary" || ! mv -f "$temporary" "$CONF_FILE"; then
        rm -f "$temporary"
        exit 1
    fi
fi
read_config || exit 1

# 削除済みでも失敗を返す端末があるため読み戻す。
set_activity_manager_override() {
    for attempt in 1 2 3 4 5; do
        [ "$attempt" -eq 1 ] || sleep 2
        if [ "$2" != 0 ]; then
            device_config put activity_manager "$1" "$2" >/dev/null 2>&1 && return 0
        else
            device_config delete activity_manager "$1" >/dev/null 2>&1
            stored=$(device_config get activity_manager "$1" 2>/dev/null) &&
                [ "$stored" = null ] && return 0
        fi
    done
    return 1
}

apply_cached_limit() {
    if ! set_activity_manager_override max_cached_processes "$max_cached_processes"; then
        echo "max_cached_processes: failed to apply (requested=$max_cached_processes)"
        return 1
    fi
    if [ "$max_cached_processes" -eq 0 ]; then
        echo "max_cached_processes: stock"
        return 0
    fi

    # 要求値と空プロセス上限は同じ時点で確認する。
    for sample in 1 2 3 4; do
        [ "$sample" -eq 1 ] || sleep 1
        settings=$(dumpsys -t 2 activity settings 2>/dev/null) || continue
        limits=$(printf '%s\n' "$settings" | awk -F '[[:space:]]*=[[:space:]]*' '
            NF == 2 && $2 ~ /^-?[0-9]+[[:space:]]*$/ {
                if ($1 ~ /^[[:space:]]*CUR_MAX_CACHED_PROCESSES$/) cached = $2 + 0
                if ($1 ~ /^[[:space:]]*CUR_MAX_EMPTY_PROCESSES$/) empty = $2 + 0
            }
            END { print cached ":" empty }
        ')
        current=${limits%:*}
        empty=${limits#*:}
        [ "$current" = "$max_cached_processes" ] && [ -n "$empty" ] || continue
        if [ "$empty" -ge 8 ]; then
            echo "max_cached_processes: $current (empty=$empty)"
            return 0
        fi
        if set_activity_manager_override max_cached_processes 0; then
            echo "max_cached_processes: auto-reverted to stock (requested=$current empty=$empty)"
            cached_result=REVERTED
            return 0
        fi
        echo "max_cached_processes: failed to revert to stock (empty=$empty)"
        return 1
    done
    echo "max_cached_processes: unconfirmed (requested=$max_cached_processes cur=${current:-?})"
    set_activity_manager_override max_cached_processes 0 || echo "max_cached_processes: failed to revert to stock"
    return 1
}

apply_empty_time() {
    if ! set_activity_manager_override max_empty_time_millis "$max_empty_time_millis"; then
        echo "max_empty_time_millis: failed to apply (requested=$max_empty_time_millis)"
        return 1
    fi
    if [ "$max_empty_time_millis" = 0 ]; then
        echo "max_empty_time_millis: stock"
    else
        echo "max_empty_time_millis: $max_empty_time_millis"
    fi
}

# 再適用で元に戻らないよう保存値も変更する。
restore_defaults() {
    if [ -f "$CONF_FILE" ]; then
        temporary="$CONF_FILE.tmp.$$"
        if ! awk -F= '{
            key=$1
            gsub(/[[:space:]]/, "", key)
            if (key != "max_cached_processes" && key != "max_empty_time_millis" && key != "disable_bg_tracing") print
        }
        END { print "max_cached_processes=0"; print "max_empty_time_millis=0"; print "disable_bg_tracing=0" }' "$CONF_FILE" > "$temporary" ||
            ! chmod 0644 "$temporary" || ! mv -f "$temporary" "$CONF_FILE"; then
            rm -f "$temporary"
            return 1
        fi
    else
        printf 'max_cached_processes=0\nmax_empty_time_millis=0\ndisable_bg_tracing=0\n' > "$CONF_FILE" || return 1
    fi
    restore_status=0
    set_activity_manager_override max_cached_processes 0 || { echo "cache restore failed"; restore_status=1; }
    max_empty_time_millis=0
    if apply_empty_time; then empty_time_result=APPLIED; else restore_status=1; fi
    setprop persist.traced.enable 1 && [ "$(getprop persist.traced.enable)" = 1 ] ||
        { echo "tracing restore failed"; restore_status=1; }
    [ "$restore_status" = 0 ] || return 1
    echo "cache and empty time overrides cleared, persist.traced.enable=1"
}

empty_time_result=FAILED
if [ "$REASON" = restore-stock ]; then
    restore_defaults > "$LOG_FILE" 2>&1
    status=$?
    echo "restore-stock: exit=$status" >> "$LOG_FILE"
    echo "EMPTY_TIME_RESULT=$empty_time_result"
    exit "$status"
fi

status=0
cached_result=APPLIED
zram_result=FAILED
{
    echo "=== $(date '+%Y-%m-%d %H:%M:%S') apply ($REASON) ==="
    echo "config: zram=$zram_algo swap=$vm_swappiness vfs=$vm_vfs_cache_pressure pc0=$vm_page_cluster_zero thp=$thp_madvise cached=$max_cached_processes notrace=$disable_bg_tracing ramonly=$ram_only_zram"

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

    if [ -w /sys/kernel/mm/transparent_hugepage/enabled ]; then
        if [ "$thp_madvise" = "1" ]; then
            echo madvise > /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null || true
        else
            echo always > /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null || true
        fi
        echo "thp: $(cat /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null)"
    fi

    apply_cached_limit || { cached_result=FAILED; status=1; }
    if apply_empty_time; then empty_time_result=APPLIED; else status=1; fi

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

    run_zram live || status=1
    echo "CACHE_RESULT=$cached_result"
    echo "EMPTY_TIME_RESULT=$empty_time_result"
} > "$LOG_FILE" 2>&1 || status=1
chmod 0644 "$LOG_FILE" 2>/dev/null
echo "ZRAM_RESULT=$zram_result"
echo "CACHE_RESULT=$cached_result"
echo "EMPTY_TIME_RESULT=$empty_time_result"
exit "$status"
