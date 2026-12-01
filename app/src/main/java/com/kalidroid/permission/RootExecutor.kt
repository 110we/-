package com.kalidroid.permission

import com.kalidroid.utils.RootUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Root executor. Root access remains opt-in through PermissionManager.
 * ProcessRunner drains both pipes concurrently, caps captured output and
 * enforces a real timeout before returning.
 */
class RootExecutor : CommandExecutor {

    override fun exec(command: String): ExecResult {
        if (!RootUtils.hasSu()) {
            return ExecResult(ok = false, stderr = "未检测到 su，Root 通道不可用", denied = true)
        }
        val su = locateSu()
            ?: return ExecResult(ok = false, stderr = "找不到可执行的 su 二进制", denied = true)

        return try {
            ProcessRunner.run(
                ProcessBuilder(su, "-c", command).start(),
                timeoutMs = DEFAULT_TIMEOUT_MS,
                maxStdoutBytes = MAX_STDOUT_BYTES,
                maxStderrBytes = MAX_STDERR_BYTES
            )
        } catch (e: Exception) {
            ExecResult(ok = false, stderr = "su 执行失败: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override suspend fun execAsync(command: String): ExecResult = withContext(Dispatchers.IO) {
        exec(command)
    }

    private fun locateSu(): String? {
        val candidates = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/vendor/bin/su",
            "/data/adb/magisk/busybox"
        )
        return candidates.firstOrNull { File(it).isFile && File(it).canExecute() }
    }

    private companion object {
        const val DEFAULT_TIMEOUT_MS = 10_000L
        const val MAX_STDOUT_BYTES = 64 * 1024
        const val MAX_STDERR_BYTES = 16 * 1024
    }
}
