package net.ryuya_dev.galaxymemorydiet;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * MemoryDietConfig と MemoryDietRepository のパーサ検証用ユニットテスト。
 */
public class MemoryDietConfigTest {

    @Test
    public void defaults_matchRecommendedProfile() {
        MemoryDietConfig cfg = MemoryDietConfig.defaults();
        assertEquals("lz4", cfg.zramAlgo);
        assertEquals(60, cfg.vmSwappiness);
        assertEquals(150, cfg.vmVfsCachePressure);
        assertTrue(cfg.vmPageClusterZero);
        assertTrue(cfg.thpMadvise);
        assertEquals(48, cfg.maxCachedProcesses);
        assertTrue(cfg.disableBgTracing);
    }

    @Test
    public void parse_validConfigWithCommentsAndWhitespace() {
        String raw = ""
                + "# comment line\n"
                + "  zram_algo = zstd # high ratio\n"
                + "vm_swappiness=80\r\n"
                + "vm_vfs_cache_pressure = 180\n"
                + "vm_page_cluster_zero=0\n"
                + "thp_madvise=0\n"
                + "max_cached_processes=64\n"
                + "disable_bg_tracing=0\n";

        MemoryDietConfig cfg = MemoryDietConfig.parse(raw);
        assertEquals("zstd", cfg.zramAlgo);
        assertEquals(80, cfg.vmSwappiness);
        assertEquals(180, cfg.vmVfsCachePressure);
        assertFalse(cfg.vmPageClusterZero);
        assertFalse(cfg.thpMadvise);
        assertEquals(64, cfg.maxCachedProcesses);
        assertFalse(cfg.disableBgTracing);
    }

    @Test
    public void parse_invalidAndOutOfRangeValuesFallbackToDefaults() {
        String raw = ""
                + "zram_algo=lz4;rm -rf /\n"
                + "vm_swappiness=999\n"
                + "vm_vfs_cache_pressure=-5\n"
                + "vm_page_cluster_zero=2\n"
                + "thp_madvise=yes\n"
                + "max_cached_processes=9999\n"
                + "disable_bg_tracing=true\n";

        MemoryDietConfig cfg = MemoryDietConfig.parse(raw);
        assertEquals(MemoryDietConfig.defaults(), cfg);
    }

    @Test
    public void serializeAndParse_roundTripIsExact() {
        MemoryDietConfig original = new MemoryDietConfig(
                "lzo-rle", 40, 130, false, true, 0, false
        );
        MemoryDietConfig parsed = MemoryDietConfig.parse(original.serialize());
        assertEquals(original, parsed);
    }

    @Test
    public void parseBracketedToken_extractsActiveAndSupported() {
        Set<String> supported = new HashSet<>();
        String active = MemoryDietRepository.parseBracketedToken("lzo lzo-rle [lz4] zstd", supported);
        assertEquals("lz4", active);
        assertEquals(4, supported.size());
        assertTrue(supported.contains("lz4"));
        assertTrue(supported.contains("zstd"));
        assertTrue(supported.contains("lzo-rle"));
    }

    @Test
    public void parseSnapshotOutput_parsesMetricsConfigAndLog() {
        String sample = ""
                + "MOD_INSTALLED=1\n"
                + "MOD_PENDING=0\n"
                + "MOD_DISABLED=0\n"
                + "MOD_VERSION=v1.0.0\n"
                + "MEM_MemTotal=15395348\n"
                + "MEM_MemAvailable=7800000\n"
                + "MEM_Slab=420000\n"
                + "MEM_SReclaimable=120000\n"
                + "MEM_PageTables=110000\n"
                + "MEM_AnonHugePages=4096\n"
                + "ZRAM_COMP=lzo lzo-rle [lz4] zstd\n"
                + "ZRAM_ORIG=3000000000\n"
                + "ZRAM_COMPR=1000000000\n"
                + "ZRAM_MEM=1048576000\n"
                + "ZRAM_BACKING=/dev/block/sda\n"
                + "VM_SWAPPINESS=60\n"
                + "VM_VFS=150\n"
                + "VM_PAGE_CLUSTER=0\n"
                + "THP_RAW=always [madvise] never\n"
                + "MAX_CACHED=48\n"
                + "TRACED_SVC=stopped\n"
                + "ATRACE_FLAGS=0\n"
                + "===BEGIN_CONF===\n"
                + "zram_algo=lz4\n"
                + "vm_swappiness=60\n"
                + "max_cached_processes=48\n"
                + "===END_CONF===\n"
                + "===BEGIN_LOG===\n"
                + "=== 2026-12-06 21:00:00 apply (boot) ===\n"
                + "zram0: already [lz4]\n"
                + "===END_LOG===\n";

        MemoryDietRepository.DeviceSnapshot snap = MemoryDietRepository.parseSnapshotOutput(sample);
        assertTrue(snap.hasRoot);
        assertTrue(snap.moduleInstalled);
        assertFalse(snap.moduleDisabled);
        assertEquals("v1.0.0", snap.moduleVersion);
        assertEquals("lz4", snap.zramActiveAlgo);
        assertEquals(3.0, snap.zramRatio(), 0.01);
        assertEquals("madvise", snap.liveThpMode);
        assertEquals(60, snap.liveSwappiness);
        assertEquals("48", snap.liveMaxCached);
        assertEquals("stopped", snap.liveTracedState);
        assertTrue(snap.lastApplyLog.contains("zram0: already [lz4]"));
    }
}
