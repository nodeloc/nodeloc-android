package com.nodeloc.app.feature.games

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * `game.audio` (§5.2, §6.4): sound effects and voice lines from a
 * [SoundPool] of 16 streams, decoded ahead of time so a card played and its
 * callout are heard together, plus one [MediaPlayer] for background music.
 *
 * Mixes with other apps' music by default (no audio focus asked for), the
 * way iOS's ambient session does; a manifest that asks for `"session":
 * "playback"` takes focus instead. Mute is per game and remembered.
 *
 * A file SoundPool can't decode (some long tracks are over its size limit)
 * is played through a short-lived MediaPlayer instead, so a voice line is
 * never silently dropped.
 */
class GameAudioModule(
    context: Context,
    private val pkg: GamePackage,
    private val scope: CoroutineScope,
) : GameBridgeModule {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(GameGate.PREFS, Context.MODE_PRIVATE)
    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    override val methods = setOf(
        "audio.preload", "audio.play", "audio.stop",
        "audio.bgm.play", "audio.bgm.pause", "audio.bgm.resume", "audio.bgm.stop",
        "audio.setMasterVolume", "audio.setMuted",
    )

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(VOICE_COUNT)
        .setAudioAttributes(attributes)
        .build()

    /** key → SoundPool sample id, or null once it is known SoundPool can't play it. */
    private val samples = mutableMapOf<String, CompletableDeferred<Int?>>()
    private val pendingLoads = mutableMapOf<Int, CompletableDeferred<Int?>>()
    private val loaded = mutableSetOf<Int>()

    /** handle → what is sounding for it. */
    private val streams = LinkedHashMap<Int, Int>()
    private val streamVolumes = mutableMapOf<Int, Float>()
    private val fallbackPlayers = mutableMapOf<Int, MediaPlayer>()

    private var bgm: MediaPlayer? = null
    private var bgmVolume = 1f
    private var bgmFade: Job? = null
    private var bgmWanted = false
    private var masterVolume = 1f
    private var nextHandle = 1
    private var suspended = false
    private var focusRequest: AudioFocusRequest? = null

    private val mutedKey get() = "game.audio.muted.${pkg.gameId}"
    // Without this the private setter and setMuted() below share a JVM signature.
    @set:JvmName("assignMuted")
    var isMuted: Boolean
        get() = prefs.getBoolean(mutedKey, false)
        private set(value) {
            prefs.edit().putBoolean(mutedKey, value).apply()
        }

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) loaded += sampleId
            pendingLoads.remove(sampleId)?.complete(if (status == 0) sampleId else null)
        }
    }

    /** Once, when the game opens: focus if the game wants it, then the manifest's preload list. */
    fun activate() {
        if (pkg.manifest.audio?.session == "playback") {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener { change ->
                    if (change == AudioManager.AUDIOFOCUS_LOSS) bgm?.pause()
                }
                .build()
            focusRequest = request
            runCatching { audioManager?.requestAudioFocus(request) }
        }
        pkg.manifest.audio?.preload?.takeIf { it.isNotEmpty() }?.let { keys -> scope.launch { preload(keys) } }
    }

    override suspend fun handle(method: String, params: GameBridgeParams): JsonElement? {
        when (method) {
            "audio.preload" -> preload(params.strings("keys"))
            "audio.play" -> {
                val key = params.string("key")
                val handle = params.int("handle") ?: nextHandle++
                play(
                    key = key,
                    handle = handle,
                    volume = (params.double("volume") ?: 1.0).toFloat(),
                    loop = params.bool("loop") ?: false,
                    rate = (params.double("rate") ?: 1.0).toFloat(),
                )
                return JsonPrimitive(handle)
            }
            "audio.stop" -> stop(params.int("handle") ?: throw GameBridgeError.invalid("handle"))
            "audio.bgm.play" -> playBgm(
                key = params.string("key"),
                volume = (params.double("volume") ?: 1.0).toFloat(),
                fadeMillis = (params.double("fadeMs") ?: 0.0).toLong(),
            )
            "audio.bgm.pause" -> {
                bgmWanted = false
                bgm?.takeIf { it.isPlaying }?.pause()
            }
            "audio.bgm.resume" -> {
                bgmWanted = bgm != null
                if (!suspended) bgm?.start()
            }
            "audio.bgm.stop" -> stopBgm()
            "audio.setMasterVolume" -> {
                val value = params.double("v") ?: params.double("volume") ?: throw GameBridgeError.invalid("v")
                masterVolume = value.toFloat().coerceIn(0f, 1f)
                applyVolume()
            }
            "audio.setMuted" -> setMuted(params.bool("muted") ?: false)
            else -> throw GameBridgeError(GameBridgeErrorCode.NOT_SUPPORTED, method)
        }
        return null
    }

    // ---------------------------------------------------------------- effects

    private suspend fun preload(keys: List<String>) {
        val waits = keys.mapNotNull { key ->
            samples[key] ?: run {
                val file = resolve(key) ?: return@mapNotNull null
                val deferred = CompletableDeferred<Int?>()
                samples[key] = deferred
                val id = pool.load(file.path, 1)
                if (id == 0) deferred.complete(null) else pendingLoads[id] = deferred
                deferred
            }
        }
        // A broken file must not hang the game's await forever.
        withTimeoutOrNull(LOAD_TIMEOUT_MILLIS) { waits.forEach { it.await() } }
    }

    private suspend fun play(key: String, handle: Int, volume: Float, loop: Boolean, rate: Float) {
        if (samples[key] == null) preload(listOf(key))
        val deferred = samples[key] ?: throw GameBridgeError.invalid("no sound $key")
        val sample = withTimeoutOrNull(LOAD_TIMEOUT_MILLIS) { deferred.await() }
        if (suspended) return
        val level = volume.coerceIn(0f, 1f)
        if (sample == null) {
            playFallback(key, handle, level, loop)
            return
        }
        val gain = if (isMuted) 0f else level * masterVolume
        // SoundPool's own range; the SDK allows 0.25–4.
        val stream = pool.play(sample, gain, gain, 1, if (loop) -1 else 0, rate.coerceIn(0.5f, 2f))
        if (stream != 0) {
            streams[handle]?.let { pool.stop(it) }
            streams[handle] = stream
            streamVolumes[stream] = level
            // Forget long-finished one-shots so the maps don't grow all session;
            // the pool itself only ever holds 16.
            while (streams.size > VOICE_COUNT * 4) {
                streams.remove(streams.keys.first())?.let { streamVolumes.remove(it) }
            }
        }
    }

    /** For a file SoundPool refused: decoded as it plays, released when done. */
    private fun playFallback(key: String, handle: Int, volume: Float, loop: Boolean) {
        val file = resolve(key) ?: throw GameBridgeError.invalid("no sound $key")
        val player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(file.path)
                isLooping = loop
                prepare()
            }
        }.getOrNull() ?: throw GameBridgeError.invalid("unreadable $key")
        val gain = if (isMuted) 0f else volume * masterVolume
        player.setVolume(gain, gain)
        player.setOnCompletionListener {
            it.release()
            fallbackPlayers.entries.removeAll { entry -> entry.value === it }
        }
        fallbackPlayers.remove(handle)?.release()
        fallbackPlayers[handle] = player
        player.start()
    }

    private fun stop(handle: Int) {
        streams.remove(handle)?.let {
            pool.stop(it)
            streamVolumes.remove(it)
        }
        fallbackPlayers.remove(handle)?.let { runCatching { it.stop() }; it.release() }
    }

    // ------------------------------------------------------ background music

    private fun playBgm(key: String, volume: Float, fadeMillis: Long) {
        val file = resolve(key) ?: throw GameBridgeError.invalid("no music $key")
        stopBgm()
        val player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(file.path)
                isLooping = true
                prepare()
            }
        }.getOrNull() ?: throw GameBridgeError.invalid("unreadable $key")
        bgmVolume = volume.coerceIn(0f, 1f)
        bgm = player
        bgmWanted = true
        if (fadeMillis > 0) {
            player.setVolume(0f, 0f)
            if (!suspended) player.start()
            bgmFade = scope.launch {
                val steps = 12
                for (step in 1..steps) {
                    delay(fadeMillis / steps)
                    val level = effectiveBgmVolume * step / steps
                    bgm?.takeIf { it === player }?.setVolume(level, level) ?: return@launch
                }
            }
        } else {
            player.setVolume(effectiveBgmVolume, effectiveBgmVolume)
            if (!suspended) player.start()
        }
    }

    private fun stopBgm() {
        bgmFade?.cancel()
        bgmWanted = false
        bgm?.let {
            runCatching { it.stop() }
            it.release()
        }
        bgm = null
    }

    private val effectiveBgmVolume: Float get() = if (isMuted) 0f else bgmVolume * masterVolume

    // ------------------------------------------------------------------ volume

    fun setMuted(muted: Boolean) {
        isMuted = muted
        applyVolume()
    }

    private fun applyVolume() {
        streams.values.forEach { stream ->
            val gain = if (isMuted) 0f else (streamVolumes[stream] ?: 1f) * masterVolume
            pool.setVolume(stream, gain, gain)
        }
        val gain = if (isMuted) 0f else masterVolume
        fallbackPlayers.values.forEach { runCatching { it.setVolume(gain, gain) } }
        bgmFade?.cancel()
        bgm?.setVolume(effectiveBgmVolume, effectiveBgmVolume)
    }

    // --------------------------------------------------------------- lifecycle

    /** The app went to the background: everything stops making sound. */
    fun suspend() {
        suspended = true
        streams.values.forEach { pool.stop(it) }
        streams.clear()
        streamVolumes.clear()
        fallbackPlayers.values.forEach { runCatching { it.stop() }; it.release() }
        fallbackPlayers.clear()
        bgm?.takeIf { it.isPlaying }?.pause()
    }

    fun resume() {
        suspended = false
        if (bgmWanted) bgm?.start()
    }

    /** Memory is tight: decoded samples go, and are loaded again on next use. */
    fun releaseSamples() {
        loaded.forEach { pool.unload(it) }
        loaded.clear()
        samples.entries.removeAll { it.value.isCompleted }
    }

    override fun reset() {
        streams.values.forEach { pool.stop(it) }
        streams.clear()
        streamVolumes.clear()
        fallbackPlayers.values.forEach { runCatching { it.stop() }; it.release() }
        fallbackPlayers.clear()
        stopBgm()
    }

    fun teardown() {
        reset()
        pendingLoads.values.forEach { it.complete(null) }
        pendingLoads.clear()
        pool.release()
        focusRequest?.let { request -> runCatching { audioManager?.abandonAudioFocusRequest(request) } }
    }

    // ------------------------------------------------------------------- files

    /** A key relative to the package root, with or without its extension. */
    private fun resolve(key: String): File? =
        pkg.resolve(key) ?: EXTENSIONS.firstNotNullOfOrNull { pkg.resolve("$key.$it") }

    companion object {
        const val VOICE_COUNT = 16
        private const val LOAD_TIMEOUT_MILLIS = 5_000L

        /** Tried when a key names a file without its extension ("sfx/deal"). */
        val EXTENSIONS = listOf("mp3", "m4a", "aac", "ogg", "wav")
    }
}
