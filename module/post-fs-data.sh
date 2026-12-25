#!/system/bin/sh
MODDIR=${0%/*}
. "$MODDIR/common.sh" || exit 1
. "$MODDIR/zram.sh" || exit 1
EARLY_LOG="$MODDIR/early_zram.log"

{
    echo "=== $(date '+%Y-%m-%d %H:%M:%S') post-fs-data ==="
    acquire_lock 0 || exit 1
    check_removal || exit 1
    read_config || exit 1
    run_zram early
} > "$EARLY_LOG" 2>&1
status=$?
chmod 0644 "$EARLY_LOG" 2>/dev/null
exit "$status"
