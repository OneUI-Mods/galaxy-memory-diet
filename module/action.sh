#!/system/bin/sh
MODDIR=${0%/*}
sh "$MODDIR/apply.sh" "action"
apply_status=$?
cat "$MODDIR/last_apply.log"
exit "$apply_status"
