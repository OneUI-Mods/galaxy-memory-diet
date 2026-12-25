#!/system/bin/sh
# 起動初期のため Android サービスを呼ばない。
MODDIR=${0%/*}
. "$MODDIR/common.sh" || exit 1
acquire_lock 0 || exit 1
rm -f "$CONF_FILE" "$CONF_DIR/.migrated_max_cached_stock_v108"
