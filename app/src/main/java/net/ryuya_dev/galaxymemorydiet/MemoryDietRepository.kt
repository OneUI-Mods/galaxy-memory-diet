package net.ryuya_dev.galaxymemorydiet

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * KernelSU / Magisk モジュールと端末メモリ状態の読み書きを担うリポジトリ。
 */
class MemoryDietRepository(
    private val execute: (String, Long) -> RootShell.Result = RootShell::run,
) {

    enum class BundledModuleAction { NONE, INSTALL, UPDATE }

    sealed interface SnapshotResult
    data class Loaded(val snapshot: DeviceSnapshot) : SnapshotResult
    enum class SnapshotError : SnapshotResult { NO_ROOT, TIMEOUT, FAILED }

    enum class ZramResult { APPLIED, DEFERRED, UNSUPPORTED, FAILED, UNCHANGED, UNKNOWN }

    data class ApplyResult(
        val command: RootShell.Result,
        val zram: ZramResult,
        val cacheReverted: Boolean,
        val cacheFailed: Boolean,
        val emptyTimeFailed: Boolean = false,
    ) {
        val success: Boolean
            get() = command.isSuccess && !cacheFailed && !emptyTimeFailed &&
                zram != ZramResult.FAILED && zram != ZramResult.UNKNOWN

        val deferredOrUnsupported: Boolean
            get() = zram == ZramResult.DEFERRED || zram == ZramResult.UNSUPPORTED
    }

    data class InstallationResult(val install: RootShell.Result, val apply: ApplyResult?)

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
        val pageTablesKb: Long,
        val zramActiveAlgo: String,
        val zramSupportedAlgos: Set<String>,
        val zramOrigBytes: Long,
        val zramComprBytes: Long,
        val zramMemUsedBytes: Long,
        val liveSwappiness: Int,
        val liveVfsCachePressure: Int,
        val livePageCluster: Int,
        val liveThpMode: String,
        val liveMaxCached: String,
        val liveTracedState: String,
        val config: MemoryDietConfig,
        val lastApplyLog: String,
        val moduleVersionCode: Int = 0,
        val liveMaxEmpty: String = "",
        val liveMaxEmptyTimeMillis: String = "",
        val moduleRemovalPending: Boolean = false,
        val updateRemovalPending: Boolean = false,
    ) {
        val removalPending: Boolean get() = moduleRemovalPending || updateRemovalPending
        val supportsEmptyTime: Boolean get() = moduleVersionCode >= EMPTY_TIME_VERSION
        val canApply: Boolean
            get() = hasRoot && moduleInstalled && !moduleDisabled && !removalPending &&
                moduleVersionCode >= RESULT_PROTOCOL_VERSION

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
                    pageTablesKb = 0L,
                    zramActiveAlgo = "",
                    zramSupportedAlgos = emptySet(),
                    zramOrigBytes = 0L,
                    zramComprBytes = 0L,
                    zramMemUsedBytes = 0L,
                    liveSwappiness = -1,
                    liveVfsCachePressure = -1,
                    livePageCluster = -1,
                    liveThpMode = "",
                    liveMaxCached = "",
                    liveTracedState = "",
                    config = MemoryDietConfig.defaults(),
                    lastApplyLog = "",
                )
        }
    }

    /**
     * Slab 回収と ZRAM の断片化解消の実行結果。
     */
    data class SlabDropResult(
        val success: Boolean,
        val freedKb: Long,
        val afterKb: Long,
        val error: String = "",
        val zramFreedKb: Long = 0L,
        val availGainedKb: Long = 0L,
    )

    /**
     * 1 回の Root シェル呼び出しでモジュール状態とライブメモリ指標をまとめて取得する。
     */
    fun loadSnapshot(): SnapshotResult {
        val script =
            """
            user_id=${'$'}(id -u) || exit 1
            [ -n "${'$'}user_id" ] || exit 1
            [ "${'$'}user_id" = "0" ] || exit ${RootShell.ROOT_DENIED}
            $SELECT_MODULE_DIR
            if [ -n "${'$'}ACTIVE_DIR" ]; then echo 'MOD_INSTALLED=1'; else echo 'MOD_INSTALLED=0'; fi
            echo "MOD_PENDING=${'$'}PENDING"
            if [ -e '$MOD_DIR/remove' ]; then echo 'MOD_REMOVE=1'; else echo 'MOD_REMOVE=0'; fi
            if [ -e '$MOD_UPDATE_DIR/remove' ]; then echo 'UPDATE_REMOVE=1'; else echo 'UPDATE_REMOVE=0'; fi
            if [ -f '$MOD_DIR/disable' ] || [ -f '$MOD_UPDATE_DIR/disable' ]; then echo 'MOD_DISABLED=1'; else echo 'MOD_DISABLED=0'; fi
            if [ -n "${'$'}ACTIVE_DIR" ] && [ -f "${'$'}ACTIVE_DIR/module.prop" ]; then
              awk -F= '/^version=/{print "MOD_VERSION=" ${'$'}2} /^versionCode=/{print "MOD_VERSION_CODE=" ${'$'}2}' "${'$'}ACTIVE_DIR/module.prop" 2>/dev/null
            fi
            awk '/^(MemTotal|MemAvailable|Slab|PageTables):/{gsub(":","",${'$'}1); print "MEM_" ${'$'}1 "=" ${'$'}2}' /proc/meminfo 2>/dev/null
            if [ -r /sys/block/zram0/comp_algorithm ]; then echo "ZRAM_COMP=${'$'}(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"; fi
            if [ -r /sys/block/zram0/mm_stat ]; then awk '{print "ZRAM_ORIG=" ${'$'}1; print "ZRAM_COMPR=" ${'$'}2; print "ZRAM_MEM=" ${'$'}3}' /sys/block/zram0/mm_stat 2>/dev/null; fi
            echo "VM_SWAPPINESS=${'$'}(sysctl -n vm.swappiness 2>/dev/null)"
            echo "VM_VFS=${'$'}(sysctl -n vm.vfs_cache_pressure 2>/dev/null)"
            echo "VM_PAGE_CLUSTER=${'$'}(sysctl -n vm.page-cluster 2>/dev/null)"
            if [ -r /sys/kernel/mm/transparent_hugepage/enabled ]; then echo "THP_RAW=${'$'}(cat /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null)"; fi
            limits=${'$'}(dumpsys activity settings 2>/dev/null | awk -F '[[:space:]]*=[[:space:]]*' '
              NF == 2 && $2 ~ /^-?[0-9]+[[:space:]]*$/ {
                if ($1 ~ /^[[:space:]]*CUR_MAX_CACHED_PROCESSES$/) print "MAX_CACHED=" ($2 + 0)
                if ($1 ~ /^[[:space:]]*CUR_MAX_EMPTY_PROCESSES$/) print "MAX_EMPTY=" ($2 + 0)
                if ($1 ~ /^[[:space:]]*max_empty_time_millis$/ && $2 >= 0) printf "MAX_EMPTY_TIME_MS=%.0f\n", $2
              }
            ')
            printf '%s\n' "${'$'}limits"
            case "${'$'}limits" in
              *MAX_CACHED=*) ;;
              *) echo "MAX_CACHED=${'$'}(device_config get activity_manager max_cached_processes 2>/dev/null)" ;;
            esac
            case "${'$'}limits" in
              *MAX_EMPTY_TIME_MS=*) ;;
              *) echo "MAX_EMPTY_TIME_MS=${'$'}(device_config get activity_manager max_empty_time_millis 2>/dev/null)" ;;
            esac
            echo "TRACED_SVC=${'$'}(getprop init.svc.traced 2>/dev/null)"
            printf '\n%s\n' '$MARKER_BEGIN_CONF'
            if [ -f '$CONF_FILE' ]; then cat '$CONF_FILE' || exit 1; fi
            printf '\n%s\n' '$MARKER_END_CONF'
            printf '\n%s\n' '$MARKER_BEGIN_LOG'
            if [ -n "${'$'}ACTIVE_DIR" ] && [ -f "${'$'}ACTIVE_DIR/early_zram.log" ]; then cat "${'$'}ACTIVE_DIR/early_zram.log" 2>/dev/null; fi
            if [ -n "${'$'}ACTIVE_DIR" ] && [ -f "${'$'}ACTIVE_DIR/last_apply.log" ]; then
              printf '\n'
              tail -n 25 "${'$'}ACTIVE_DIR/last_apply.log" 2>/dev/null
            fi
            printf '\n%s\n' '$MARKER_END_LOG'
            """.trimIndent()

        return parseSnapshotResult(execute(script, RootShell.DEFAULT_TIMEOUT_MS))
    }

    /** 導入済みかどうかは、後続の設定適用の成否とは独立して返す。 */
    fun installBundledModule(context: Context): InstallationResult {
        val install = installArchive(context)
        val apply = if (install.isSuccess) runApply("app-module-update") else null
        return InstallationResult(install, apply)
    }

    private fun installArchive(context: Context): RootShell.Result {
        val installDir = File(context.cacheDir, "module-install")
        val archive = File(installDir, "${BuildConfig.BUNDLED_MODULE_ID}.zip")
        return try {
            installDir.mkdirs()
            context.assets.open("module/${archive.name}").use { input ->
                archive.outputStream().use { output -> input.copyTo(output) }
            }
            val result = execute(installScript(archive), 60_000L)
            if (result.timedOut) {
                // su の強制終了で終了時のトラップが実行されなかった場合にも削除する。
                if (!execute("rm -f '$INSTALL_ZIP'", 5_000L).isSuccess) {
                    return result.copy(stderr = "timeout: failed to remove temporary ZIP")
                }
            }
            result
        } catch (e: IOException) {
            RootShell.Result(-1, "", e.message ?: e.toString(), timedOut = false)
        } finally {
            archive.delete()
            installDir.delete()
        }
    }

    /** 設定ファイルの置換もモジュール側の共通ロック内で行う。 */
    fun saveAndApply(config: MemoryDietConfig, reason: String): ApplyResult =
        runApply(sanitizeReason(reason), config)

    fun reapplyNow(): ApplyResult = runApply("app-reapply")

    private fun runApply(reason: String, config: MemoryDietConfig? = null): ApplyResult {
        val script = buildString {
            append(resolveApplyInvocation(reason))
            if (config != null) {
                append(" save <<'GMD_EOF'\n")
                append(config.serialize())
                append("GMD_EOF\n")
            }
        }
        return parseApplyResult(execute(script, RootShell.APPLY_TIMEOUT_MS))
    }

    /** Android サービスの利用可能な時点で、永続設定の復元と読み戻しを行う。 */
    fun restoreDefaults(): RootShell.Result =
        execute(resolveApplyInvocation("restore-stock"), RootShell.APPLY_TIMEOUT_MS)

    /**
     * 不要な Slab（dentry/inode）を解放し、対応端末では ZRAM の断片化も解消する。
     */
    fun dropSlab(): SlabDropResult {
        val result =
            execute(resolveApplyInvocation("drop-slab"), RootShell.DEFAULT_TIMEOUT_MS)
        if (!result.isSuccess) {
            return SlabDropResult(success = false, freedKb = 0L, afterKb = 0L, error = result.errorSummary())
        }
        val kv = parseKeyValues(result.stdout)
        fun nonNegativeKb(key: String) = kv[key]?.toLongOrNull()?.takeIf { it >= 0L }
        val before = nonNegativeKb("AVAIL_BEFORE_KB")
        val after = nonNegativeKb("AVAIL_AFTER_KB")
        return SlabDropResult(
            success = true,
            freedKb = kv["SLAB_FREED_KB"]?.toLongOrNull() ?: 0L,
            afterKb = nonNegativeKb("SLAB_AFTER_KB") ?: 0L,
            zramFreedKb = nonNegativeKb("ZRAM_FREED_KB") ?: 0L,
            availGainedKb = if (before != null && after != null) after - before else 0L,
        )
    }

    companion object {
        const val MOD_DIR = "/data/adb/modules/${BuildConfig.BUNDLED_MODULE_ID}"
        const val MOD_UPDATE_DIR = "/data/adb/modules_update/${BuildConfig.BUNDLED_MODULE_ID}"
        private const val INSTALL_ZIP = "/data/local/tmp/gmd_module_install.zip"
        const val CONF_DIR = "/data/adb/galaxy_memory_diet"
        const val CONF_FILE = "$CONF_DIR/config.conf"

        private const val RESULT_PROTOCOL_VERSION = 111
        private const val EMPTY_TIME_VERSION = 114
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
                !snapshot.hasRoot || snapshot.removalPending || snapshot.moduleDisabled -> BundledModuleAction.NONE
                !snapshot.moduleInstalled -> BundledModuleAction.INSTALL
                snapshot.moduleVersionCode < bundledVersionCode ->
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

        // スナップショット取得後に管理アプリで削除予約された場合にも、実行直前に中止する。
        private val CHECK_REMOVAL =
            """
            if [ -e '$MOD_DIR/remove' ] || [ -e '$MOD_UPDATE_DIR/remove' ]; then
              echo 'module removal pending' >&2
              exit 1
            fi
            """.trimIndent()

        private fun resolveApplyInvocation(safeReason: String): String =
            $$"""
            $$CHECK_REMOVAL
            $$SELECT_MODULE_DIR
            if [ -z "$ACTIVE_DIR" ] || [ ! -f "$ACTIVE_DIR/apply.sh" ]; then
              echo 'apply.sh not found' >&2
              exit 127
            fi
            version_code=$(awk -F= '/^versionCode=/{print $2; exit}' "$ACTIVE_DIR/module.prop")
            [ "$version_code" -ge $$RESULT_PROTOCOL_VERSION ] || exit 1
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
            $$CHECK_REMOVAL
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
            """.trimIndent()

        internal fun parseSnapshotResult(result: RootShell.Result): SnapshotResult =
            when {
                result.timedOut -> SnapshotError.TIMEOUT
                result.rootDenied -> SnapshotError.NO_ROOT
                !result.isSuccess || !result.stdout.trimEnd().endsWith(MARKER_END_LOG) ||
                    !result.stdout.contains("\n$MARKER_END_CONF\n") -> SnapshotError.FAILED
                else -> Loaded(parseSnapshotOutput(result.stdout))
            }

        internal fun parseApplyResult(result: RootShell.Result): ApplyResult {
            val fields = parseKeyValues(result.stdout)
            val zram = ZramResult.entries.firstOrNull { it.name == fields["ZRAM_RESULT"] }
                ?: ZramResult.UNKNOWN
            return ApplyResult(
                result,
                zram,
                cacheReverted = fields["CACHE_RESULT"] == "REVERTED",
                cacheFailed = fields["CACHE_RESULT"] == "FAILED",
                emptyTimeFailed = fields["EMPTY_TIME_RESULT"] == "FAILED",
            )
        }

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
                moduleRemovalPending = kv["MOD_REMOVE"] == "1",
                updateRemovalPending = kv["UPDATE_REMOVE"] == "1",
                pendingReboot = kv["MOD_PENDING"] == "1",
                moduleVersion = kv["MOD_VERSION"].orEmpty(),
                moduleVersionCode = kv["MOD_VERSION_CODE"]?.toIntOrNull() ?: 0,
                memTotalKb = kv["MEM_MemTotal"]?.toLongOrNull() ?: 0L,
                memAvailableKb = kv["MEM_MemAvailable"]?.toLongOrNull() ?: 0L,
                slabKb = kv["MEM_Slab"]?.toLongOrNull() ?: 0L,
                pageTablesKb = kv["MEM_PageTables"]?.toLongOrNull() ?: 0L,
                zramActiveAlgo = activeAlgo,
                zramSupportedAlgos = supportedAlgos,
                zramOrigBytes = kv["ZRAM_ORIG"]?.toLongOrNull() ?: 0L,
                zramComprBytes = kv["ZRAM_COMPR"]?.toLongOrNull() ?: 0L,
                zramMemUsedBytes = kv["ZRAM_MEM"]?.toLongOrNull() ?: 0L,
                liveSwappiness = kv["VM_SWAPPINESS"]?.toIntOrNull() ?: -1,
                liveVfsCachePressure = kv["VM_VFS"]?.toIntOrNull() ?: -1,
                livePageCluster = kv["VM_PAGE_CLUSTER"]?.toIntOrNull() ?: -1,
                liveThpMode = activeThp,
                liveMaxCached = kv["MAX_CACHED"].orEmpty(),
                liveMaxEmpty = kv["MAX_EMPTY"].orEmpty(),
                liveMaxEmptyTimeMillis = kv["MAX_EMPTY_TIME_MS"]?.toLongOrNull()
                    ?.takeIf { it >= 0L }?.toString().orEmpty(),
                liveTracedState = kv["TRACED_SVC"].orEmpty(),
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
