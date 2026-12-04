package com.nodeloc.app.feature.games

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.nodeloc.app.core.network.NodelocApi
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Downloads a package with resume (§4.2): an interrupted or cancelled
 * download leaves its bytes in `.partial/{sha256}.part`, and the next attempt
 * at the same package — a prewarm, or the reader opening the game — asks for
 * the rest with a `Range` request.
 *
 * The games CDN is public and must never see forum credentials, so this
 * client carries no cookie jar and no bearer interceptor. A prewarm is
 * unmetered-only; a download the reader asked for goes over anything.
 */
object GameDownloader {

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun partialDirectory(root: File): File = File(root, ".partial")

    /** Drops partial downloads older than a week; the server's validator will have changed anyway. */
    fun trimPartials(root: File) {
        val cutoff = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
        partialDirectory(root).listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
    }

    /** True when the active network is not metered: the only kind a prewarm may use. */
    fun isUnmetered(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /**
     * Downloads [source] to [target]. [key] (the package's SHA-256) names the
     * partial file, so resume bytes are never applied to a different package.
     */
    suspend fun download(
        source: String,
        key: String,
        target: File,
        root: File,
        onProgress: (Double) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val directory = partialDirectory(root).apply { mkdirs() }
        val part = File(directory, "$key.part")
        val validatorFile = File(directory, "$key.validator")
        try {
            fetch(source, part, validatorFile, onProgress)
        } catch (error: StaleResume) {
            // The file changed, or the server ignores ranges: start over once.
            part.delete()
            validatorFile.delete()
            fetch(source, part, validatorFile, onProgress)
        }
        target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        validatorFile.delete()
    }

    private class StaleResume : IOException("stale resume")

    private suspend fun fetch(source: String, part: File, validatorFile: File, onProgress: (Double) -> Unit) {
        val have = if (part.exists()) part.length() else 0L
        val validator = validatorFile.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
        val builder = Request.Builder().url(source).header("User-Agent", NodelocApi.USER_AGENT)
        if (have > 0) {
            builder.header("Range", "bytes=$have-")
            // If-Range: a changed file comes back whole (200) rather than as a
            // tail glued onto the wrong head.
            validator?.let { builder.header("If-Range", it) }
        }
        val call = http.newCall(builder.build())
        // A blocking read does not notice cancellation; cancelling the call does.
        coroutineScope {
            val watcher = launch {
                try {
                    awaitCancellation()
                } finally {
                    call.cancel()
                }
            }
            try {
                call.execute().use { reply -> receive(reply, have, part, validatorFile, onProgress) }
            } finally {
                watcher.cancel()
            }
        }
    }

    private suspend fun receive(reply: Response, have: Long, part: File, validatorFile: File, onProgress: (Double) -> Unit) {
        run {
            val resumed = reply.code == 206 && have > 0
            if (reply.code == 416 && have > 0) throw StaleResume()
            if (!reply.isSuccessful) throw IOException("HTTP ${reply.code}")
            if (have > 0 && !resumed && reply.code != 200) throw StaleResume()
            (reply.header("ETag") ?: reply.header("Last-Modified"))?.let { validatorFile.writeText(it) }
            val body = reply.body
            val length = body.contentLength()
            val total = if (length > 0) length + (if (resumed) have else 0L) else -1L
            var written = if (resumed) have else 0L
            RandomAccessFile(part, "rw").use { file ->
                if (resumed) file.seek(have) else file.setLength(0)
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var lastReport = 0L
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        file.write(buffer, 0, read)
                        written += read
                        if (total > 0 && written - lastReport > 64 * 1024) {
                            lastReport = written
                            onProgress(written.toDouble() / total)
                        }
                    }
                }
            }
            if (total > 0 && written < total) throw IOException("short read")
        }
    }
}
