package net.ryuya_dev.galaxymemorydiet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 端末の su に依存せず、ホスト側のシェルで待機と出力の処理を検証する。 */
class RootShellTest {
    @Test
    fun commandReadsBothStreamsAndExitCode() {
        val result = RootShell.execute(listOf("sh", "-c", "printf ok; printf failed >&2; exit 9"), 5_000)
        assertEquals(9, result.exitCode)
        assertEquals("ok", result.stdout)
        assertEquals("failed", result.stderr)
        assertEquals("failed", result.errorSummary())
        assertFalse(result.isSuccess)
        assertFalse(result.rootDenied)
    }

    @Test
    fun timeoutOverridesPartialOutput() {
        val result = RootShell.execute(listOf("sh", "-c", "printf ok; exec sleep 5"), 100)
        assertTrue(result.timedOut)
        assertEquals("timeout", result.errorSummary())
        assertFalse(result.isSuccess)
        assertFalse(result.rootDenied)
    }

    @Test
    fun startupFailureIsNotPermissionDenial() {
        val result = RootShell.execute(listOf("/missing/galaxy-memory-diet-test"), 1_000)
        assertFalse(result.timedOut)
        assertFalse(result.rootDenied)
        assertFalse(result.isSuccess)
        assertTrue(RootShell.Result(1, "", "su: Permission denied\n", false).rootDenied)
        assertFalse(RootShell.Result(1, "", "other failure", false).rootDenied)
    }

    @Test
    fun successPreservesUtf8AndLargeOutput() {
        val script = "printf '確認'; i=0; while [ \$i -lt 10000 ]; do echo 12345678 >&2; i=\$((i+1)); done"
        val result = RootShell.execute(listOf("sh", "-c", script), 10_000)
        assertTrue(result.isSuccess)
        assertEquals("確認", result.stdout)
        assertEquals(90_000, result.stderr.length)
    }
}
