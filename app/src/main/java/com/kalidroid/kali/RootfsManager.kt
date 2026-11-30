package com.kalidroid.kali

import android.content.Context
import com.kalidroid.KaliDroidApp
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import org.tukaani.xz.XZInputStream

data class RootfsStatus(
    val present: Boolean,
    val message: String,
    val path: String = "",
    val version: String = ""
)

/**
 * Rootfs 管理器（v2.1 真实现）。
 * 解压使用内部流式 Tar 解析器，不依赖系统 tar/busybox。
 * 支持 .tar / .tar.gz / .tgz。
 */
class RootfsManager(private val context: Context = KaliDroidApp.instance) {

    private val rootfsDir: File get() = File(context.filesDir, "kali-rootfs")
    private val stagingBase: File get() = File(context.cacheDir, "rootfs-staging")

    @Synchronized
    fun extract(archivePath: String): RootfsStatus {
        val archive = File(archivePath)
        if (!archive.isFile) return RootfsStatus(false, "归档不存在: $archivePath")

        // 解压到 filesDir 同分区的临时目录。只有校验通过后才替换现有 rootfs，
        // 避免损坏/中断的归档先删除用户已经安装好的系统。
        val token = "${System.currentTimeMillis()}-${System.nanoTime()}"
        val staging = File(context.filesDir, "kali-rootfs.stage-$token")
        val unpacked = File(staging, "unpacked")
        val candidate = File(staging, "candidate")
        val backup = File(context.filesDir, "kali-rootfs.backup-$token")

        return try {
            if (!unpacked.mkdirs()) {
                return RootfsStatus(false, "无法创建 rootfs 临时目录")
            }
            if (!TarExtractor.extract(archive, unpacked)) {
                staging.deleteRecursively()
                return RootfsStatus(false, "解压失败：归档损坏或不支持；原有 rootfs 未更改")
            }

            val payload = singleTopDir(unpacked) ?: unpacked
            if (!candidate.mkdirs()) {
                staging.deleteRecursively()
                return RootfsStatus(false, "无法创建 rootfs 候选目录")
            }
            moveContents(payload, candidate)

            val candidateStatus = verifyDirectory(candidate)
            if (!candidateStatus.present) {
                staging.deleteRecursively()
                return RootfsStatus(false, "${candidateStatus.message}；原有 rootfs 未更改")
            }

            var oldMoved = false
            if (rootfsDir.exists()) {
                if (!rootfsDir.renameTo(backup)) {
                    staging.deleteRecursively()
                    return RootfsStatus(false, "无法暂存现有 rootfs；原有 rootfs 未更改")
                }
                oldMoved = true
            }

            if (!candidate.renameTo(rootfsDir)) {
                if (oldMoved) backup.renameTo(rootfsDir)
                staging.deleteRecursively()
                return RootfsStatus(false, "无法启用新 rootfs；已尝试恢复原有版本")
            }

            if (oldMoved) backup.deleteRecursively()
            staging.deleteRecursively()
            verify()
        } catch (e: Exception) {
            // 若新版本尚未就位且旧版本已暂存，尽力回滚。
            if (!rootfsDir.exists() && backup.exists()) backup.renameTo(rootfsDir)
            staging.deleteRecursively()
            RootfsStatus(false, "导入异常: ${e.message}；原有 rootfs 已保留或已尝试恢复")
        }
    }

    fun verify(): RootfsStatus = verifyDirectory(rootfsDir)

    private fun verifyDirectory(directory: File): RootfsStatus {
        val osRelease = File(directory, "etc/os-release")
        return if (osRelease.isFile) {
            val text = osRelease.readText()
            val pretty = Regex("""PRETTY_NAME=["']?([^"'\n]+)""").find(text)?.groupValues?.get(1) ?: "unknown"
            RootfsStatus(true, "rootfs 就绪 ($pretty)", directory.absolutePath, pretty)
        } else {
            RootfsStatus(false, "缺少 etc/os-release，rootfs 不完整", directory.absolutePath)
        }
    }

    fun update(archivePath: String): RootfsStatus = extract(archivePath)

    fun status(): RootfsStatus = verify()

    fun rootfs(): File = rootfsDir

    /**
     * 在线下载 Kali rootfs 并安装。
     * 使用用户选择的下载源（DownloadSources 注册表）。
     * arch: arm64 / arm / x86_64
     */
    @Synchronized
    fun downloadAndInstall(
        arch: String = "arm64",
        onProgress: ((Float) -> Unit)? = null,
        source: DownloadSource? = null
    ): RootfsStatus {
        // 用户选定的源；未指定则用注册表默认（Kali 官方 CDN 优先）
        val src = source ?: DownloadSources.selectedRootfs(arch)
        val url = src?.rootfsUrl ?: return RootfsStatus(false, "该架构暂无可用下载源")
        println("KaliDroid rootfs source: ${src.name} -> $url")
        return runCatching {
            val tmp = File(context.cacheDir, "kali-rootfs-download.tar.xz")
            if (tmp.exists()) tmp.delete()
            downloadFile(url, tmp, onProgress) ?: return RootfsStatus(false, "下载失败（源: ${src.name}）")
            if (tmp.length() < 1_000_000) return RootfsStatus(false, "下载不完整（${tmp.length()} 字节）")
            val st = extract(tmp.absolutePath)
            tmp.delete()
            st
        }.getOrElse { RootfsStatus(false, "下载/安装异常: ${it.message}") }
    }

