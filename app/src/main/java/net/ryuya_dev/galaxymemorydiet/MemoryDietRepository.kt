package net.ryuya_dev.galaxymemorydiet

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * KernelSU / Magisk モジュールと端末メモリ状態の読み書きを担うリポジトリ。
 */
class MemoryDietRepository {

    enum class BundledModuleAction { NONE, INSTALL, UPDATE }

    /**
     * 端末のメモリ・モジュール状態のスナップショット。
     */
    data class DeviceSnapshot(
        val hasRoot: Boolean,
        val moduleInstalled: Boolean,
        val moduleDisabled: Boolean,
        val pendingReboot: Boolean,
        val moduleVersion: String,
        val memTotalKb: Long,
        val memAvailableKb: Long,
        val slabKb: Long,
        val slabReclaimableKb: Long,
        val pageTablesKb: Long,
        val anonHugePagesKb: Long,
        val zramActiveAlgo: String,
        val zramSupportedAlgos: Set<String>,
        val zramOrigBytes: Long,
        val zramComprBytes: Long,
        val zramMemUsedBytes: Long,
        val zramBackingDev: String,
        val liveSwappiness: Int,
        val liveVfsCachePressure: Int,
        val livePageCluster: Int,
        val liveThpMode: String,
        val liveMaxCached: String,
        val liveTracedState: String,
        val liveAtraceFlags: String,
        val config: MemoryDietConfig,
        val lastApplyLog: String,
        val moduleVersionCode: Int = 0,
        val liveMaxEmpty: String = "",
    ) {
        /** ZRAM 圧縮倍率（orig / compr）を返す。計測不能時は 0.0。 */
        fun zramRatio(): Double =
            if (zramOrigBytes > 0L && zramComprBytes > 0L) {
                zramOrigBytes.toDouble() / zramComprBytes.toDouble()
            } else {
                0.0
            }

        companion object {
            /** Root 未取得時のスナップショットを返す。 */
            fun noRoot(): DeviceSnapshot =
                DeviceSnapshot(
                    hasRoot = false,
                    moduleInstalled = false,
                    moduleDisabled = false,
                    pendingReboot = false,
                    moduleVersion = "",
                    memTotalKb = 0L,
                    memAvailableKb = 0L,
                    slabKb = 0L,
                    slabReclaimableKb = 0L,
                    pageTablesKb = 0L,
                    anonHugePagesKb = 0L,
                    zramActiveAlgo = "",
                    zramSupportedAlgos = emptySet(),
                    zramOrigBytes = 0L,
                    zramComprBytes = 0L,
                    zramMemUsedBytes = 0L,
                    zramBackingDev = "",
                    liveSwappiness = -1,
                    liveVfsCachePressure = -1,
                    livePageCluster = -1,
                    liveThpMode = "",
                    liveMaxCached = "",
                    liveTracedState = "",
                    liveAtraceFlags = "",
                    config = MemoryDietConfig.defaults(),
                    lastApplyLog = "",
                )
        }
    }

    /**
     * Slab 回収操作の実行結果。
     */
    data class SlabDropResult(
        val success: Boolean,
        val freedKb: Long,
        val afterKb: Long,
        val error: String = "",
    )

