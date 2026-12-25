#!/system/bin/sh
MODDIR=${0%/*}

i=0
while [ "$(getprop sys.boot_completed)" != "1" ] && [ "$i" -lt 120 ]; do
    i=$((i + 1))
    sleep 1
done
if [ "$(getprop sys.boot_completed)" != "1" ]; then
    echo "boot incomplete after 120s: apply deferred" >> "$MODDIR/last_apply.log"
    exit 0
fi
sleep 10

sh "$MODDIR/apply.sh" "boot"
