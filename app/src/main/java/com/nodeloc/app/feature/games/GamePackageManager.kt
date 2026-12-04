package com.nodeloc.app.feature.games

import android.content.Context
import com.nodeloc.app.BuildConfig
import com.nodeloc.app.core.network.NodelocApi
import com.nodeloc.app.core.util.rethrowIfCancellation
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** Where a step of preparing a game is, for the loading screen. */
sealed interface GamePreparePhase {
    data object Checking : GamePreparePhase
    data class Downloading(val fraction: Double) : GamePreparePhase
    data object Verifying : GamePreparePhase
}

/**
 * Gets a game's package onto the device and keeps the cache in bounds
 * (§3.4, §4.1, §4.2):
 *
 *   manifest (conditional, ETag) → download → whole-file SHA-256 → unzip into
 *   {build}.tmp → Ed25519 check of files.json → every file's hash → rename to
 *   {build} → LRU trim
 *
 * Packages live in noBackupFilesDir/games/{id}/{build}/ — out of backups, and
 * not the cache directory, which the system may empty under a running game.
 *
 * A prewarm (§4.3) fetches a new build in the background and installs it
 * beside the one in use; it becomes current the next time the game is
 * opened, never under a running game.
 *
 * Main-thread confined like a ViewModel: the index is only touched on Main,
 * and file work hops to IO.
 */
object GamePackageManager {
    /** §4.2: 300MB, least recently launched first, never the running game or one played in the last week. */
    const val QUOTA_BYTES = 300L * 1024 * 1024
    private const val PROTECTED_MILLIS = 7L * 24 * 3600 * 1000

    @Serializable
    data class Record(
        val build: Int = 0,
        val version: String? = null,
        val lastLaunch: Long = 0,
        val bytes: Long = 0,
        val etag: String? = null,
        /** The manifest response the ETag belongs to, re-read on a 304 and offline. */
        val release: String? = null,
        /** The installed manifest's orientation, so the container can turn before opening it. */
        val orientation: String? = null,
        /** A newer build a prewarm installed beside [build]; current at the next launch. */
        val pendingBuild: Int? = null,
        val pendingBytes: Long? = null,
        val pendingOrientation: String? = null,
        val pendingVersion: String? = null,
    )

    data class Prepared(val pkg: GamePackage, val release: GameRelease?)

    private lateinit var root: File
    private val indexFile: File get() = File(root, "index.json")
    private var index: MutableMap<String, Record> = mutableMapOf()
    private var loaded = false

    /** Games open right now; never evicted. */
    private val running = mutableSetOf<String>()
    private val prewarms = mutableMapOf<String, Job>()
    // Lazy: the object is also read by JVM tests, which have no main dispatcher.
    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    /** Bumped on every change, so 设置 › 游戏缓存 redraws. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private val indexSerializer = MapSerializer(String.serializer(), Record.serializer())

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        root = File(context.noBackupFilesDir, "games").apply { mkdirs() }
        index = runCatching {
            packageJson.decodeFromString(indexSerializer, indexFile.readText()).toMutableMap()
        }.getOrDefault(mutableMapOf())
        GameDownloader.trimPartials(root)
    }

    // ------------------------------------------------------------- Prepare

    /** A verified package for [slug], downloading it first when the server names a build not installed. */
    suspend fun prepare(slug: String, api: GamesApi, progress: (GamePreparePhase) -> Unit): Prepared {
        progress(GamePreparePhase.Checking)
        prewarms.remove(slug)?.cancelAndJoin()
        promotePendingBuild(slug)
        val record = index[slug]
        val release: GameRelease
        try {
            when (val fetch = api.manifest(slug, if (installedBuildExists(slug)) record?.etag else null)) {
                is GameManifestFetch.Fresh -> {
                    release = fetch.release
                    index[slug] = (index[slug] ?: Record(lastLaunch = System.currentTimeMillis())).copy(etag = fetch.etag, release = fetch.raw)
                }
                GameManifestFetch.NotModified -> {
                    release = record?.release?.let(::decodeRelease) ?: throw GamePackageError.Network
                }
            }
        } catch (error: Throwable) {
            error.rethrowIfCancellation()
            if (error is GamePackageError) throw error
            // §4.1: without the manifest a cached build may still start (single
            // player works offline; the game service re-checks the build
            // before any online match).
            val cached = record?.takeIf { installedBuildExists(slug) } ?: throw GamePackageError.Network
            val pkg = load(slug, cached.build)
            touch(slug)
            return Prepared(pkg, cached.release?.let(::decodeRelease))
        }

        if (release.killed == true) throw GamePackageError.Killed
        if (release.isRevoked) {
            remove(slug)
            throw GamePackageError.Revoked
        }
        release.minClient?.get(GamesApi.CLIENT)?.let { minimum ->
            if (isVersion(BuildConfig.VERSION_NAME, olderThan = minimum)) throw GamePackageError.ClientTooOld(minimum)
        }

        if (index[slug]?.build == release.build && installedBuildExists(slug)) {
            val pkg = runCatching { load(slug, release.build) }.getOrNull()
            if (pkg != null) {
                touch(slug)
                return Prepared(pkg, release)
            }
        }

        val archive = download(release, progress)
        try {
            progress(GamePreparePhase.Verifying)
            val installed = install(archive, release, slug)
            removeBuilds(slug, except = release.build)
            val previous = index[slug]
            index[slug] = Record(
                build = release.build,
                version = release.version,
                lastLaunch = System.currentTimeMillis(),
                bytes = installed.second,
                etag = previous?.etag,
                release = previous?.release,
                orientation = installed.first.manifest.orientation,
            )
            save()
            trim()
            return Prepared(installed.first, release)
        } finally {
            withContext(Dispatchers.IO) { archive.delete() }
        }
    }