    /**
     * 1 回の Root シェル呼び出しでモジュール状態とライブメモリ指標をまとめて取得する。
     */
    fun loadSnapshot(): DeviceSnapshot {
        val script =
            """
            [ "${'$'}(id -u)" = "0" ] || exit 1
            $SELECT_MODULE_DIR
            if [ -n "${'$'}ACTIVE_DIR" ]; then echo 'MOD_INSTALLED=1'; else echo 'MOD_INSTALLED=0'; fi
            echo "MOD_PENDING=${'$'}PENDING"
            if [ -f '$MOD_DIR/disable' ] || [ -f '$MOD_UPDATE_DIR/disable' ]; then echo 'MOD_DISABLED=1'; else echo 'MOD_DISABLED=0'; fi
            if [ -n "${'$'}ACTIVE_DIR" ] && [ -f "${'$'}ACTIVE_DIR/module.prop" ]; then
              awk -F= '/^version=/{print "MOD_VERSION=" ${'$'}2} /^versionCode=/{print "MOD_VERSION_CODE=" ${'$'}2}' "${'$'}ACTIVE_DIR/module.prop" 2>/dev/null
            fi
            awk '/^(MemTotal|MemAvailable|Slab|SReclaimable|PageTables|AnonHugePages):/{gsub(":","",${'$'}1); print "MEM_" ${'$'}1 "=" ${'$'}2}' /proc/meminfo 2>/dev/null
            if [ -r /sys/block/zram0/comp_algorithm ]; then echo "ZRAM_COMP=${'$'}(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"; fi
            if [ -r /sys/block/zram0/mm_stat ]; then awk '{print "ZRAM_ORIG=" ${'$'}1; print "ZRAM_COMPR=" ${'$'}2; print "ZRAM_MEM=" ${'$'}3}' /sys/block/zram0/mm_stat 2>/dev/null; fi
            if [ -r /sys/block/zram0/backing_dev ]; then echo "ZRAM_BACKING=${'$'}(cat /sys/block/zram0/backing_dev 2>/dev/null)"; fi
            echo "VM_SWAPPINESS=${'$'}(sysctl -n vm.swappiness 2>/dev/null)"
            echo "VM_VFS=${'$'}(sysctl -n vm.vfs_cache_pressure 2>/dev/null)"
            echo "VM_PAGE_CLUSTER=${'$'}(sysctl -n vm.page-cluster 2>/dev/null)"
            if [ -r /sys/kernel/mm/transparent_hugepage/enabled ]; then echo "THP_RAW=${'$'}(cat /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null)"; fi
            if ! dumpsys activity settings 2>/dev/null | awk -F '[[:space:]]*=[[:space:]]*' '
              NF == 2 && $2 ~ /^-?[0-9]+[[:space:]]*$/ {
                if ($1 ~ /^[[:space:]]*CUR_MAX_CACHED_PROCESSES$/) { print "MAX_CACHED=" ($2 + 0); found = 1 }
                if ($1 ~ /^[[:space:]]*CUR_MAX_EMPTY_PROCESSES$/) print "MAX_EMPTY=" ($2 + 0)
              }
              END { exit !found }
            '; then
              echo "MAX_CACHED=${'$'}(device_config get activity_manager max_cached_processes 2>/dev/null)"
            fi
            echo "TRACED_SVC=${'$'}(getprop init.svc.traced 2>/dev/null)"
            echo "ATRACE_FLAGS=${'$'}(getprop debug.atrace.tags.enableflags 2>/dev/null)"
            echo '$MARKER_BEGIN_CONF'
            if [ -f '$CONF_FILE' ]; then cat '$CONF_FILE' 2>/dev/null; fi
            echo '$MARKER_END_CONF'
            echo '$MARKER_BEGIN_LOG'
            if [ -n "${'$'}ACTIVE_DIR" ] && [ -f "${'$'}ACTIVE_DIR/early_zram.log" ]; then cat "${'$'}ACTIVE_DIR/early_zram.log" 2>/dev/null; fi
            if [ -n "${'$'}ACTIVE_DIR" ] && [ -f "${'$'}ACTIVE_DIR/last_apply.log" ]; then tail -n 25 "${'$'}ACTIVE_DIR/last_apply.log" 2>/dev/null; fi
            echo '$MARKER_END_LOG'
            """.trimIndent()

        val result = RootShell.run(script, RootShell.DEFAULT_TIMEOUT_MS)
        if (!result.isSuccess) {
            return DeviceSnapshot.noRoot()
        }
        return parseSnapshotOutput(result.stdout)
    }

