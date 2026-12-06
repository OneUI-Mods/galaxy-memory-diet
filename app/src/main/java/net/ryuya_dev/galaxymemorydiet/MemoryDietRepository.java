package net.ryuya_dev.galaxymemorydiet;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * KernelSU モジュールと端末メモリ状態の読み書きを担うリポジトリ。
 */
public final class MemoryDietRepository {

    public static final String MOD_DIR = "/data/adb/modules/galaxy_memory_diet";
    public static final String MOD_UPDATE_DIR = "/data/adb/modules_update/galaxy_memory_diet";
    public static final String CONF_DIR = "/data/adb/galaxy_memory_diet";
    public static final String CONF_FILE = CONF_DIR + "/config.conf";

    private static final Pattern SAFE_REASON_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{1,32}$");

    private static final String MARKER_BEGIN_CONF = "===BEGIN_CONF===";
    private static final String MARKER_END_CONF = "===END_CONF===";
    private static final String MARKER_BEGIN_LOG = "===BEGIN_LOG===";
    private static final String MARKER_END_LOG = "===END_LOG===";

    /**
     * 端末のメモリ・モジュール状態のスナップショット。
     */
    public static final class DeviceSnapshot {
        public final boolean hasRoot;
        public final boolean moduleInstalled;
        public final boolean moduleDisabled;
        public final boolean pendingReboot;
        public final String moduleVersion;
        public final long memTotalKb;
        public final long memAvailableKb;
        public final long slabKb;
        public final long slabReclaimableKb;
        public final long pageTablesKb;
        public final long anonHugePagesKb;
        public final String zramActiveAlgo;
        public final Set<String> zramSupportedAlgos;
        public final long zramOrigBytes;
        public final long zramComprBytes;
        public final long zramMemUsedBytes;
        public final String zramBackingDev;
        public final int liveSwappiness;
        public final int liveVfsCachePressure;
        public final int livePageCluster;
        public final String liveThpMode;
        public final String liveMaxCached;
        public final String liveTracedState;
        public final String liveAtraceFlags;
        public final MemoryDietConfig config;
        public final String lastApplyLog;

        public DeviceSnapshot(
                boolean hasRoot,
                boolean moduleInstalled,
                boolean moduleDisabled,
                boolean pendingReboot,
                String moduleVersion,
                long memTotalKb,
                long memAvailableKb,
                long slabKb,
                long slabReclaimableKb,
                long pageTablesKb,
                long anonHugePagesKb,
                String zramActiveAlgo,
                Set<String> zramSupportedAlgos,
                long zramOrigBytes,
                long zramComprBytes,
                long zramMemUsedBytes,
                String zramBackingDev,
                int liveSwappiness,
                int liveVfsCachePressure,
                int livePageCluster,
                String liveThpMode,
                String liveMaxCached,
                String liveTracedState,
                String liveAtraceFlags,
                MemoryDietConfig config,
                String lastApplyLog
        ) {
            this.hasRoot = hasRoot;
            this.moduleInstalled = moduleInstalled;
            this.moduleDisabled = moduleDisabled;
            this.pendingReboot = pendingReboot;
            this.moduleVersion = moduleVersion != null ? moduleVersion : "";
            this.memTotalKb = memTotalKb;
            this.memAvailableKb = memAvailableKb;
            this.slabKb = slabKb;
            this.slabReclaimableKb = slabReclaimableKb;
            this.pageTablesKb = pageTablesKb;
            this.anonHugePagesKb = anonHugePagesKb;
            this.zramActiveAlgo = zramActiveAlgo != null ? zramActiveAlgo : "";
            this.zramSupportedAlgos = zramSupportedAlgos != null
                    ? Collections.unmodifiableSet(new HashSet<>(zramSupportedAlgos))
                    : Collections.emptySet();
            this.zramOrigBytes = zramOrigBytes;
            this.zramComprBytes = zramComprBytes;
            this.zramMemUsedBytes = zramMemUsedBytes;
            this.zramBackingDev = zramBackingDev != null ? zramBackingDev : "";
            this.liveSwappiness = liveSwappiness;
            this.liveVfsCachePressure = liveVfsCachePressure;
            this.livePageCluster = livePageCluster;
            this.liveThpMode = liveThpMode != null ? liveThpMode : "";
            this.liveMaxCached = liveMaxCached != null ? liveMaxCached : "";
            this.liveTracedState = liveTracedState != null ? liveTracedState : "";
            this.liveAtraceFlags = liveAtraceFlags != null ? liveAtraceFlags : "";
            this.config = config != null ? config : MemoryDietConfig.defaults();
            this.lastApplyLog = lastApplyLog != null ? lastApplyLog : "";
        }

