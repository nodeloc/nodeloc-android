package com.nodeloc.app.feature.games

import androidx.annotation.StringRes
import com.google.crypto.tink.subtle.Ed25519Verify
import com.nodeloc.app.R
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.ZipFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * An installed, verified game package and the two files that describe it:
 * `manifest.json` (what the game is and how it wants to run, §3.2) and
 * `_signature/files.json` (every file's SHA-256, signed by the platform, §3.4).
 */

/** The package's own files are written camelCase, unlike the API. */
internal val packageJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

/** `manifest.json` at the package root. Only `id`, `build` and `entry` matter to start. */
@Serializable
data class GameManifest(
    val schema: Int? = null,
    val id: String = "",
    val name: String? = null,
    val version: String? = null,
    val build: Int = 0,
    val entry: String? = null,
    /** `portrait`, `landscape` or `auto`. */
    val orientation: String? = null,
    val deferSystemGestures: Boolean? = null,
    /** `#rrggbb`, painted behind the loading screen and the web view. */
    val background: String? = null,
    val minClient: Map<String, String>? = null,
    val scopes: List<String>? = null,
    val audio: Audio? = null,
    val network: Network? = null,
) {
    @Serializable
    data class Audio(val preload: List<String>? = null, val bgm: String? = null, val session: String? = null)

    @Serializable
    data class Network(val connect: List<String>? = null, val img: List<String>? = null)

    val entryPath: String get() = entry?.takeIf { it.isNotBlank() } ?: "index.html"
}

/** A package on disk that passed verification. Immutable, so it can be served off the main thread. */
class GamePackage(
    val gameId: String,
    val build: Int,
    root: File,
    val manifest: GameManifest,
    /** Relative path → lowercase hex SHA-256, from the signed `files.json`. */
    val fileHashes: Map<String, String>,
) {
    val root: File = root.canonicalFile

    /**
     * A file inside the package for a relative path from the game, or null if
     * the path tries to leave it (`..`, absolute, links out).
     */
    fun resolve(relativePath: String): File? {
        val parts = GameZip.safeComponents(relativePath) ?: return null
        if (parts.isEmpty()) return null
        val candidate = runCatching { File(root, parts.joinToString(File.separator)).canonicalFile }.getOrNull() ?: return null
        if (!candidate.path.startsWith(root.path + File.separator)) return null
        return candidate.takeIf { it.isFile }
    }

    /** The expected hash for the serve-time re-check of scripts and pages. */
    fun expectedHash(relativePath: String): String? =
        GameZip.safeComponents(relativePath)?.let { fileHashes[it.joinToString("/")] }
}

/**
 * Checks `_signature/files.json.sig` (Ed25519 over the exact bytes of
 * `files.json`) against the platform keys built into the app.
 */
object GameSignature {
    /**
     * The production platform key (key version 1; its private half lives only
     * in the server's environment). To rotate, add the next key here in one
     * release and start signing with it in a later one.
     */
    private val platformKeys = listOf("uwWI8BJqdzx5Zv22xcVZ3EYixuMmYC7HzZh4FBqCwGE=")

    /** Raw 32-byte public keys trusted on this build. */
    val trustedKeys: List<ByteArray>
        get() = (platformKeys + extraKeys).mapNotNull { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
            .filter { it.size == 32 }

    /** A local backend's throwaway key; tests and debug tooling only. */
    @Volatile
    var extraKeys: List<String> = emptyList()

    /** Accepts the signature raw (64 bytes) or as base64 text, which is what the server writes. */
    fun verify(filesJson: ByteArray, signature: ByteArray, keys: List<ByteArray>): Boolean {
        val raw = if (signature.size == 64) {
            signature
        } else {
            runCatching { Base64.getDecoder().decode(String(signature, Charsets.UTF_8).trim()) }.getOrNull() ?: return false
        }
        if (raw.size != 64) return false
        return keys.any { key ->
            runCatching { Ed25519Verify(key).verify(raw, filesJson); true }.getOrDefault(false)
        }
    }

    @Serializable
    private data class FileList(val algorithm: String? = null, val files: Map<String, String> = emptyMap())

    /** `{"algorithm":"sha256","files":{"index.html":"<hex>",…}}`, as internal/games/pkgsig writes it. */
    fun parseFileList(data: ByteArray): Map<String, String> {
        val list = try {
            packageJson.decodeFromString(FileList.serializer(), String(data, Charsets.UTF_8))
        } catch (error: Exception) {
            throw GamePackageError.BadSignature
        }
        if ((list.algorithm ?: "sha256").lowercase() != "sha256") throw GamePackageError.BadSignature
        return list.files.mapValues { it.value.lowercase() }
    }
}

object GameHash {
    fun hex(data: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(data).toHex()

    /** In 1MB chunks, so a 20MB package isn't read at once. */
    fun hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

/**
 * What the loading screen says. Verification failures all read the same: the
 * reader can't act on the difference, and the log has the detail.
 */
sealed class GamePackageError(message: String) : Exception(message) {
    data object Killed : GamePackageError("killed") { private fun readResolve(): Any = Killed }
    data object Revoked : GamePackageError("revoked") { private fun readResolve(): Any = Revoked }
    data class ClientTooOld(val minimum: String) : GamePackageError("client too old")
    data object Network : GamePackageError("network") { private fun readResolve(): Any = Network }
    data object Download : GamePackageError("download") { private fun readResolve(): Any = Download }
    data object Checksum : GamePackageError("checksum") { private fun readResolve(): Any = Checksum }
    data object BadSignature : GamePackageError("signature") { private fun readResolve(): Any = BadSignature }
    data class FileMismatch(val path: String) : GamePackageError("file mismatch")
    data object BadManifest : GamePackageError("manifest") { private fun readResolve(): Any = BadManifest }

    @get:StringRes
    val messageRes: Int
        get() = when (this) {
            Killed -> R.string.game_error_killed
            Revoked -> R.string.game_error_revoked
            is ClientTooOld -> R.string.game_error_client_too_old
            Network -> R.string.game_error_network
            Download -> R.string.game_error_download
            Checksum, BadSignature, is FileMismatch, BadManifest -> R.string.game_error_verify
        }
}

/**
 * Unpacks `.nlgame` packages, which are plain zips (§3.1). Narrow on purpose:
 * paths are checked before anything is written, and the unpacked size and
 * entry count are capped (a zip bomb guard; packages are 20MB at most). The
 * per-file SHA-256 check that follows is what actually establishes trust.
 */
object GameZip {
    const val MAX_UNPACKED_BYTES = 200L * 1024 * 1024
    const val MAX_ENTRIES = 20_000

    /** Null for an absolute path, `..`, `.`, a backslash or a NUL. */
    fun safeComponents(path: String): List<String>? {
        if (path.startsWith("/") || path.contains('\\') || path.contains('\u0000')) return null
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.any { it == ".." || it == "." }) return null
        return parts
    }

    /** Extracts every entry into [destination], which must exist and be empty. */
    fun extract(archive: File, destination: File) {
        val base = destination.canonicalFile
        ZipFile(archive).use { zip ->
            val entries = zip.entries().toList()
            if (entries.size > MAX_ENTRIES) throw IOException("too many entries")
            var total = 0L
            val buffer = ByteArray(64 * 1024)
            for (entry in entries) {
                val parts = safeComponents(entry.name) ?: throw IOException("unsafe path ${entry.name}")
                if (parts.isEmpty()) continue
                val target = File(base, parts.joinToString(File.separator))
                if (!target.canonicalPath.startsWith(base.path + File.separator)) throw IOException("unsafe path ${entry.name}")
                if (entry.isDirectory) {
                    target.mkdirs()
                    continue
                }
                target.parentFile?.mkdirs()
                if (target.exists()) throw IOException("duplicate entry ${entry.name}")
                zip.getInputStream(entry).use { input ->
                    target.outputStream().use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            // Counted as written, not as declared: the header can lie.
                            total += read
                            if (total > MAX_UNPACKED_BYTES) throw IOException("too large")
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }
        }
    }
}