    /** 内蔵 ZIP を導入し、再起動を待たずに新しいスクリプトで設定を適用する。 */
    fun installBundledModule(context: Context): RootShell.Result {
        val installDir = File(context.cacheDir, "module-install")
        val archive = File(installDir, "${BuildConfig.BUNDLED_MODULE_ID}.zip")
        return try {
            installDir.mkdirs()
            context.assets.open("module/${archive.name}").use { input ->
                archive.outputStream().use { output -> input.copyTo(output) }
            }
            val result = RootShell.run(installScript(archive), 60_000L)
            if (result.timedOut) {
                // su の強制終了で終了時のトラップが実行されなかった場合にも削除する。
                RootShell.run("rm -f '$INSTALL_ZIP'", 5_000L)
            }
            result
        } catch (e: IOException) {
            RootShell.Result(-1, "", e.message ?: e.toString(), timedOut = false)
        } finally {
            archive.delete()
            installDir.delete()
        }
    }

    /**
     * 設定を保存し、モジュールの apply.sh を実行して即時適用する。
     */
    fun saveAndApply(config: MemoryDietConfig, reason: String): RootShell.Result {
        val safeReason = sanitizeReason(reason)
        val serialized = config.serialize()
        val script = buildString {
            append("set -e\n")
            append("mkdir -p '").append(CONF_DIR).append("'\n")
            append("cat <<'GMD_EOF' > '").append(CONF_FILE).append(".tmp'\n")
            append(serialized)
            append("GMD_EOF\n")
            append("chmod 0644 '").append(CONF_FILE).append(".tmp'\n")
            append("mv '").append(CONF_FILE).append(".tmp' '").append(CONF_FILE).append("'\n")
            append(resolveApplyInvocation(safeReason)).append('\n')
        }
        return RootShell.run(script, RootShell.APPLY_TIMEOUT_MS)
    }

    /**
     * 現在の設定で apply.sh を再実行する。
     */
    fun reapplyNow(): RootShell.Result =
        RootShell.run(resolveApplyInvocation("app-reapply"), RootShell.APPLY_TIMEOUT_MS)

    /**
     * 不要な Slab（dentry/inode）のみを安全に解放する。
     */
    fun dropSlab(): SlabDropResult {
        val result =
            RootShell.run(resolveApplyInvocation("drop-slab"), RootShell.DEFAULT_TIMEOUT_MS)
        if (!result.isSuccess) {
            return SlabDropResult(success = false, freedKb = 0L, afterKb = 0L, error = result.errorSummary())
        }
        val kv = parseKeyValues(result.stdout)
        return SlabDropResult(
            success = true,
            freedKb = kv["SLAB_FREED_KB"]?.toLongOrNull() ?: 0L,
            afterKb = kv["SLAB_AFTER_KB"]?.toLongOrNull() ?: 0L,
        )
    }