        /** Root 未取得時のスナップショットを返す。 */
        public static DeviceSnapshot noRoot() {
            return new DeviceSnapshot(
                    false, false, false, false, "",
                    0, 0, 0, 0, 0, 0,
                    "", Collections.emptySet(), 0, 0, 0, "",
                    -1, -1, -1, "", "", "", "",
                    MemoryDietConfig.defaults(), ""
            );
        }

        /** ZRAM 圧縮倍率（orig / compr）を返す。計測不能時は 0。 */
        public double zramRatio() {
            if (zramOrigBytes <= 0 || zramComprBytes <= 0) {
                return 0.0;
            }
            return (double) zramOrigBytes / (double) zramComprBytes;
        }
    }

    /**
     * Slab 回収操作の実行結果。
     */
    public static final class SlabDropResult {
        public final boolean success;
        public final long freedKb;
        public final long afterKb;
        public final String error;

        public SlabDropResult(boolean success, long freedKb, long afterKb, String error) {
            this.success = success;
            this.freedKb = freedKb;
            this.afterKb = afterKb;
            this.error = error != null ? error : "";
        }
    }

    /**
     * 1 回の Root シェル呼び出しでモジュール状態とライブメモリ指標をまとめて取得する。
     */
    public DeviceSnapshot loadSnapshot() {
        if (!RootShell.hasRoot()) {
            return DeviceSnapshot.noRoot();
        }

        String script = ""
                + "MOD='" + MOD_DIR + "'; "
                + "UPD='" + MOD_UPDATE_DIR + "'; "
                + "ACTIVE_DIR=''; PENDING=0; "
                + "if [ -d \"$MOD\" ]; then ACTIVE_DIR=\"$MOD\"; "
                + "elif [ -d \"$UPD\" ]; then ACTIVE_DIR=\"$UPD\"; PENDING=1; fi; "
                + "if [ -n \"$ACTIVE_DIR\" ]; then echo 'MOD_INSTALLED=1'; else echo 'MOD_INSTALLED=0'; fi; "
                + "echo \"MOD_PENDING=$PENDING\"; "
                + "if [ -n \"$ACTIVE_DIR\" ] && [ -f \"$ACTIVE_DIR/disable\" ]; then echo 'MOD_DISABLED=1'; else echo 'MOD_DISABLED=0'; fi; "
                + "if [ -n \"$ACTIVE_DIR\" ] && [ -f \"$ACTIVE_DIR/module.prop\" ]; then "
                + "  VER=$(awk -F= '/^version=/{print $2; exit}' \"$ACTIVE_DIR/module.prop\" 2>/dev/null); "
                + "  echo \"MOD_VERSION=$VER\"; "
                + "fi; "
                + "awk '/^(MemTotal|MemAvailable|Slab|SReclaimable|PageTables|AnonHugePages):/{gsub(\":\",\"\",$1); print \"MEM_\" $1 \"=\" $2}' /proc/meminfo 2>/dev/null; "
                + "if [ -r /sys/block/zram0/comp_algorithm ]; then echo \"ZRAM_COMP=$(cat /sys/block/zram0/comp_algorithm 2>/dev/null)\"; fi; "
                + "if [ -r /sys/block/zram0/mm_stat ]; then awk '{print \"ZRAM_ORIG=\" $1; print \"ZRAM_COMPR=\" $2; print \"ZRAM_MEM=\" $3}' /sys/block/zram0/mm_stat 2>/dev/null; fi; "
                + "if [ -r /sys/block/zram0/backing_dev ]; then echo \"ZRAM_BACKING=$(cat /sys/block/zram0/backing_dev 2>/dev/null)\"; fi; "
                + "echo \"VM_SWAPPINESS=$(sysctl -n vm.swappiness 2>/dev/null)\"; "
                + "echo \"VM_VFS=$(sysctl -n vm.vfs_cache_pressure 2>/dev/null)\"; "
                + "echo \"VM_PAGE_CLUSTER=$(sysctl -n vm.page-cluster 2>/dev/null)\"; "
                + "if [ -r /sys/kernel/mm/transparent_hugepage/enabled ]; then echo \"THP_RAW=$(cat /sys/kernel/mm/transparent_hugepage/enabled 2>/dev/null)\"; fi; "
                + "CACHED_CUR=$(dumpsys activity settings 2>/dev/null | awk -F= '/CUR_MAX_CACHED_PROCESSES=/{print $2; exit}'); "
                + "if [ -z \"$CACHED_CUR\" ]; then CACHED_CUR=$(device_config get activity_manager max_cached_processes 2>/dev/null); fi; "
                + "echo \"MAX_CACHED=$CACHED_CUR\"; "
                + "echo \"TRACED_SVC=$(getprop init.svc.traced 2>/dev/null)\"; "
                + "echo \"ATRACE_FLAGS=$(getprop debug.atrace.tags.enableflags 2>/dev/null)\"; "
                + "echo '" + MARKER_BEGIN_CONF + "'; "
                + "if [ -f '" + CONF_FILE + "' ]; then cat '" + CONF_FILE + "' 2>/dev/null; fi; "
                + "echo '" + MARKER_END_CONF + "'; "
                + "echo '" + MARKER_BEGIN_LOG + "'; "
                + "if [ -n \"$ACTIVE_DIR\" ] && [ -f \"$ACTIVE_DIR/last_apply.log\" ]; then tail -n 25 \"$ACTIVE_DIR/last_apply.log\" 2>/dev/null; fi; "
                + "echo '" + MARKER_END_LOG + "'";

        RootShell.Result res = RootShell.run(script, RootShell.DEFAULT_TIMEOUT_MS);
        if (!res.isSuccess()) {
            return DeviceSnapshot.noRoot();
        }
        return parseSnapshotOutput(res.stdout);
    }

