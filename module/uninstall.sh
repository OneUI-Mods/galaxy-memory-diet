#!/system/bin/sh
# アンインストール時にキャッシュプロセス上限と Perfetto トレースを標準状態へ戻す
MODDIR=${0%/*}
rm -rf "$MODDIR/.apply.lock"

device_config delete activity_manager max_cached_processes >/dev/null 2>&1 || true
if [ -w /sys/kernel/mm/transparent_hugepage/enabled ]; then
    echo always > /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null || true
fi
setprop persist.traced.enable 1 2>/dev/null || true
start traced 2>/dev/null || true
start traced_probes 2>/dev/null || true
