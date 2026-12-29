package net.ryuya_dev.galaxymemorydiet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MemoryDietConfig と MemoryDietRepository のパーサ検証用ユニットテスト。
 */
class MemoryDietConfigTest {

    @Test
    fun defaults_matchRecommendedProfile() {
        val cfg = MemoryDietConfig.defaults()
        assertEquals("lz4", cfg.zramAlgo)
        assertEquals(60, cfg.vmSwappiness)
        assertEquals(150, cfg.vmVfsCachePressure)
        assertTrue(cfg.vmPageClusterZero)
        assertTrue(cfg.thpMadvise)
        assertEquals(0, cfg.maxCachedProcesses)
        assertEquals(0L, cfg.maxEmptyTimeMillis)
        assertTrue(cfg.disableBgTracing)
        assertFalse(cfg.ramOnlyZram)
    }

    @Test
    fun parse_validConfigWithCommentsAndWhitespace() {
        val raw =
            """
            # コメント行
              zram_algo = zstd # 高圧縮
            vm_swappiness=80
            vm_vfs_cache_pressure = 180
            vm_page_cluster_zero=0
            thp_madvise=0
            max_cached_processes=64
            disable_bg_tracing=0
            ram_only_zram=1
            """.trimIndent()

        val cfg = MemoryDietConfig.parse(raw)
        assertEquals("zstd", cfg.zramAlgo)
        assertEquals(80, cfg.vmSwappiness)
        assertEquals(180, cfg.vmVfsCachePressure)
        assertFalse(cfg.vmPageClusterZero)
        assertFalse(cfg.thpMadvise)
        assertEquals(64, cfg.maxCachedProcesses)
        assertFalse(cfg.disableBgTracing)
        assertTrue(cfg.ramOnlyZram)
    }

    @Test
    fun parse_invalidAndOutOfRangeValuesFallbackToDefaults() {
        val raw =
            """
            zram_algo=lz4;rm -rf /
            vm_swappiness=999
            vm_vfs_cache_pressure=-5
            vm_page_cluster_zero=2
            thp_madvise=yes
            max_cached_processes=9999
            disable_bg_tracing=true
            """.trimIndent()

        assertEquals(MemoryDietConfig.defaults(), MemoryDietConfig.parse(raw))
    }

    @Test
    fun cachedProcessLimits_roundTripIncludingLegacyAndBoundaryValues() {
        for (limit in listOf(0, 1, 32, 48, 64, 96, 128, 256, 1026)) {
            val config = MemoryDietConfig.parse(" max_cached_processes = $limit # 手動設定")
            assertEquals(limit, config.maxCachedProcesses)
            val serialized = config.serialize()
            assertTrue("max_cached_processes=$limit" in serialized.lines())
            assertEquals(config, MemoryDietConfig.parse(serialized))
        }
    }

    @Test
    fun invalidCachedProcessLimits_fallBackToStock() {
        for (limit in listOf(-1, 1027)) {
            assertEquals(0, MemoryDietConfig.parse("max_cached_processes=$limit").maxCachedProcesses)
            assertEquals(0, MemoryDietConfig(maxCachedProcesses = limit).normalized().maxCachedProcesses)
        }
    }

    @Test
    fun emptyTime_roundTripsPresetsCustomValuesAndLongBoundaries() {
        for (millis in listOf(
            0L, 1L, 1_800_000L, 21_600_000L, 86_400_000L, 172_800_000L, 604_800_000L,
            2_147_483_648L, 3_599_999_999L, 3_600_000_000L,
        )) {
            val config = MemoryDietConfig.parse(" max_empty_time_millis = 000$millis # 手動設定")
            assertEquals(millis, config.maxEmptyTimeMillis)
            assertTrue("max_empty_time_millis=$millis" in config.serialize().lines())
            assertEquals(config, MemoryDietConfig.parse(config.serialize()))
        }
    }

    @Test
    fun emptyTime_missingMalformedOrOutOfRangeUsesStock() {
        assertEquals(0L, MemoryDietConfig.parse("max_cached_processes=64").maxEmptyTimeMillis)
        for (raw in listOf("", "-1", "+1", "1.5", "1 2", "12=", "86400000ms", "3600000001", "9".repeat(30))) {
            assertEquals(raw, 0L, MemoryDietConfig.parse("max_empty_time_millis=$raw").maxEmptyTimeMillis)
        }
        for (millis in listOf(Long.MIN_VALUE, -1L, 3_600_000_001L, Long.MAX_VALUE)) {
            val config = MemoryDietConfig(maxEmptyTimeMillis = millis)
            assertEquals(0L, config.normalized().maxEmptyTimeMillis)
            assertTrue("max_empty_time_millis=0" in config.serialize().lines())
        }
    }