    /**
     * 設定を保存し、モジュールの apply.sh を実行して即時適用する。
     */
    public RootShell.Result saveAndApply(MemoryDietConfig config, String reason) {
        String safeReason = sanitizeReason(reason);
        String serialized = config.serialize();
        String script = ""
                + "set -e; "
                + "mkdir -p '" + CONF_DIR + "'; "
                + "cat <<'GMD_EOF' > '" + CONF_FILE + ".tmp'\n"
                + serialized
                + "GMD_EOF\n"
                + "chmod 0644 '" + CONF_FILE + ".tmp'; "
                + "mv '" + CONF_FILE + ".tmp' '" + CONF_FILE + "'; "
                + resolveApplyInvocation(safeReason);
        return RootShell.run(script, RootShell.APPLY_TIMEOUT_MS);
    }

    /**
     * 現在の設定で apply.sh を再実行する。
     */
    public RootShell.Result reapplyNow() {
        String script = resolveApplyInvocation("app-reapply");
        return RootShell.run(script, RootShell.APPLY_TIMEOUT_MS);
    }

    /**
     * 不要な Slab（dentry/inode）のみを安全に解放する。
     */
    public SlabDropResult dropSlab() {
        String script = resolveApplyInvocation("drop-slab");
        RootShell.Result res = RootShell.run(script, RootShell.DEFAULT_TIMEOUT_MS);
        if (!res.isSuccess()) {
            return new SlabDropResult(false, 0L, 0L, res.errorSummary());
        }
        Map<String, String> kv = parseKeyValues(res.stdout);
        long freedKb = parseLong(kv.get("SLAB_FREED_KB"), 0L);
        long afterKb = parseLong(kv.get("SLAB_AFTER_KB"), 0L);
        return new SlabDropResult(true, freedKb, afterKb, "");
    }

    private static String resolveApplyInvocation(String safeReason) {
        return ""
                + "if [ -f '" + MOD_DIR + "/apply.sh' ]; then "
                + "  sh '" + MOD_DIR + "/apply.sh' '" + safeReason + "'; "
                + "elif [ -f '" + MOD_UPDATE_DIR + "/apply.sh' ]; then "
                + "  sh '" + MOD_UPDATE_DIR + "/apply.sh' '" + safeReason + "'; "
                + "else "
                + "  echo 'apply.sh not found' >&2; exit 127; "
                + "fi";
    }

    private static String sanitizeReason(String reason) {
        if (reason != null && SAFE_REASON_PATTERN.matcher(reason).matches()) {
            return reason;
        }
        return "app";
    }

