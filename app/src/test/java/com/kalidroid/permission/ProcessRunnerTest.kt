package com.kalidroid.permission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessRunnerTest {

    @Test
    fun capturesStdoutStderrAndNonZeroExitCode() {
        val result = ProcessRunner.run(
            ProcessBuilder("sh", "-c", "printf out; printf err >&2; exit 7").start(),
            timeoutMs = 3_000
        )

        assertFalse(result.ok)
        assertEquals(7, result.exitCode)
        assertEquals("out", result.stdout)
        assertEquals("err", result.stderr)
        assertFalse(result.timedOut)
    }

    @Test
    fun capsOutputWhileDrainingTheProcess() {
        val result = ProcessRunner.run(
            ProcessBuilder("sh", "-c", "yes x | head -c 200000").start(),
            timeoutMs = 5_000,
            maxStdoutBytes = 1_024,
            maxStderrBytes = 1_024
        )

        assertTrue(result.ok)
        assertEquals(0, result.exitCode)
        assertEquals(1_024, result.stdout.toByteArray(Charsets.UTF_8).size)
        assertTrue(result.stdoutTruncated)
    }

    @Test
    fun killsAProcessThatExceedsTheTimeout() {
        val started = System.nanoTime()
        val result = ProcessRunner.run(
            ProcessBuilder("sh", "-c", "exec sleep 5").start(),
            timeoutMs = 100
        )
        val elapsedMs = (System.nanoTime() - started) / 1_000_000

        assertTrue(result.timedOut)
        assertFalse(result.ok)
        assertTrue("timeout should be enforced promptly; elapsed=${elapsedMs}ms", elapsedMs < 2_000)
    }
}
