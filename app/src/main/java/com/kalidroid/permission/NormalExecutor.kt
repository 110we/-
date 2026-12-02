package com.kalidroid.permission

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * 安全受限的普通权限执行器：
 * - 仅允许执行与 contracts/tool-registry.json 对齐的只读白名单命令；
 * - 固定安全参数列表，拒绝任意 shell 拼接；
 * - 强制超时保护（4s）与并行流读取（上限 8KB/2KB），避免管道死锁或挂起。
 */
class NormalExecutor : CommandExecutor {
    private val allowedSpecs: Map<String, List<String>> = mapOf(
        "date" to listOf("date"),
        "uname" to listOf("uname", "-a"),
        "hostname" to listOf("hostname"),
        "whoami" to listOf("whoami"),
        "id" to listOf("id"),
        "uptime" to listOf("uptime"),
        "pwd" to listOf("pwd"),
        "df" to listOf("df", "-h", "/"),
        "free" to listOf("free", "-h"),
        "ls" to listOf("ls", "-lah")
    )

    override fun exec(command: String): ExecResult {
        val token = command.trim().split("\\s+".toRegex()).firstOrNull().orEmpty()
        val argv = allowedSpecs[token]
        if (argv == null) {
            return ExecResult(
                ok = false,
                stderr = "命令不在白名单: $token。允许: ${allowedSpecs.keys.joinToString(" ")}",
                denied = true
            )
        }
        return try {
            val process = ProcessBuilder(argv).start()
            var stdout = ""
            var stderr = ""
            val outThread = thread(start = true, isDaemon = true) {
                stdout = readBounded(process.inputStream, MAX_STDOUT_BYTES)
            }
            val errThread = thread(start = true, isDaemon = true) {
                stderr = readBounded(process.errorStream, MAX_STDERR_BYTES)
            }
            val finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                outThread.join(200)
                errThread.join(200)
                return ExecResult(ok = false, stdout = stdout, stderr = "命令执行超时（>${TIMEOUT_SECONDS}s）", exitCode = -1)
            }
            outThread.join(500)
            errThread.join(500)
            val code = process.exitValue()
            ExecResult(ok = code == 0, stdout = stdout, stderr = stderr, exitCode = code)
        } catch (e: Exception) {
            ExecResult(ok = false, stderr = e.message ?: "exec failed")
        }
    }

    override suspend fun execAsync(command: String): ExecResult = withContext(Dispatchers.IO) {
        exec(command)
    }

    private fun readBounded(stream: InputStream, maxBytes: Int): String {
        val buf = ByteArray(1024)
        val out = StringBuilder()
        var total = 0
        stream.use { input ->
            while (total < maxBytes) {
                val n = input.read(buf, 0, minOf(buf.size, maxBytes - total))
                if (n <= 0) break
                out.append(String(buf, 0, n, Charsets.UTF_8))
                total += n
            }
        }
        return out.toString()
    }

    companion object {
        private const val TIMEOUT_SECONDS = 4L
        private const val MAX_STDOUT_BYTES = 8192
        private const val MAX_STDERR_BYTES = 2048
    }
}
