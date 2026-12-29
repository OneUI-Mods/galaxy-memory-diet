package net.ryuya_dev.galaxymemorydiet

/**
 * Galaxy Memory Diet の設定モデル。
 * module/apply.sh のバリデーション仕様と完全に一致する制約を保持する。
 */
data class MemoryDietConfig(
    val zramAlgo: String = DEFAULT_ZRAM_ALGO,
    val vmSwappiness: Int = DEFAULT_SWAPPINESS,
    val vmVfsCachePressure: Int = DEFAULT_VFS_CACHE_PRESSURE,
    val vmPageClusterZero: Boolean = DEFAULT_PAGE_CLUSTER_ZERO,
    val thpMadvise: Boolean = DEFAULT_THP_MADVISE,
    val maxCachedProcesses: Int = DEFAULT_MAX_CACHED_PROCESSES,
    val maxEmptyTimeMillis: Long = DEFAULT_MAX_EMPTY_TIME_MILLIS,
    val disableBgTracing: Boolean = DEFAULT_DISABLE_BG_TRACING,
    val ramOnlyZram: Boolean = DEFAULT_RAM_ONLY_ZRAM,
) {
    /**
     * 不正な値を安全域へ正規化したコピーを返す。
     */
    fun normalized(): MemoryDietConfig =
        MemoryDietConfig(
            zramAlgo = if (zramAlgo in VALID_ZRAM_ALGOS) zramAlgo else DEFAULT_ZRAM_ALGO,
            vmSwappiness =
                if (vmSwappiness in MIN_SWAPPINESS..MAX_SWAPPINESS) vmSwappiness
                else DEFAULT_SWAPPINESS,
            vmVfsCachePressure =
                if (vmVfsCachePressure in MIN_VFS_CACHE_PRESSURE..MAX_VFS_CACHE_PRESSURE) {
                    vmVfsCachePressure
                } else {
                    DEFAULT_VFS_CACHE_PRESSURE
                },
            vmPageClusterZero = vmPageClusterZero,
            thpMadvise = thpMadvise,
            maxCachedProcesses =
                if (maxCachedProcesses in MIN_MAX_CACHED_PROCESSES..MAX_MAX_CACHED_PROCESSES) {
                    maxCachedProcesses
                } else {
                    DEFAULT_MAX_CACHED_PROCESSES
                },
            maxEmptyTimeMillis = maxEmptyTimeMillis.takeIf {
                it in MIN_MAX_EMPTY_TIME_MILLIS..MAX_MAX_EMPTY_TIME_MILLIS
            } ?: DEFAULT_MAX_EMPTY_TIME_MILLIS,
            disableBgTracing = disableBgTracing,
            ramOnlyZram = ramOnlyZram,
        )

    /**
     * config.conf へ保存可能な key=value 形式文字列へ変換する。
     */
    fun serialize(): String {
        val safe = normalized()
        return buildString {
            append("# Galaxy Memory Diet 設定ファイル\n")
            append("zram_algo=").append(safe.zramAlgo).append('\n')
            append("vm_swappiness=").append(safe.vmSwappiness).append('\n')
            append("vm_vfs_cache_pressure=").append(safe.vmVfsCachePressure).append('\n')
            append("vm_page_cluster_zero=").append(if (safe.vmPageClusterZero) "1" else "0").append('\n')
            append("thp_madvise=").append(if (safe.thpMadvise) "1" else "0").append('\n')
            append("max_cached_processes=").append(safe.maxCachedProcesses).append('\n')
            append("max_empty_time_millis=").append(safe.maxEmptyTimeMillis).append('\n')
            append("disable_bg_tracing=").append(if (safe.disableBgTracing) "1" else "0").append('\n')
            append("ram_only_zram=").append(if (safe.ramOnlyZram) "1" else "0").append('\n')
        }
    }

    companion object {
        /** カーネルの候補は方式名全体で比較する。keep は方式の変更を要求しない。 */
        fun supportsZramChoice(choice: String, supported: Set<String>): Boolean =
            choice in VALID_ZRAM_ALGOS && (choice == "keep" || supported.isEmpty() || choice in supported)

        /** 許可される ZRAM 圧縮アルゴリズム指定値。 */
        val VALID_ZRAM_ALGOS: Set<String> = setOf("lz4", "zstd", "lzo-rle", "lzo", "keep")

        const val DEFAULT_ZRAM_ALGO = "lz4"
        const val DEFAULT_SWAPPINESS = 60
        const val DEFAULT_VFS_CACHE_PRESSURE = 150
        const val DEFAULT_PAGE_CLUSTER_ZERO = true
        const val DEFAULT_THP_MADVISE = true
        const val DEFAULT_MAX_CACHED_PROCESSES = 0
        const val DEFAULT_MAX_EMPTY_TIME_MILLIS = 0L
        const val DEFAULT_DISABLE_BG_TRACING = true
        const val DEFAULT_RAM_ONLY_ZRAM = false

        const val MIN_SWAPPINESS = 0
        const val MAX_SWAPPINESS = 130
        const val MIN_VFS_CACHE_PRESSURE = 0
        const val MAX_VFS_CACHE_PRESSURE = 200
        const val MIN_MAX_CACHED_PROCESSES = 0
        const val MAX_MAX_CACHED_PROCESSES = 1026
        const val MIN_MAX_EMPTY_TIME_MILLIS = 0L
        const val MAX_MAX_EMPTY_TIME_MILLIS = 3_600_000_000L

        private val WHITESPACE_REGEX = Regex("[\\s\\r]+")

        /**
         * 速度とメモリ削減のバランスを重視した既定設定を返す。
         */
        fun defaults(): MemoryDietConfig = MemoryDietConfig()

        /**
         * config.conf のテキスト内容を安全にパースし、不正値は既定値へフォールバックする。
         */
        fun parse(rawText: String?): MemoryDietConfig {
            if (rawText.isNullOrEmpty()) return defaults()

            var zramAlgo = DEFAULT_ZRAM_ALGO
            var swappiness = DEFAULT_SWAPPINESS
            var vfsPressure = DEFAULT_VFS_CACHE_PRESSURE
            var pageClusterZero = DEFAULT_PAGE_CLUSTER_ZERO
            var thpMadvise = DEFAULT_THP_MADVISE
            var maxCached = DEFAULT_MAX_CACHED_PROCESSES
            var maxEmptyTimeMillis = DEFAULT_MAX_EMPTY_TIME_MILLIS
            var disableBgTracing = DEFAULT_DISABLE_BG_TRACING
            var ramOnlyZram = DEFAULT_RAM_ONLY_ZRAM

            for (line in rawText.lineSequence()) {
                val clean = line.substringBefore('#')
                val eqIdx = clean.indexOf('=')
                if (eqIdx <= 0) continue

                val key = clean.substring(0, eqIdx).replace(WHITESPACE_REGEX, "")
                val rawValue = clean.substring(eqIdx + 1)
                val value = if (key == "max_empty_time_millis") rawValue.trim() else rawValue.replace(WHITESPACE_REGEX, "")
                if (key.isEmpty() || value.isEmpty()) continue

                when (key) {
                    "zram_algo" -> if (value in VALID_ZRAM_ALGOS) zramAlgo = value
                    "vm_swappiness" ->
                        parseIntInRange(value, MIN_SWAPPINESS, MAX_SWAPPINESS)?.let {
                            swappiness = it
                        }
                    "vm_vfs_cache_pressure" ->
                        parseIntInRange(value, MIN_VFS_CACHE_PRESSURE, MAX_VFS_CACHE_PRESSURE)
                            ?.let { vfsPressure = it }
                    "vm_page_cluster_zero" ->
                        if (value == "0" || value == "1") pageClusterZero = value == "1"
                    "thp_madvise" -> if (value == "0" || value == "1") thpMadvise = value == "1"
                    "max_cached_processes" ->
                        parseIntInRange(value, MIN_MAX_CACHED_PROCESSES, MAX_MAX_CACHED_PROCESSES)
                            ?.let { maxCached = it }
                    "max_empty_time_millis" ->
                        parseUnsignedLong(value)
                            ?.takeIf { it in MIN_MAX_EMPTY_TIME_MILLIS..MAX_MAX_EMPTY_TIME_MILLIS }
                            ?.let { maxEmptyTimeMillis = it }
                    "disable_bg_tracing" ->
                        if (value == "0" || value == "1") disableBgTracing = value == "1"
                    "ram_only_zram" ->
                        if (value == "0" || value == "1") ramOnlyZram = value == "1"
                }
            }

            return MemoryDietConfig(
                zramAlgo = zramAlgo,
                vmSwappiness = swappiness,
                vmVfsCachePressure = vfsPressure,
                vmPageClusterZero = pageClusterZero,
                thpMadvise = thpMadvise,
                maxCachedProcesses = maxCached,
                maxEmptyTimeMillis = maxEmptyTimeMillis,
                disableBgTracing = disableBgTracing,
                ramOnlyZram = ramOnlyZram,
            ).normalized()
        }

        private fun parseUnsignedLong(raw: String): Long? =
            if (raw.all { it in '0'..'9' }) raw.toLongOrNull() else null

        private fun parseIntInRange(raw: String, min: Int, max: Int): Int? =
            parseUnsignedLong(raw)?.takeIf { it in min..max }?.toInt()
    }
}
