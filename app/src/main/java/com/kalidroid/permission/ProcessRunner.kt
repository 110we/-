package com.kalidroid.permission

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Bounded process runner shared by NORMAL / ADB / ROOT / proot execution.
 * Both pipes are drained concurrently; captured output is capped while the
 * remainder is discarded so a noisy child cannot exhaust memory or block.
 */
internal object ProcessRunner {
    private data class Capture(val text: String, val truncated: Boolean)

    fun run(
        process: Process,
        timeoutMs: Long = 10_000,
        maxStdoutBytes: Int = 64 * 1024,
        maxStderrBytes: Int = 16 * 1024
    ): ExecResult {
        val stdoutFuture = CompletableFuture.supplyAsync {
            capture(process.inputStream, maxStdoutBytes.coerceAtLeast(0))
        }
        val stderrFuture = CompletableFuture.supplyAsync {
            capture(process.errorStream, maxStderrBytes.coerceAtLeast(0))
        }

        runCatching { process.outputStream.close() }
        val finished = try {
            process.waitFor(timeoutMs.coerceAtLeast(1), TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            process.destroyForcibly()
            closeStreams(process)
            return ExecResult(ok = false, stderr = "执行被中断", timedOut = true)
        }

        if (!finished) {
            runCatching { process.destroy() }
            val exited = runCatching { process.waitFor(250, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            if (!exited) runCatching { process.destroyForcibly() }
            runCatching { process.waitFor(1, TimeUnit.SECONDS) }
            closeStreams(process)
        }

        val stdout = awaitCapture(stdoutFuture)
        val stderr = awaitCapture(stderrFuture)
        val exitCode = if (finished) runCatching { process.exitValue() }.getOrDefault(-1) else -1
        val errorText = buildString {
            append(stderr.text)
            if (!finished) {
                if (isNotEmpty()) append('\n')
                append("执行超时（>${timeoutMs}ms）")
            }
        }
        return ExecResult(
            ok = finished && exitCode == 0,
            stdout = stdout.text,
            stderr = errorText,
            exitCode = exitCode,
            timedOut = !finished,
            stdoutTruncated = stdout.truncated,
            stderrTruncated = stderr.truncated
        )
    }

    private fun capture(stream: InputStream, limit: Int): Capture {
        val output = ByteArrayOutputStream(minOf(limit, 8192))
        val buffer = ByteArray(8192)
        var truncated = false
        return try {
            stream.use { input ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    val remaining = limit - output.size()
                    if (remaining > 0) {
                        val kept = minOf(count, remaining)
                        output.write(buffer, 0, kept)
                        if (kept < count) truncated = true
                    } else {
                        truncated = true
                    }
                }
            }
            Capture(output.toString(Charsets.UTF_8.name()), truncated)
        } catch (_: Exception) {
            Capture(output.toString(Charsets.UTF_8.name()), true)
        }
    }

    private fun awaitCapture(future: CompletableFuture<Capture>): Capture =
        try {
            future.get(1, TimeUnit.SECONDS)
        } catch (_: Exception) {
            future.cancel(true)
            Capture("", true)
        }

    private fun closeStreams(process: Process) {
        runCatching { process.inputStream.close() }
        runCatching { process.errorStream.close() }
        runCatching { process.outputStream.close() }
    }
}