    companion object {
        const val MOD_DIR = "/data/adb/modules/${BuildConfig.BUNDLED_MODULE_ID}"
        const val MOD_UPDATE_DIR = "/data/adb/modules_update/${BuildConfig.BUNDLED_MODULE_ID}"
        private const val INSTALL_ZIP = "/data/local/tmp/gmd_module_install.zip"
        const val CONF_DIR = "/data/adb/galaxy_memory_diet"
        const val CONF_FILE = "$CONF_DIR/config.conf"

        private val SAFE_REASON_REGEX = Regex("^[a-zA-Z0-9_-]{1,32}$")

        private const val MARKER_BEGIN_CONF = "===BEGIN_CONF==="
        private const val MARKER_END_CONF = "===END_CONF==="
        private const val MARKER_BEGIN_LOG = "===BEGIN_LOG==="
        private const val MARKER_END_LOG = "===END_LOG==="

        /** 無効化中のモジュールと内蔵版より新しいモジュールは変更しない。 */
        fun determineBundledModuleAction(
            snapshot: DeviceSnapshot,
            bundledVersionCode: Int,
        ): BundledModuleAction =
            when {
                !snapshot.hasRoot -> BundledModuleAction.NONE
                !snapshot.moduleInstalled -> BundledModuleAction.INSTALL
                !snapshot.moduleDisabled && snapshot.moduleVersionCode < bundledVersionCode ->
                    BundledModuleAction.UPDATE
                else -> BundledModuleAction.NONE
            }

        // 再起動前は旧版も残るため、状態取得とすべての適用処理で更新先を優先する。
        private val SELECT_MODULE_DIR =
            """
            ACTIVE_DIR=''
            PENDING=0
            if [ -d '$MOD_UPDATE_DIR' ]; then
              ACTIVE_DIR='$MOD_UPDATE_DIR'
              PENDING=1
            elif [ -d '$MOD_DIR' ]; then
              ACTIVE_DIR='$MOD_DIR'
            fi
            """.trimIndent()

        private fun resolveApplyInvocation(safeReason: String): String =
            $$"""
            $$SELECT_MODULE_DIR
            if [ -z "$ACTIVE_DIR" ] || [ ! -f "$ACTIVE_DIR/apply.sh" ]; then
              echo 'apply.sh not found' >&2
              exit 127
            fi
            sh "$ACTIVE_DIR/apply.sh" '$$safeReason'
            """.trimIndent()

        private fun installScript(archive: File): String =
            $$"""
            set -e
            ZIP='$$INSTALL_ZIP'
            trap 'rm -f "$ZIP"' EXIT
            trap 'exit 1' HUP INT TERM
            rm -f "$ZIP"
            (umask 077; set -C; cat '$${archive.absolutePath}' > "$ZIP")
            chmod 0600 "$ZIP"
            if [ -x /data/adb/ksud ]; then
              /data/adb/ksud module install "$ZIP"
            elif [ -x /data/adb/ksu/bin/ksud ]; then
              /data/adb/ksu/bin/ksud module install "$ZIP"
            elif [ -x /data/adb/apd ]; then
              /data/adb/apd module install "$ZIP"
            elif [ -x /data/adb/ap/bin/apd ]; then
              /data/adb/ap/bin/apd module install "$ZIP"
            elif command -v magisk >/dev/null 2>&1; then
              magisk --install-module "$ZIP"
            elif [ -x /data/adb/magisk/magisk ]; then
              /data/adb/magisk/magisk --install-module "$ZIP"
            else
              echo 'KernelSU / APatch / Magisk installer not found' >&2
              exit 127
            fi
            $$SELECT_MODULE_DIR
            if [ -z "$ACTIVE_DIR" ] || ! grep -qx 'versionCode=$${BuildConfig.BUNDLED_MODULE_VERSION_CODE}' "$ACTIVE_DIR/module.prop"; then
              echo 'Installed module version mismatch' >&2
              exit 1
            fi
            sh "$ACTIVE_DIR/apply.sh" "app-module-update"
            """.trimIndent()

        private fun sanitizeReason(reason: String?): String =
            if (reason != null && SAFE_REASON_REGEX.matches(reason)) reason else "app"

        /**
         * シェル出力を解析して DeviceSnapshot を構築する（テスト可能）。
         */
        internal fun parseSnapshotOutput(rawOutput: String?): DeviceSnapshot {
            val kv = HashMap<String, String>()
            val confBuilder = StringBuilder()
            val logBuilder = StringBuilder()

            var mode = 0 // 0: 状態、1: 設定、2: ログ
            for (line in (rawOutput ?: "").lineSequence()) {
                when (line) {
                    MARKER_BEGIN_CONF -> mode = 1
                    MARKER_END_CONF -> mode = 0
                    MARKER_BEGIN_LOG -> mode = 2
                    MARKER_END_LOG -> mode = 0
                    else ->
                        when (mode) {
                            1 -> confBuilder.append(line).append('\n')
                            2 -> logBuilder.append(line).append('\n')
                            else -> {
                                val eq = line.indexOf('=')
                                if (eq > 0) {
                                    kv[line.substring(0, eq).trim()] =
                                        line.substring(eq + 1).trim()
                                }
                            }
                        }
                }
            }

            val supportedAlgos = LinkedHashSet<String>()
            val activeAlgo = parseBracketedToken(kv["ZRAM_COMP"], supportedAlgos)
            val activeThp = parseBracketedToken(kv["THP_RAW"], null)

            return DeviceSnapshot(
                hasRoot = true,
                moduleInstalled = kv["MOD_INSTALLED"] == "1",
                moduleDisabled = kv["MOD_DISABLED"] == "1",
                pendingReboot = kv["MOD_PENDING"] == "1",
                moduleVersion = kv["MOD_VERSION"].orEmpty(),
                moduleVersionCode = kv["MOD_VERSION_CODE"]?.toIntOrNull() ?: 0,
                memTotalKb = kv["MEM_MemTotal"]?.toLongOrNull() ?: 0L,
                memAvailableKb = kv["MEM_MemAvailable"]?.toLongOrNull() ?: 0L,
                slabKb = kv["MEM_Slab"]?.toLongOrNull() ?: 0L,
                slabReclaimableKb = kv["MEM_SReclaimable"]?.toLongOrNull() ?: 0L,
                pageTablesKb = kv["MEM_PageTables"]?.toLongOrNull() ?: 0L,
                anonHugePagesKb = kv["MEM_AnonHugePages"]?.toLongOrNull() ?: 0L,
                zramActiveAlgo = activeAlgo,
                zramSupportedAlgos = supportedAlgos,
                zramOrigBytes = kv["ZRAM_ORIG"]?.toLongOrNull() ?: 0L,
                zramComprBytes = kv["ZRAM_COMPR"]?.toLongOrNull() ?: 0L,
                zramMemUsedBytes = kv["ZRAM_MEM"]?.toLongOrNull() ?: 0L,
                zramBackingDev = kv["ZRAM_BACKING"].orEmpty(),
                liveSwappiness = kv["VM_SWAPPINESS"]?.toIntOrNull() ?: -1,
                liveVfsCachePressure = kv["VM_VFS"]?.toIntOrNull() ?: -1,
                livePageCluster = kv["VM_PAGE_CLUSTER"]?.toIntOrNull() ?: -1,
                liveThpMode = activeThp,
                liveMaxCached = kv["MAX_CACHED"].orEmpty(),
                liveMaxEmpty = kv["MAX_EMPTY"].orEmpty(),
                liveTracedState = kv["TRACED_SVC"].orEmpty(),
                liveAtraceFlags = kv["ATRACE_FLAGS"].orEmpty(),
                config = MemoryDietConfig.parse(confBuilder.toString()),
                lastApplyLog = logBuilder.toString().trim(),
            )
        }

        /**
         * "lzo lzo-rle [lz4] zstd" のような sysfs 出力から現在値と候補集合を抽出する。
         */
        internal fun parseBracketedToken(raw: String?, outAllTokens: MutableSet<String>?): String {
            if (raw.isNullOrBlank()) return ""
            var active = ""
            for (token in raw.trim().split(Regex("\\s+"))) {
                if (token.startsWith('[') && token.endsWith(']') && token.length > 2) {
                    val clean = token.substring(1, token.length - 1)
                    active = clean
                    outAllTokens?.add(clean)
                } else if (token.isNotEmpty()) {
                    outAllTokens?.add(token)
                }
            }
            return active
        }

        private fun parseKeyValues(text: String?): Map<String, String> {
            if (text.isNullOrEmpty()) return emptyMap()
            val map = HashMap<String, String>()
            for (line in text.lineSequence()) {
                val eq = line.indexOf('=')
                if (eq > 0) {
                    map[line.substring(0, eq).trim()] = line.substring(eq + 1).trim()
                }
            }
            return map
        }
    }
}