    // ------------------------------------------------------------- Prewarm

    /**
     * §4.3: brings [slug] up to the server's current build in the background,
     * on an unmetered network only, never touching a build a running game uses.
     */
    fun prewarm(slug: String, api: GamesApi, context: Context) {
        if (prewarms[slug] != null) return
        prewarms[slug] = scope.launch {
            try {
                runPrewarm(slug, api, context)
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
            } finally {
                prewarms.remove(slug)
            }
        }
    }

    private suspend fun runPrewarm(slug: String, api: GamesApi, context: Context) {
        if (!GameDownloader.isUnmetered(context)) return
        val record = index[slug]
        val fresh = api.manifest(slug, if (installedBuildExists(slug)) record?.etag else null) as? GameManifestFetch.Fresh ?: return
        val release = fresh.release
        // Only remember the response once its build is on disk, so a 304
        // never points at a build that isn't.
        index[slug]?.takeIf { it.build == release.build }?.let { index[slug] = it.copy(etag = fresh.etag, release = fresh.raw) }
        if (release.killed == true) return
        if (release.isRevoked) {
            if (slug !in running) remove(slug)
            return
        }
        release.minClient?.get(GamesApi.CLIENT)?.let { if (isVersion(BuildConfig.VERSION_NAME, olderThan = it)) return }
        if (index[slug]?.build == release.build || index[slug]?.pendingBuild == release.build) return

        val archive = download(release) {}
        try {
            if (!GameDownloader.isUnmetered(context)) return
            val installed = install(archive, release, slug)
            val current = index[slug]
            index[slug] = if (current != null && current.build > 0 && current.build != release.build) {
                current.pendingBuild?.takeIf { it != release.build }?.let { old ->
                    withContext(Dispatchers.IO) { buildDirectory(slug, old).deleteRecursively() }
                }
                current.copy(
                    pendingBuild = release.build,
                    pendingBytes = installed.second,
                    pendingOrientation = installed.first.manifest.orientation,
                    pendingVersion = release.version,
                )
            } else {
                Record(
                    build = release.build,
                    version = release.version,
                    lastLaunch = current?.lastLaunch ?: 0,
                    bytes = installed.second,
                    orientation = installed.first.manifest.orientation,
                )
            }
            save()
            trim()
        } finally {
            withContext(Dispatchers.IO) { archive.delete() }
        }
    }

