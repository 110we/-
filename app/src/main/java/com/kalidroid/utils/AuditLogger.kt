package com.kalidroid.utils

import android.content.Context
import com.kalidroid.KaliDroidApp
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Append-only local audit log.
 * JSONObject performs correct JSON escaping for quotes, backslashes,
 * newlines and control characters; writes are serialized within the process.
 */
object AuditLogger {

    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)

    @Synchronized
    fun log(
        mode: String,
        command: String,
        allowed: Boolean,
        denied: Boolean,
        ok: Boolean,
        note: String = ""
    ) {
        try {
            val now = Date()
            val ctx: Context = KaliDroidApp.instance
            val dir = File(ctx.filesDir, "audit").apply { mkdirs() }
            val day = dayFmt.format(now)
            var file = File(dir, "audit-$day.log")

            if (file.length() > MAX_BYTES_PER_FILE) {
                var seq = 1
                var rotated: File
                do {
                    rotated = File(dir, "audit-$day-$seq.log")
                    seq++
                } while (rotated.exists())
                if (file.renameTo(rotated)) file = File(dir, "audit-$day.log")
            }

            val line = JSONObject()
                .put("ts", fmt.format(now))
                .put("mode", mode)
                .put("cmd", command.take(MAX_COMMAND_CHARS))
                .put("allowed", allowed)
                .put("denied", denied)
                .put("ok", ok)
                .put("note", note.take(MAX_NOTE_CHARS))
                .toString() + "\n"

            file.appendText(line, Charsets.UTF_8)
        } catch (_: Throwable) {
            // Audit failure must not crash an interactive command session.
        }
    }

    private const val MAX_BYTES_PER_FILE = 2L * 1024 * 1024
    private const val MAX_COMMAND_CHARS = 500
    private const val MAX_NOTE_CHARS = 200
}