    /**
     * シェル出力を解析して DeviceSnapshot を構築する（テスト可能）。
     */
    static DeviceSnapshot parseSnapshotOutput(String rawOutput) {
        Map<String, String> kv = new HashMap<>();
        StringBuilder confBuilder = new StringBuilder();
        StringBuilder logBuilder = new StringBuilder();

        int mode = 0; // 0: kv, 1: conf, 2: log
        String[] lines = rawOutput != null ? rawOutput.split("\\r?\\n") : new String[0];
        for (String line : lines) {
            if (MARKER_BEGIN_CONF.equals(line)) {
                mode = 1;
                continue;
            }
            if (MARKER_END_CONF.equals(line)) {
                mode = 0;
                continue;
            }
            if (MARKER_BEGIN_LOG.equals(line)) {
                mode = 2;
                continue;
            }
            if (MARKER_END_LOG.equals(line)) {
                mode = 0;
                continue;
            }
            if (mode == 1) {
                confBuilder.append(line).append('\n');
            } else if (mode == 2) {
                logBuilder.append(line).append('\n');
            } else {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    kv.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
        }

        String zramRaw = kv.getOrDefault("ZRAM_COMP", "");
        Set<String> supportedAlgos = new HashSet<>();
        String activeAlgo = parseBracketedToken(zramRaw, supportedAlgos);

        String thpRaw = kv.getOrDefault("THP_RAW", "");
        String activeThp = parseBracketedToken(thpRaw, null);

        return new DeviceSnapshot(
                true,
                "1".equals(kv.get("MOD_INSTALLED")),
                "1".equals(kv.get("MOD_DISABLED")),
                "1".equals(kv.get("MOD_PENDING")),
                kv.getOrDefault("MOD_VERSION", ""),
                parseLong(kv.get("MEM_MemTotal"), 0L),
                parseLong(kv.get("MEM_MemAvailable"), 0L),
                parseLong(kv.get("MEM_Slab"), 0L),
                parseLong(kv.get("MEM_SReclaimable"), 0L),
                parseLong(kv.get("MEM_PageTables"), 0L),
                parseLong(kv.get("MEM_AnonHugePages"), 0L),
                activeAlgo,
                supportedAlgos,
                parseLong(kv.get("ZRAM_ORIG"), 0L),
                parseLong(kv.get("ZRAM_COMPR"), 0L),
                parseLong(kv.get("ZRAM_MEM"), 0L),
                kv.getOrDefault("ZRAM_BACKING", ""),
                parseInt(kv.get("VM_SWAPPINESS"), -1),
                parseInt(kv.get("VM_VFS"), -1),
                parseInt(kv.get("VM_PAGE_CLUSTER"), -1),
                activeThp,
                kv.getOrDefault("MAX_CACHED", ""),
                kv.getOrDefault("TRACED_SVC", ""),
                kv.getOrDefault("ATRACE_FLAGS", ""),
                MemoryDietConfig.parse(confBuilder.toString()),
                logBuilder.toString().trim()
        );
    }

    /**
     * "lzo lzo-rle [lz4] zstd" のような sysfs 出力から現在値と候補集合を抽出する。
     */
    static String parseBracketedToken(String raw, Set<String> outAllTokens) {
        if (raw == null || raw.trim().isEmpty()) {
            return "";
        }
        String active = "";
        String[] tokens = raw.trim().split("\\s+");
        for (String token : tokens) {
            if (token.startsWith("[") && token.endsWith("]") && token.length() > 2) {
                String clean = token.substring(1, token.length() - 1);
                active = clean;
                if (outAllTokens != null) {
                    outAllTokens.add(clean);
                }
            } else if (!token.isEmpty() && outAllTokens != null) {
                outAllTokens.add(token);
            }
        }
        return active;
    }

    private static Map<String, String> parseKeyValues(String text) {
        Map<String, String> map = new HashMap<>();
        if (text == null) {
            return map;
        }
        for (String line : text.split("\\r?\\n")) {
            int eq = line.indexOf('=');
            if (eq > 0) {
                map.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        }
        return map;
    }

    private static long parseLong(String value, long fallback) {
        if (value == null || value.isEmpty()) {
            return fallback;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int parseInt(String value, int fallback) {
        if (value == null || value.isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