    /** Makes a prewarmed build current. Only at launch, so never mid-game. */
    private suspend fun promotePendingBuild(slug: String) {
        val record = index[slug] ?: return
        val pending = record.pendingBuild ?: return
        if (!buildDirectory(slug, pending).exists()) {
            index[slug] = record.copy(pendingBuild = null)
            save()
            return
        }
        val old = record.build
        index[slug] = record.copy(
            build = pending,
            bytes = record.pendingBytes ?: record.bytes,
            orientation = record.pendingOrientation ?: record.orientation,
            version = record.pendingVersion ?: record.version,
            pendingBuild = null,
            pendingBytes = null,
            pendingOrientation = null,
            pendingVersion = null,
            // The ETag and response cached were for the old build.
            etag = null,
            release = null,
        )
        save()
        if (old != pending) withContext(Dispatchers.IO) { buildDirectory(slug, old).deleteRecursively() }
    }

    fun markRunning(slug: String, isRunning: Boolean) {
        if (isRunning) running += slug else running -= slug
        bump()
    }

    fun isRunning(slug: String): Boolean = slug in running

    /** Deletes one game's files (a revoked build, or 设置 › 游戏缓存). */
    fun remove(slug: String) {
        prewarms.remove(slug)?.cancel()
        File(root, slug).deleteRecursively()
        index.remove(slug)
        save()
    }

    /** 设置 › 游戏缓存: everything not running, and partial downloads. */
    fun removeAll() {
        index.keys.filter { it !in running }.forEach(::remove)
        GameDownloader.partialDirectory(root).deleteRecursively()
        bump()
    }

    fun cachedOrientation(slug: String): String? = index[slug]?.let { it.pendingOrientation ?: it.orientation }

    val totalBytes: Long get() = index.values.sumOf { it.bytes + (it.pendingBytes ?: 0) }

    /** Installed games, most recently launched first. */
    val installed: List<Pair<String, Record>>
        get() = index.filter { it.value.build > 0 }.toList().sortedByDescending { it.second.lastLaunch }

    // ------------------------------------------------------------- Steps

    private fun decodeRelease(raw: String): GameRelease? =
        runCatching { NodelocApi.json.decodeFromString(GameRelease.serializer(), raw) }.getOrNull()

    private fun installedBuildExists(slug: String): Boolean {
        val build = index[slug]?.build ?: return false
        return build > 0 && buildDirectory(slug, build).isDirectory
    }

    private fun buildDirectory(slug: String, build: Int) = File(File(root, slug), build.toString())

    private fun touch(slug: String) {
        index[slug]?.let { index[slug] = it.copy(lastLaunch = System.currentTimeMillis()) }
        save()
    }

    private fun bump() {
        _version.value += 1
    }

    private fun save() {
        bump()
        val text = packageJson.encodeToString(indexSerializer, index)
        runCatching {
            val temp = File(root, "index.json.tmp")
            temp.writeText(text)
            if (!temp.renameTo(indexFile)) {
                indexFile.writeText(text)
                temp.delete()
            }
        }
    }

    private suspend fun load(slug: String, build: Int): GamePackage = withContext(Dispatchers.IO) {
        openPackage(buildDirectory(slug, build), slug, build, checkFiles = false)
    }

    private suspend fun download(release: GameRelease, progress: (GamePreparePhase) -> Unit): File {
        progress(GamePreparePhase.Downloading(0.0))
        val target = File(GameDownloader.partialDirectory(root), "game-${UUID.randomUUID()}.nlgame")
        try {
            GameDownloader.download(release.url, release.sha256.lowercase(), target, root) { fraction ->
                scope.launch { progress(GamePreparePhase.Downloading(fraction)) }
            }
        } catch (error: Throwable) {
            error.rethrowIfCancellation()
            throw GamePackageError.Download
        }
        progress(GamePreparePhase.Downloading(1.0))
        return target
    }

