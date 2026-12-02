package com.subhashh.lumen.data.edit

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** The editor's model downloads: one file at a pinned commit, its SHA-256 checked. */
internal object PinnedDownload {
    /**
     * Downloads [url] to [target] ([bytes] long), checks its SHA-256 and keeps it. [onProgress]
     * gets 0 to 1. Throws on failure; nothing half-written is left.
     */
    suspend fun fetch(url: String, target: File, sha256: String, bytes: Long, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        var connection: HttpURLConnection? = null
        try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "Lumen")
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            connection.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        // A broken or hostile mirror can't fill the phone: stop past the known size.
                        check(done <= bytes) { "Longer than expected" }
                        onProgress((done.toFloat() / bytes).coerceAtMost(1f))
                    }
                    out.fd.sync()
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            check(sha == sha256) { "Checksum mismatch" }
            check(part.renameTo(target)) { "Couldn't keep the download" }
        } finally {
            connection?.disconnect()
            part.delete()
        }
    }
}
