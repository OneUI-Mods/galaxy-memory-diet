package net.ryuya_dev.galaxymemorydiet

import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.BundledModuleAction
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.Companion.determineBundledModuleAction
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.Companion.parseSnapshotOutput
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.DeviceSnapshot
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
            ===BEGIN_CONF===
            max_cached_processes=64
            ===END_CONF===
            ===BEGIN_LOG===
            max_cached_processes: auto-reverted to stock (requested=64 caused CUR_MAX_EMPTY_PROCESSES=2 < 8)
            ===END_LOG===
            """.trimIndent(),
        )
        assertEquals("1026", snapshot.liveMaxCached)
        assertEquals("512", snapshot.liveMaxEmpty)
        assertEquals(64, snapshot.config.maxCachedProcesses)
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
}