    private suspend fun install(archive: File, release: GameRelease, slug: String): Pair<GamePackage, Long> =
        withContext(Dispatchers.IO) {
            if (GameHash.hex(archive) != release.sha256.lowercase()) throw GamePackageError.Checksum
            val gameDirectory = File(root, slug)
            val temporary = File(gameDirectory, "${release.build}.tmp")
            val final = File(gameDirectory, release.build.toString())
            temporary.deleteRecursively()
            temporary.mkdirs()
            try {
                try {
                    GameZip.extract(archive, temporary)
                } catch (error: Exception) {
                    throw GamePackageError.Checksum
                }
                val checked = openPackage(temporary, slug, release.build, checkFiles = true)
                final.deleteRecursively()
                if (!temporary.renameTo(final)) throw GamePackageError.Checksum
                val moved = GamePackage(slug, release.build, final, checked.manifest, checked.fileHashes)
                moved to directorySize(final)
            } catch (error: Throwable) {
                temporary.deleteRecursively()
                throw error
            }
        }

    private fun removeBuilds(slug: String, except: Int) {
        File(root, slug).listFiles()?.filter { it.name != except.toString() }?.forEach { it.deleteRecursively() }
    }

    /** LRU by last launch, sparing running games and anything played within the week. */
    private fun trim() {
        var total = totalBytes
        if (total <= QUOTA_BYTES) return
        val cutoff = System.currentTimeMillis() - PROTECTED_MILLIS
        val candidates = index.filter { it.key !in running && it.value.lastLaunch < cutoff }
            .toList()
            .sortedBy { it.second.lastLaunch }
        for ((slug, record) in candidates) {
            if (total <= QUOTA_BYTES) break
            remove(slug)
            total -= record.bytes + (record.pendingBytes ?: 0)
        }
    }

    /**
     * Reads and checks a package directory. [checkFiles] hashes every file (at
     * install); a later launch trusts the files already checked and only
     * re-verifies the signed list, with pages and scripts re-hashed as served.
     */
    private fun openPackage(directory: File, gameId: String, build: Int, checkFiles: Boolean): GamePackage {
        val list = File(directory, "_signature/files.json")
        val signature = File(directory, "_signature/files.json.sig")
        if (!list.isFile) throw GamePackageError.BadSignature
        val listBytes = list.readBytes()
        val signatureBytes = if (signature.isFile) signature.readBytes() else ByteArray(0)
        if (!GameSignature.verify(listBytes, signatureBytes, GameSignature.trustedKeys)) throw GamePackageError.BadSignature
        val hashes = GameSignature.parseFileList(listBytes)

        if (checkFiles) {
            val present = hashAll(directory)
            // Nothing extra, nothing missing, nothing changed.
            if (present.keys != hashes.keys) {
                val odd = (present.keys - hashes.keys) + (hashes.keys - present.keys)
                throw GamePackageError.FileMismatch(odd.sorted().firstOrNull() ?: "?")
            }
            present.forEach { (path, hash) -> if (hashes[path] != hash) throw GamePackageError.FileMismatch(path) }
        }

        val manifest = runCatching {
            packageJson.decodeFromString(GameManifest.serializer(), File(directory, "manifest.json").readText())
        }.getOrNull()
        if (manifest == null || manifest.id != gameId || manifest.build != build) throw GamePackageError.BadManifest
        return GamePackage(gameId, build, directory, manifest, hashes)
    }

    /** Relative path → hash for every regular file outside `_signature/`. */
    private fun hashAll(directory: File): Map<String, String> {
        val base = directory.canonicalFile
        val result = mutableMapOf<String, String>()
        base.walkTopDown().forEach { file ->
            // A link could point anywhere; packages have no business with one.
            if (file.canonicalPath != file.absolutePath && file.absolutePath.startsWith(base.path)) {
                throw GamePackageError.FileMismatch(file.name)
            }
            if (!file.isFile) return@forEach
            val relative = file.path.removePrefix(base.path).trimStart(File.separatorChar).replace(File.separatorChar, '/')
            if (relative.startsWith("_signature/")) return@forEach
            result[relative] = GameHash.hex(file)
        }
        return result
    }

    private fun directorySize(directory: File): Long = directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** "3.8.0" < "3.10" — numeric, component by component. */
    fun isVersion(version: String, olderThan: String): Boolean {
        val lhs = version.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val rhs = olderThan.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(lhs.size, rhs.size)) {
            val a = lhs.getOrElse(i) { 0 }
            val b = rhs.getOrElse(i) { 0 }
            if (a != b) return a < b
        }
        return false
    }
}
