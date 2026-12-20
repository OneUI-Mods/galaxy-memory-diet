#!/system/bin/sh
# KernelSU / Magisk インストール時の確認・権限設定・旧 service.d スクリプト移行を行う

MOD_VER=$(awk -F= '/^version=/{print $2; exit}' "$MODPATH/module.prop" 2>/dev/null)
ui_print "- Galaxy Memory Diet (${MOD_VER:-v1.0.8})"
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

# 初回導入時だけ旧既定値を移行し、以後の手動設定は残す。
CONF_DIR="/data/adb/galaxy_memory_diet"
CONF_FILE="$CONF_DIR/config.conf"
MIGRATION_MARKER="$CONF_DIR/.migrated_max_cached_stock_v108"
if [ ! -e "$MIGRATION_MARKER" ]; then
    mkdir -p "$CONF_DIR" || abort "! 設定ディレクトリを作成できません"
    if [ -f "$CONF_FILE" ]; then
        old_limit='^[[:space:]]*max_cached_processes[[:space:]]*=[[:space:]]*48([[:space:]]*(#.*)?)$'
        if grep -Eq "$old_limit" "$CONF_FILE"; then
            tmp_conf=$(mktemp "$CONF_FILE.XXXXXX") || abort "! 移行用ファイルを作成できません"
            if sed -E "s/$old_limit/max_cached_processes=0\\1/" "$CONF_FILE" > "$tmp_conf" &&
                chmod 0644 "$tmp_conf" && mv -f "$tmp_conf" "$CONF_FILE"; then
                ui_print "- max_cached_processes を 48 から標準（0）に移行しました"
            else
                rm -f "$tmp_conf"
                abort "! max_cached_processes の移行に失敗しました"
            fi
        elif [ "$?" -ne 1 ]; then
            abort "! 設定ファイルを読み込めません"
        fi
    fi
    touch "$MIGRATION_MARKER" || abort "! 設定の移行完了を記録できません"
fi

ui_print "- インストール完了（Galaxy Memory Diet アプリから個別設定・即時適用が可能です）"
