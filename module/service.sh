#!/system/bin/sh
# 起動完了後にメモリ・ZRAM・VM・トレース最適化を安全に適用する
MODDIR=${0%/*}

i=0
while [ "$(getprop sys.boot_completed)" != "1" ] && [ "$i" -lt 120 ]; do
    i=$((i + 1))
    sleep 1
done
sleep 10

sh "$MODDIR/apply.sh" "boot"
