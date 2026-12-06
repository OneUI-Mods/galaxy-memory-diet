package net.ryuya_dev.galaxymemorydiet;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Galaxy Memory Diet の設定モデル。
 * module/apply.sh のバリデーション仕様と完全に一致する制約を保持する。
 */
public final class MemoryDietConfig {

    /** 許可される ZRAM 圧縮アルゴリズム指定値。 */
    public static final Set<String> VALID_ZRAM_ALGOS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("lz4", "zstd", "lzo-rle", "lzo", "keep"))
    );

    public static final String DEFAULT_ZRAM_ALGO = "lz4";
    public static final int DEFAULT_SWAPPINESS = 60;
    public static final int DEFAULT_VFS_CACHE_PRESSURE = 150;
    public static final boolean DEFAULT_PAGE_CLUSTER_ZERO = true;
    public static final boolean DEFAULT_THP_MADVISE = true;
    public static final int DEFAULT_MAX_CACHED_PROCESSES = 48;
    public static final boolean DEFAULT_DISABLE_BG_TRACING = true;

    public static final int MIN_SWAPPINESS = 0;
    public static final int MAX_SWAPPINESS = 130;
    public static final int MIN_VFS_CACHE_PRESSURE = 0;
    public static final int MAX_VFS_CACHE_PRESSURE = 200;
    public static final int MIN_MAX_CACHED_PROCESSES = 0;
    public static final int MAX_MAX_CACHED_PROCESSES = 1026;

    public final String zramAlgo;
    public final int vmSwappiness;
    public final int vmVfsCachePressure;
    public final boolean vmPageClusterZero;
    public final boolean thpMadvise;
    public final int maxCachedProcesses;
    public final boolean disableBgTracing;

    public MemoryDietConfig(
            String zramAlgo,
            int vmSwappiness,
            int vmVfsCachePressure,
            boolean vmPageClusterZero,
            boolean thpMadvise,
            int maxCachedProcesses,
            boolean disableBgTracing
    ) {
        this.zramAlgo = isValidZramAlgo(zramAlgo) ? zramAlgo : DEFAULT_ZRAM_ALGO;
        this.vmSwappiness = clampOrDefault(vmSwappiness, MIN_SWAPPINESS, MAX_SWAPPINESS, DEFAULT_SWAPPINESS);
        this.vmVfsCachePressure = clampOrDefault(
                vmVfsCachePressure, MIN_VFS_CACHE_PRESSURE, MAX_VFS_CACHE_PRESSURE, DEFAULT_VFS_CACHE_PRESSURE);
        this.vmPageClusterZero = vmPageClusterZero;
        this.thpMadvise = thpMadvise;
        this.maxCachedProcesses = clampOrDefault(
                maxCachedProcesses, MIN_MAX_CACHED_PROCESSES, MAX_MAX_CACHED_PROCESSES, DEFAULT_MAX_CACHED_PROCESSES);
        this.disableBgTracing = disableBgTracing;
    }

    /**
     * 速度とメモリ削減のバランスを重視した既定設定を返す。
     */
    public static MemoryDietConfig defaults() {
        return new MemoryDietConfig(
                DEFAULT_ZRAM_ALGO,
                DEFAULT_SWAPPINESS,
                DEFAULT_VFS_CACHE_PRESSURE,
                DEFAULT_PAGE_CLUSTER_ZERO,
                DEFAULT_THP_MADVISE,
                DEFAULT_MAX_CACHED_PROCESSES,
                DEFAULT_DISABLE_BG_TRACING
        );
    }

    /**
     * config.conf のテキスト内容を安全にパースし、不正値は既定値へフォールバックする。
     */
    public static MemoryDietConfig parse(String rawText) {
        String zramAlgo = DEFAULT_ZRAM_ALGO;
        int swappiness = DEFAULT_SWAPPINESS;
        int vfsPressure = DEFAULT_VFS_CACHE_PRESSURE;
        boolean pageClusterZero = DEFAULT_PAGE_CLUSTER_ZERO;
        boolean thpMadvise = DEFAULT_THP_MADVISE;
        int maxCached = DEFAULT_MAX_CACHED_PROCESSES;
        boolean disableBgTracing = DEFAULT_DISABLE_BG_TRACING;

        if (rawText == null || rawText.isEmpty()) {
            return defaults();
        }

        String[] lines = rawText.split("\\r?\\n");
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            int hashIdx = line.indexOf('#');
            String clean = hashIdx >= 0 ? line.substring(0, hashIdx) : line;
            int eqIdx = clean.indexOf('=');
            if (eqIdx <= 0) {
                continue;
            }
            String key = clean.substring(0, eqIdx).replaceAll("[\\s\\r]+", "");
            String val = clean.substring(eqIdx + 1).replaceAll("[\\s\\r]+", "");
            if (key.isEmpty() || val.isEmpty()) {
                continue;
            }

            switch (key) {
                case "zram_algo":
                    if (isValidZramAlgo(val)) {
                        zramAlgo = val;
                    }
                    break;
                case "vm_swappiness": {
                    Integer parsed = parseIntInRange(val, MIN_SWAPPINESS, MAX_SWAPPINESS);
                    if (parsed != null) {
                        swappiness = parsed;
                    }
                    break;
                }
                case "vm_vfs_cache_pressure": {
                    Integer parsed = parseIntInRange(val, MIN_VFS_CACHE_PRESSURE, MAX_VFS_CACHE_PRESSURE);
                    if (parsed != null) {
                        vfsPressure = parsed;
                    }
                    break;
                }
                case "vm_page_cluster_zero":
                    if ("0".equals(val) || "1".equals(val)) {
                        pageClusterZero = "1".equals(val);
                    }
                    break;
                case "thp_madvise":
                    if ("0".equals(val) || "1".equals(val)) {
                        thpMadvise = "1".equals(val);
                    }
                    break;
                case "max_cached_processes": {
                    Integer parsed = parseIntInRange(val, MIN_MAX_CACHED_PROCESSES, MAX_MAX_CACHED_PROCESSES);
                    if (parsed != null) {
                        maxCached = parsed;
                    }
                    break;
                }
                case "disable_bg_tracing":
                    if ("0".equals(val) || "1".equals(val)) {
                        disableBgTracing = "1".equals(val);
                    }
                    break;
                default:
                    // 未知キーは無視する
                    break;
            }
        }

        return new MemoryDietConfig(
                zramAlgo,
                swappiness,
                vfsPressure,
                pageClusterZero,
                thpMadvise,
                maxCached,
                disableBgTracing
        );
    }

    /**
     * config.conf へ保存可能な key=value 形式文字列へ変換する。
     */
    public String serialize() {
        return "# Galaxy Memory Diet 設定ファイル\n"
                + "zram_algo=" + zramAlgo + "\n"
                + "vm_swappiness=" + vmSwappiness + "\n"
                + "vm_vfs_cache_pressure=" + vmVfsCachePressure + "\n"
                + "vm_page_cluster_zero=" + (vmPageClusterZero ? "1" : "0") + "\n"
                + "thp_madvise=" + (thpMadvise ? "1" : "0") + "\n"
                + "max_cached_processes=" + maxCachedProcesses + "\n"
                + "disable_bg_tracing=" + (disableBgTracing ? "1" : "0") + "\n";
    }

    public MemoryDietConfig withZramAlgo(String value) {
        return new MemoryDietConfig(value, vmSwappiness, vmVfsCachePressure,
                vmPageClusterZero, thpMadvise, maxCachedProcesses, disableBgTracing);
    }

    public MemoryDietConfig withVmSwappiness(int value) {
        return new MemoryDietConfig(zramAlgo, value, vmVfsCachePressure,
                vmPageClusterZero, thpMadvise, maxCachedProcesses, disableBgTracing);
    }

    public MemoryDietConfig withVmVfsCachePressure(int value) {
        return new MemoryDietConfig(zramAlgo, vmSwappiness, value,
                vmPageClusterZero, thpMadvise, maxCachedProcesses, disableBgTracing);
    }

    public MemoryDietConfig withVmPageClusterZero(boolean value) {
        return new MemoryDietConfig(zramAlgo, vmSwappiness, vmVfsCachePressure,
                value, thpMadvise, maxCachedProcesses, disableBgTracing);
    }

    public MemoryDietConfig withThpMadvise(boolean value) {
        return new MemoryDietConfig(zramAlgo, vmSwappiness, vmVfsCachePressure,
                vmPageClusterZero, value, maxCachedProcesses, disableBgTracing);
    }

    public MemoryDietConfig withMaxCachedProcesses(int value) {
        return new MemoryDietConfig(zramAlgo, vmSwappiness, vmVfsCachePressure,
                vmPageClusterZero, thpMadvise, value, disableBgTracing);
    }

    public MemoryDietConfig withDisableBgTracing(boolean value) {
        return new MemoryDietConfig(zramAlgo, vmSwappiness, vmVfsCachePressure,
                vmPageClusterZero, thpMadvise, maxCachedProcesses, value);
    }

    private static boolean isValidZramAlgo(String algo) {
        return algo != null && VALID_ZRAM_ALGOS.contains(algo);
    }

    private static int clampOrDefault(int value, int min, int max, int fallback) {
        return (value >= min && value <= max) ? value : fallback;
    }

    private static Integer parseIntInRange(String raw, int min, int max) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < '0' || c > '9') {
                return null;
            }
        }
        try {
            int parsed = Integer.parseInt(raw);
            return (parsed >= min && parsed <= max) ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MemoryDietConfig)) {
            return false;
        }
        MemoryDietConfig that = (MemoryDietConfig) o;
        return vmSwappiness == that.vmSwappiness
                && vmVfsCachePressure == that.vmVfsCachePressure
                && vmPageClusterZero == that.vmPageClusterZero
                && thpMadvise == that.thpMadvise
                && maxCachedProcesses == that.maxCachedProcesses
                && disableBgTracing == that.disableBgTracing
                && Objects.equals(zramAlgo, that.zramAlgo);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                zramAlgo,
                vmSwappiness,
                vmVfsCachePressure,
                vmPageClusterZero,
                thpMadvise,
                maxCachedProcesses,
                disableBgTracing
        );
    }
}