    @Test
    fun serializeAndParse_roundTripIsExact() {
        val original =
            MemoryDietConfig(
                zramAlgo = "lzo-rle",
                vmSwappiness = 40,
                vmVfsCachePressure = 130,
                vmPageClusterZero = false,
                thpMadvise = true,
                maxCachedProcesses = 0,
                maxEmptyTimeMillis = 172_800_000L,
                disableBgTracing = false,
                ramOnlyZram = true,
            )
        assertEquals(original, MemoryDietConfig.parse(original.serialize()))
    }

    @Test
    fun parseBracketedToken_extractsActiveAndSupported() {
        val supported = LinkedHashSet<String>()
        val active = MemoryDietRepository.parseBracketedToken("lzo lzo-rle [lz4] zstd", supported)
        assertEquals("lz4", active)
        assertEquals(setOf("lzo", "lzo-rle", "lz4", "zstd"), supported)
    }

    @Test
    fun parseSnapshotOutput_parsesMetricsConfigAndLog() {
        val sample =
            """
            MOD_INSTALLED=1
            MOD_PENDING=0
            MOD_DISABLED=0
            MOD_VERSION=v1.0.0
            MEM_MemTotal=15395348
            MEM_MemAvailable=7800000
            MEM_Slab=420000
            MEM_PageTables=110000
            ZRAM_COMP=lzo lzo-rle [lz4] zstd
            ZRAM_ORIG=3000000000
            ZRAM_COMPR=1000000000
            ZRAM_MEM=1048576000
            VM_SWAPPINESS=60
            VM_VFS=150
            VM_PAGE_CLUSTER=0
            THP_RAW=always [madvise] never
            MAX_CACHED=48
            TRACED_SVC=stopped
            ===BEGIN_CONF===
            zram_algo=lz4
            vm_swappiness=60
            max_cached_processes=48
            ===END_CONF===
            ===BEGIN_LOG===
            === 2026-12-06 21:00:00 apply (boot) ===
            zram0: already [lz4]
            ===END_LOG===
            """.trimIndent()

        val snap = MemoryDietRepository.parseSnapshotOutput(sample)
        assertTrue(snap.hasRoot)
        assertTrue(snap.moduleInstalled)
        assertFalse(snap.moduleDisabled)
        assertEquals("v1.0.0", snap.moduleVersion)
        assertEquals("lz4", snap.zramActiveAlgo)
        assertEquals(3.0, snap.zramRatio(), 0.01)
        assertEquals("madvise", snap.liveThpMode)
        assertEquals(60, snap.liveSwappiness)
        assertEquals("48", snap.liveMaxCached)
        assertEquals("stopped", snap.liveTracedState)
        assertTrue(snap.lastApplyLog.contains("zram0: already [lz4]"))
    }

    @Test
    fun lzo_requiresItsOwnKernelToken() {
        val supported = linkedSetOf<String>()
        val active = MemoryDietRepository.parseBracketedToken("  [lzo-rle]\tlz4 ", supported)
        assertEquals("lzo-rle", active)
        assertFalse(MemoryDietConfig.supportsZramChoice("lzo", supported))
        assertTrue(MemoryDietConfig.supportsZramChoice("lzo-rle", supported))
        assertTrue(MemoryDietConfig.supportsZramChoice("keep", supported))
        assertFalse(MemoryDietConfig.supportsZramChoice("lzo-rle", setOf("lzo")))
        assertEquals("lzo", MemoryDietConfig.parse("zram_algo=lzo").zramAlgo)
        assertEquals("lzo-rle", MemoryDietConfig.parse("zram_algo=lzo-rle").zramAlgo)
    }

    @Test
    fun parse_lastValueWithoutNewline() {
        val config = MemoryDietConfig.parse("zram_algo=lzo\r\nram_only_zram = 1 # 最終行")
        assertEquals("lzo", config.zramAlgo)
        assertTrue(config.ramOnlyZram)
        assertEquals(config, MemoryDietConfig.parse(config.serialize().trimEnd()))
    }
}
