package net.ryuya_dev.galaxymemorydiet

import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.BundledModuleAction
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.Companion.determineBundledModuleAction
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.Companion.parseSnapshotOutput
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.DeviceSnapshot
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.SnapshotError
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.ZramResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryDietRepositoryTest {
    private val installed = DeviceSnapshot.noRoot().copy(
        hasRoot = true,
        moduleInstalled = true,
        moduleVersionCode = 107,
    )

    @Test
    fun parseSnapshotOutput_readsBothLiveLimitsIndependentlyOfSavedConfig() {
        val snapshot = parseSnapshotOutput(
            """
            MAX_CACHED=1026
            MAX_EMPTY=512
            MAX_EMPTY_TIME_MS=3600000000
            ===BEGIN_CONF===
            max_cached_processes=64
            max_empty_time_millis=172800000
            ===END_CONF===
            ===BEGIN_LOG===
            max_cached_processes: auto-reverted to stock (requested=64 caused CUR_MAX_EMPTY_PROCESSES=2 < 8)
            ===END_LOG===
            """.trimIndent(),
        )
        assertEquals("1026", snapshot.liveMaxCached)
        assertEquals("512", snapshot.liveMaxEmpty)
        assertEquals("3600000000", snapshot.liveMaxEmptyTimeMillis)
        assertEquals(172_800_000L, snapshot.config.maxEmptyTimeMillis)
        assertEquals(64, snapshot.config.maxCachedProcesses)
    }

    @Test
    fun snapshotScript_prefersLiveTimeAndFallsBackIndependentlyOfCachedLimit() {
        fun snapshot(settings: String): DeviceSnapshot {
            val repository = MemoryDietRepository { script, timeout ->
                val mocks = """
                    id() { echo 0; }
                    sysctl() { :; }
                    getprop() { :; }
                    dumpsys() { echo '$settings'; }
                    device_config() {
                      case "$3" in
                        max_empty_time_millis) echo 172800000 ;;
                        max_cached_processes) echo 64 ;;
                      esac
                    }
                """.trimIndent()
                RootShell.execute(listOf("sh", "-c", "$mocks\n$script"), timeout)
            }
            return (repository.loadSnapshot() as MemoryDietRepository.Loaded).snapshot
        }
        val live = snapshot("  max_empty_time_millis = 3600000000 ")
        assertEquals("3600000000", live.liveMaxEmptyTimeMillis)
        assertEquals("64", live.liveMaxCached)
        val fallback = snapshot("CUR_MAX_CACHED_PROCESSES=1026\nmax_empty_time_millis=unknown")
        assertEquals("1026", fallback.liveMaxCached)
        assertEquals("172800000", fallback.liveMaxEmptyTimeMillis)
        for (value in listOf("null", "-1", "", "9223372036854775808")) {
            assertEquals("", parseSnapshotOutput("MAX_EMPTY_TIME_MS=$value").liveMaxEmptyTimeMillis)
        }
        assertEquals("", parseSnapshotOutput("").liveMaxEmptyTimeMillis)
    }

    @Test
    fun dropSlab_parsesCompactionAndSignedAvailableDelta() {
        val repository = MemoryDietRepository { script, _ ->
            assertTrue(script.contains("'drop-slab'"))
            RootShell.Result(
                0,
                "SLAB_FREED_KB=4096\nSLAB_AFTER_KB=8192\nZRAM_FREED_KB=512000\n" +
                    "AVAIL_BEFORE_KB=4294967296\nAVAIL_AFTER_KB=4295483392\n",
                "", false,
            )
        }
        val result = repository.dropSlab()
        assertTrue(result.success)
        assertEquals(4096L, result.freedKb)
        assertEquals(8192L, result.afterKb)
        assertEquals(512000L, result.zramFreedKb)
        assertEquals(516096L, result.availGainedKb)
        val decrease = MemoryDietRepository { _, _ ->
            RootShell.Result(0, "AVAIL_BEFORE_KB=4096\nAVAIL_AFTER_KB=1024", "", false)
        }.dropSlab()
        assertEquals(-3072L, decrease.availGainedKb)
    }

    @Test
    fun dropSlab_legacyIncompleteAndInvalidMeasurementsAreSafe() {
        for (extra in listOf(
            "", "AVAIL_AFTER_KB=100", "AVAIL_BEFORE_KB=200",
            "ZRAM_FREED_KB=-1\nAVAIL_BEFORE_KB=-1\nAVAIL_AFTER_KB=9223372036854775807",
            "ZRAM_FREED_KB=9223372036854775808\nAVAIL_BEFORE_KB=123\nAVAIL_AFTER_KB=bad",
        )) {
            val result = MemoryDietRepository { _, _ ->
                RootShell.Result(0, "SLAB_FREED_KB=2048\nSLAB_AFTER_KB=4096\n$extra", "", false)
            }.dropSlab()
            assertTrue(result.success)
            assertEquals(2048L, result.freedKb)
            assertEquals(0L, result.zramFreedKb)
            assertEquals(0L, result.availGainedKb)
        }
    }

    @Test
    fun emptyTimeResult_distinguishesFailureFromLegacyModule() {
        assertFalse(installed.copy(moduleVersionCode = 113).supportsEmptyTime)
        assertTrue(installed.copy(moduleVersionCode = 114).supportsEmptyTime)
        for (field in listOf("", "EMPTY_TIME_RESULT=APPLIED", "EMPTY_TIME_RESULT=FAILED")) {
            val result = MemoryDietRepository.parseApplyResult(
                RootShell.Result(0, "ZRAM_RESULT=UNCHANGED\nCACHE_RESULT=APPLIED\n$field", "", false),
            )
            assertEquals(field.endsWith("FAILED"), result.emptyTimeFailed)
            assertEquals(!result.emptyTimeFailed, result.success)
            assertFalse(result.cacheFailed)
        }
    }

    @Test
    fun compactStatusValues_keepFractionalDaysAndSmallGains() {
        assertEquals("30m", formatEmptyTime(1_800_000L))
        assertEquals("6h", formatEmptyTime(21_600_000L))
        assertEquals("2d", formatEmptyTime(172_800_000L))
        assertEquals("41.7d", formatEmptyTime(3_600_000_000L))
        assertEquals("0 MB", formatReclaimedKb(-10L))
        assertEquals("4 KB", formatReclaimedKb(4L))
        assertEquals("500 MB", formatReclaimedKb(512_000L))
    }

    @Test
    fun parseSnapshotOutput_distinguishesMissingEmptyLimitFromZero() {
        val snapshot = parseSnapshotOutput("MAX_CACHED=48")
        assertEquals("48", snapshot.liveMaxCached)
        assertEquals("", snapshot.liveMaxEmpty)
        assertEquals("", DeviceSnapshot.noRoot().liveMaxEmpty)
        assertEquals("0", parseSnapshotOutput("MAX_EMPTY=0").liveMaxEmpty)
    }

    @Test
    fun parseSnapshotOutput_pendingVersionPreventsRepeatedUpdate() {
        val snapshot = parseSnapshotOutput(
            """
            MOD_INSTALLED=1
            MOD_PENDING=1
            MOD_DISABLED=0
            MOD_VERSION=v1.0.8
            MOD_VERSION_CODE=108
            """.trimIndent(),
        )
        assertTrue(snapshot.pendingReboot)
        assertEquals("v1.0.8", snapshot.moduleVersion)
        assertEquals(108, snapshot.moduleVersionCode)
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(snapshot, 108))
    }

    @Test
    fun parseSnapshotOutput_missingOrInvalidVersionDefaultsToZero() {
        val snapshot = parseSnapshotOutput("MOD_INSTALLED=1\nMOD_PENDING=0")
        assertFalse(snapshot.pendingReboot)
        assertEquals(0, snapshot.moduleVersionCode)
        assertEquals(0, parseSnapshotOutput("MOD_VERSION_CODE=invalid").moduleVersionCode)
        assertEquals(BundledModuleAction.UPDATE, determineBundledModuleAction(snapshot, 108))
    }

    @Test
    fun noRoot_doesNotOfferInstallation() {
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(DeviceSnapshot.noRoot(), 108))
    }

    @Test
    fun missingModule_offersInstallation() {
        val snapshot = DeviceSnapshot.noRoot().copy(hasRoot = true)
        assertEquals(BundledModuleAction.INSTALL, determineBundledModuleAction(snapshot, 108))
    }

    @Test
    fun disabledModule_skipsUpdate() {
        val snapshot = installed.copy(moduleDisabled = true)
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(snapshot, 108))
    }

    @Test
    fun olderModule_updatesEvenWhenPending() {
        assertEquals(BundledModuleAction.UPDATE, determineBundledModuleAction(installed, 108))
        val pending = installed.copy(pendingReboot = true)
        assertEquals(BundledModuleAction.UPDATE, determineBundledModuleAction(pending, 108))
    }

    @Test
    fun sameOrNewerModule_skipsUpdate() {
        for (version in listOf(108, 109)) {
            val snapshot = installed.copy(moduleVersionCode = version)
            assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(snapshot, 108))
        }
    }

    @Test
    fun eitherRemovalFlagBlocksUpdatesAndManualChanges() {
        for (flag in listOf("MOD_REMOVE", "UPDATE_REMOVE")) {
            val snapshot = parseSnapshotOutput("MOD_INSTALLED=1\nMOD_VERSION_CODE=110\n$flag=1")
            assertEquals(flag == "MOD_REMOVE", snapshot.moduleRemovalPending)
            assertEquals(flag == "UPDATE_REMOVE", snapshot.updateRemovalPending)
            assertTrue(snapshot.removalPending)
            assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(snapshot, 111))
            assertFalse(snapshot.copy(moduleVersionCode = 111).canApply)
            assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(snapshot.copy(moduleInstalled = false), 111))
        }
        assertTrue(installed.copy(moduleVersionCode = 111).canApply)
    }

    @Test
    fun snapshotScriptSeparatesUnterminatedConfigAndLog() {
        val repository = MemoryDietRepository { script, _ ->
            assertTrue(script.contains("${MemoryDietRepository.MOD_DIR}/remove"))
            assertTrue(script.contains("${MemoryDietRepository.MOD_UPDATE_DIR}/remove"))
            assertTrue(script.contains("printf '\\n%s\\n' '===END_CONF==='"))
            assertTrue(script.contains("printf '\\n%s\\n' '===END_LOG==='"))
            RootShell.Result(
                0,
                "MOD_INSTALLED=1\n===BEGIN_CONF===\nzram_algo=lzo\n===END_CONF===\n" +
                    "===BEGIN_LOG===\nlast line\n===END_LOG===\n",
                "", false,
            )
        }
        val result = repository.loadSnapshot() as MemoryDietRepository.Loaded
        assertEquals("lzo", result.snapshot.config.zramAlgo)
        assertEquals("last line", result.snapshot.lastApplyLog)
    }

    @Test
    fun applyProtocolPreservesPartialFailures() {
        for (code in ZramResult.entries) {
            val command = RootShell.Result(0, "ZRAM_RESULT=$code\nCACHE_RESULT=REVERTED\n", "", false)
            val result = MemoryDietRepository.parseApplyResult(command)
            assertEquals(code, result.zram)
            assertEquals(code != ZramResult.FAILED && code != ZramResult.UNKNOWN, result.success)
            assertTrue(result.cacheReverted)
        }
        val missing = MemoryDietRepository.parseApplyResult(RootShell.Result(0, "done", "", false))
        assertEquals(ZramResult.UNKNOWN, missing.zram)
        assertFalse(missing.success)
        val failed = MemoryDietRepository.parseApplyResult(
            RootShell.Result(1, "ZRAM_RESULT=APPLIED\nCACHE_RESULT=FAILED", "", false),
        )
        assertEquals(ZramResult.APPLIED, failed.zram)
        assertTrue(failed.cacheFailed)
        assertFalse(failed.success)
    }

    @Test
    fun snapshotErrorsAreDistinctAndKeepLastKnownState() {
        val command = RootShell.Result(-1, "", "io error", false)
        assertEquals(SnapshotError.NO_ROOT, MemoryDietRepository.parseSnapshotResult(command.copy(exitCode = 77)))
        assertEquals(SnapshotError.TIMEOUT, MemoryDietRepository.parseSnapshotResult(command.copy(timedOut = true)))
        assertEquals(SnapshotError.FAILED, MemoryDietRepository.parseSnapshotResult(command))
        assertEquals(SnapshotError.FAILED, MemoryDietRepository.parseSnapshotResult(command.copy(exitCode = 0)))
        val current = MemoryDietViewModel.State(installed.copy(moduleVersionCode = 111))
        assertTrue(current.canApply)
        val stale = current.refreshed(SnapshotError.TIMEOUT, null)
        assertEquals(current.snapshot, stale.snapshot)
        assertFalse(stale.canApply)
    }

    @Test
    fun installedSnapshotIsDisplayedEvenWhenApplyFailed() {
        val installedCommand = RootShell.Result(0, "", "", false)
        val failed = MemoryDietRepository.parseApplyResult(RootShell.Result(1, "ZRAM_RESULT=FAILED", "", false))
        val installation = MemoryDietRepository.InstallationResult(installedCommand, failed)
        val notice = MemoryDietViewModel.Notice.Installed(false, installation)
        val state = MemoryDietViewModel.State().refreshed(
            MemoryDietRepository.Loaded(installed.copy(moduleVersionCode = 111)), notice,
        )
        assertEquals(111, state.snapshot.moduleVersionCode)
        assertTrue(state.snapshot.moduleInstalled)
        assertTrue(installation.install.isSuccess)
        assertFalse(failed.success)
        assertTrue(state.needsAttention)
        assertEquals(notice, state.notice)
    }

    @Test
    fun saveWritesOnlyThroughGuardedModuleInvocation() {
        val repository = MemoryDietRepository { script, timeout ->
            assertEquals(RootShell.APPLY_TIMEOUT_MS, timeout)
            assertTrue(script.contains("${MemoryDietRepository.MOD_DIR}/remove"))
            assertTrue(script.contains("${MemoryDietRepository.MOD_UPDATE_DIR}/remove"))
            assertTrue(script.contains("/apply.sh\" 'app' save <<'GMD_EOF'\n"))
            assertTrue(script.contains("max_empty_time_millis=172800000\n"))
            assertTrue(script.endsWith("ram_only_zram=1\nGMD_EOF\n"))
            RootShell.Result(0, "ZRAM_RESULT=DEFERRED", "", false)
        }
        val result = repository.saveAndApply(
            MemoryDietConfig(ramOnlyZram = true, maxEmptyTimeMillis = 172_800_000L),
            "invalid reason",
        )
        assertEquals(ZramResult.DEFERRED, result.zram)
    }
}
