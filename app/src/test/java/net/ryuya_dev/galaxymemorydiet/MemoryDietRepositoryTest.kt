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
        moduleVersionCode = 105,
    )

    @Test
    fun parseSnapshotOutput_pendingVersionPreventsRepeatedUpdate() {
        val snapshot = parseSnapshotOutput(
            """
            MOD_INSTALLED=1
            MOD_PENDING=1
            MOD_DISABLED=0
            MOD_VERSION=v1.0.6
            MOD_VERSION_CODE=106
            """.trimIndent(),
        )
        assertTrue(snapshot.pendingReboot)
        assertEquals("v1.0.6", snapshot.moduleVersion)
        assertEquals(106, snapshot.moduleVersionCode)
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(snapshot, 106))
    }

    @Test
    fun parseSnapshotOutput_missingOrInvalidVersionDefaultsToZero() {
        val snapshot = parseSnapshotOutput("MOD_INSTALLED=1\nMOD_PENDING=0")
        assertFalse(snapshot.pendingReboot)
        assertEquals(0, snapshot.moduleVersionCode)
        assertEquals(0, parseSnapshotOutput("MOD_VERSION_CODE=invalid").moduleVersionCode)
        assertEquals(BundledModuleAction.UPDATE, determineBundledModuleAction(snapshot, 106))
    }

    @Test
    fun noRoot_doesNotOfferInstallation() {
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(DeviceSnapshot.noRoot(), 106))
    }

    @Test
    fun missingModule_offersInstallation() {
        val snapshot = DeviceSnapshot.noRoot().copy(hasRoot = true)
        assertEquals(BundledModuleAction.INSTALL, determineBundledModuleAction(snapshot, 106))
    }

    @Test
    fun disabledModule_skipsUpdate() {
        val snapshot = installed.copy(moduleDisabled = true)
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(snapshot, 106))
    }

    @Test
    fun olderModule_updatesEvenWhenPending() {
        assertEquals(BundledModuleAction.UPDATE, determineBundledModuleAction(installed, 106))
        val pending = installed.copy(pendingReboot = true)
        assertEquals(BundledModuleAction.UPDATE, determineBundledModuleAction(pending, 106))
    }

    @Test
    fun sameOrNewerModule_skipsUpdate() {
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(installed, 105))
        assertEquals(BundledModuleAction.NONE, determineBundledModuleAction(installed, 104))
    }
}
