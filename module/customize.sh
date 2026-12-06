#!/system/bin/sh
# KernelSU / Magisk インストール時の確認・権限設定・旧 service.d スクリプト移行を行う

MOD_VER=$(awk -F= '/^version=/{print $2; exit}' "$MODPATH/module.prop" 2>/dev/null)
ui_print "- Galaxy Memory Diet (${MOD_VER:-v1.0.2})"
MODEL=$(getprop ro.product.model)
SDK=$(getprop ro.build.version.sdk)
ui_print "- Device: $MODEL (API $SDK)"

# 旧スタンドアロン service.d スクリプトが存在すれば重複実行を防ぐため削除する
LEGACY_SCRIPT="/data/adb/service.d/99-zram-zstd-memdiet.sh"
if [ -f "$LEGACY_SCRIPT" ]; then
    rm -f "$LEGACY_SCRIPT" "/data/adb/service.d/.zram-zstd-memdiet.log"
    ui_print "- Migrated legacy $LEGACY_SCRIPT to this module"
fi

set_perm_recursive "$MODPATH" 0 0 0755 0644
set_perm "$MODPATH/apply.sh" 0 0 0755
set_perm "$MODPATH/post-fs-data.sh" 0 0 0755
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
set_perm "$MODPATH/uninstall.sh" 0 0 0755

ui_print "- インストール完了（Galaxy Memory Diet アプリから個別設定・即時適用が可能です）"