    private fun downloadFile(url: String, target: File, onProgress: ((Float) -> Unit)?): File? {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.connect()
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            return null
        }
        val total = conn.contentLengthLong
        val input = conn.inputStream
        target.outputStream().use { out ->
            val buf = ByteArray(128 * 1024)
            var read: Int
            var done = 0L
            while (input.read(buf).also { read = it } != -1) {
                out.write(buf, 0, read)
                done += read
                if (total > 0 && onProgress != null) {
                    onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        }
        input.close()
        conn.disconnect()
        return target
    }

    private fun singleTopDir(dir: File): File? {
        val entries = dir.listFiles()?.filter { it.name != "__MACOSX" } ?: return null
        return if (entries.size == 1 && entries[0].isDirectory) entries[0] else null
    }

    private fun moveContents(src: File, dst: File) {
        src.listFiles()?.forEach { f ->
            val target = File(dst, f.name)
            if (!f.renameTo(target)) {
                if (f.isDirectory) {
                    target.mkdirs()
                    moveContents(f, target)
                    f.deleteRecursively()
                } else {
                    f.copyTo(target, overwrite = true)
                    f.delete()
                }
            }
        }
    }

    object TarExtractor {
        private const val BLOCK = 512

        fun extract(archive: File, target: File): Boolean {
            val input = openInput(archive) ?: return false
            return try {
                var result = false
                input.use { raw ->
                    val header = ByteArray(BLOCK)
                    while (true) {
                        val read = readFully(raw, header)
                        if (read == 0) { result = true; break }
                        if (read < BLOCK) { result = false; break }
                        if (header.all { it == 0.toByte() }) continue
                        val name = str(header, 0, 100)
                        val size = oct(header, 124, 12)
                        if (size == null) { result = false; break }
                        val type = header[156].toInt().toChar()
                        if (name.isBlank() || name == "./") { skip(raw, size); continue }
                        val out = File(target, sanitize(name))
                        when (type) {
                            '5' -> out.mkdirs()
                            '2' -> skip(raw, size)
                            else -> {
                                out.parentFile?.mkdirs()
                                FileOutputStream(out).use { fos ->
                                    var remaining = size
                                    val buf = ByteArray(64 * 1024)
                                    while (remaining > 0) {
                                        val n = raw.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                                        if (n <= 0) { result = false; break }
                                        fos.write(buf, 0, n)
                                        remaining -= n
                                    }
                                }
                            }
                        }
                        if (!result) break
                        skip(raw, (BLOCK - (size % BLOCK)) % BLOCK)
                    }
                }
                result
            } catch (e: Exception) {
                false
            }
        }

        private fun openInput(archive: File): InputStream? = try {
            val head = ByteArray(6)
            FileInputStream(archive).use { raw ->
                if (raw.read(head) != 6) return null
            }
            val fileInput = BufferedInputStream(FileInputStream(archive), 1 shl 16)
            // gzip: 1f 8b
            if (head[0] == 0x1f.toByte() && head[1] == 0x8b.toByte()) GZIPInputStream(fileInput)
            // xz: fd 37 7a 58 5a 00
            else if (head[0] == 0xfd.toByte() && head[1] == 0x37.toByte() && head[2] == 0x7a.toByte())
                XZInputStream(fileInput)
            else if (archive.name.endsWith(".tar")) fileInput
            else { fileInput.close(); null }
        } catch (e: Exception) { null }

        private fun sanitize(name: String): String {
            val clean = name.removePrefix("./").removePrefix("/")
            val parts = clean.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
            return parts.joinToString("/")
        }

        private fun readFully(input: InputStream, buf: ByteArray): Int {
            var total = 0
            while (total < buf.size) {
                val n = input.read(buf, total, buf.size - total)
                if (n < 0) break
                total += n
            }
            return total
        }

        private fun skip(input: InputStream, bytes: Long) {
            var remaining = bytes
            val buf = ByteArray(4096)
            while (remaining > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n <= 0) return
                remaining -= n
            }
        }

        private fun str(buf: ByteArray, off: Int, len: Int): String {
            val sb = StringBuilder()
            for (i in off until off + len) {
                val c = buf[i].toInt().toChar()
                if (c == '\u0000') break
                sb.append(c)
            }
            return sb.toString()
        }

        private fun oct(buf: ByteArray, off: Int, len: Int): Long? {
            return try {
                var v = 0L
                var started = false
                for (i in off until off + len) {
                    val c = buf[i].toInt().toChar()
                    when {
                        c == ' ' || c == '\u0000' -> if (started) break else continue
                        c in '0'..'7' -> { v = v * 8 + (c - '0'); started = true }
                        else -> return null
                    }
                }
                v
            } catch (e: Exception) { null }
        }
    }
}