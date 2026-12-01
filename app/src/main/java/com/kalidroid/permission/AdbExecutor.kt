package com.kalidroid.permission

import com.kalidroid.utils.ShizukuUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * ADB / Shizuku executor.
 *
 * Uses the Shizuku process API when present. Unknown Binder transaction
 * fallbacks are deliberately not used: they are version-dependent and can
 * report false success. All child processes use bounded output and timeout.
 */
class AdbExecutor : CommandExecutor {

    override fun exec(command: String): ExecResult {
        if (!ShizukuUtils.isRunning()) {
            return ExecResult(
                ok = false,
                stderr = "Shizuku 未运行，ADB 通道不可用（请先启动 Shizuku 并授权）",
                denied = true
            )
        }
        if (!ShizukuUtils.isGranted()) {
            return ExecResult(
                ok = false,
                stderr = "Shizuku 未授权，ADB 通道不可用（请点击授权）",
                denied = true
            )
        }

        return try {
            val process = shizukuNewProcess(command)
                ?: return ExecResult(
                    ok = false,
                    stderr = "当前 Shizuku 版本未提供受支持的 newProcess API；未尝试未知 Binder 事务降级",
                    denied = true
                )
            ProcessRunner.run(
                process,
                timeoutMs = DEFAULT_TIMEOUT_MS,
                maxStdoutBytes = MAX_STDOUT_BYTES,
                maxStderrBytes = MAX_STDERR_BYTES
            )
        } catch (e: Exception) {
            ExecResult(ok = false, stderr = "Shizuku 执行失败: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override suspend fun execAsync(command: String): ExecResult = withContext(Dispatchers.IO) {
        exec(command)
    }

    private fun shizukuNewProcess(command: String): Process? {
        val method = Class.forName("rikka.shizuku.Shizuku").getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        return method.invoke(
            null,
            arrayOf("/system/bin/sh", "-c", command),
            null,
            null
        ) as? Process
    }

    private companion object {
        const val DEFAULT_TIMEOUT_MS = 10_000L
        const val MAX_STDOUT_BYTES = 64 * 1024
        const val MAX_STDERR_BYTES = 16 * 1024
    }
}
