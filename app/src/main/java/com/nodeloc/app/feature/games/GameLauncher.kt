package com.nodeloc.app.feature.games

import android.content.Context
import android.webkit.WebSettings
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Lucide
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.ToastCenter
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.model.DirectoryApp
import com.nodeloc.app.core.network.ApiDirectoryApp
import com.nodeloc.app.core.util.runCatchingCancellable
import com.nodeloc.app.feature.nav.LoginGate
import com.nodeloc.app.feature.nav.LoginPromptContext
import java.time.Year
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/*
 * Starting a game (§5.1): kill switch → signed in → the declared-age gate →
 * this game's consent → GameActivity. The package is fetched inside the
 * container, where its progress shows on the loading screen.
 */

/**
 * The per-device answers the launch asks for, kept in one preferences file
 * ("games") outside the account: a declared birth year, each game's consent
 * and each game's mute.
 */
object GameGate {
    const val PREFS = "games"
    const val MINIMUM_AGE = 18
    private const val KEY_BIRTH_YEAR = "age.birthYear"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isAgeSatisfied(context: Context): Boolean {
        val year = prefs(context).getInt(KEY_BIRTH_YEAR, 0)
        return year > 0 && Year.now().value - year >= MINIMUM_AGE
    }

    fun declareBirthYear(context: Context, year: Int) = prefs(context).edit { putInt(KEY_BIRTH_YEAR, year) }

    /**
     * Keyed by the approved scopes too, so a game that gains a scope asks
     * again: consent is for what is shared, not for the name.
     */
    fun consentKey(slug: String, scopes: List<String>): String = "game.$slug.${scopes.sorted().joinToString(",")}"

    fun hasConsented(context: Context, launch: GameLaunch): Boolean =
        prefs(context).getBoolean(consentKey(launch.slug, launch.approvedScopes), false)

    fun recordConsent(context: Context, launch: GameLaunch) =
        prefs(context).edit { putBoolean(consentKey(launch.slug, launch.approvedScopes), true) }

    /** The cache list in 设置 › 小游戏 names games, which the package index doesn't. */
    fun rememberName(context: Context, slug: String, name: String) = prefs(context).edit { putString("name.$slug", name) }

    fun name(context: Context, slug: String): String? = prefs(context).getString("name.$slug", null)

    /** 清除本游戏数据: the consent for every scope set this game had, and its mute. */
    fun forget(context: Context, launch: GameLaunch, gameId: String) {
        val store = prefs(context)
        store.edit {
            store.all.keys.filter { it.startsWith("game.${launch.slug}.") }.forEach { remove(it) }
            remove("game.audio.muted.$gameId")
        }
    }
}

/**
 * `mini_games` from `/api/v1/mobile/flags?platform=android`, remembered
 * between launches. Off until the server has said otherwise: the container is
 * new on Android, and a switch the server can't reach must fail closed.
 */
object GameFlags {
    private const val KEY = "flag.miniGames"
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        _enabled.value = context.applicationContext.getSharedPreferences(GameGate.PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    }

    /** Failure is silent and leaves the last known value. */
    suspend fun refresh(context: Context) {
        init(context)
        val value = runCatchingCancellable { GamesApi(ServiceLocator.get.client.api).miniGamesFlag() }.getOrNull() ?: return
        _enabled.value = value
        context.applicationContext.getSharedPreferences(GameGate.PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY, value) }
    }
}

fun ApiDirectoryApp.gameLaunch(room: String? = null) = GameLaunch(
    slug = slug,
    name = name,
    logoUrl = logoUrl,
    approvedScopes = approvedScopes.orEmpty(),
    authorUsername = author?.username,
    room = room,
)

fun DirectoryApp.gameLaunch(room: String? = null) = GameLaunch(
    slug = slug,
    name = name,
    logoUrl = logoUrl,
    approvedScopes = approvedScopes.orEmpty(),
    authorUsername = author?.username,
    room = room,
)

/** The launch flow, raisable from any screen; its dialogs are drawn by [GameLaunchDialogs]. */
object GameLauncher {
    sealed interface Request {
        data class Age(val launch: GameLaunch) : Request
        data class Consent(val launch: GameLaunch) : Request
    }

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    fun launch(context: Context, launch: GameLaunch) {
        if (!GameFlags.enabled.value) {
            ToastCenter.show(R.string.game_unavailable)
            return
        }
        if (!ServiceLocator.get.client.auth.isAuthenticated) {
            LoginGate.show(LoginPromptContext.Game)
            return
        }
        if (!GameGate.isAgeSatisfied(context)) {
            _request.value = Request.Age(launch)
            return
        }
        if (!GameGate.hasConsented(context, launch)) {
            _request.value = Request.Consent(launch)
            return
        }
        open(context, launch)
    }

    /** The container, past every gate. */
    private fun open(context: Context, launch: GameLaunch) {
        val running = GameSession.current
        if (running != null && !running.isClosed && running.launch.slug != launch.slug) {
            ToastCenter.show(R.string.game_exit_current_first)
            return
        }
        GameActivity.start(context, launch)
    }

    fun ageDeclared(context: Context, year: Int) {
        GameGate.declareBirthYear(context, year)
        val pending = (_request.value as? Request.Age)?.launch
        _request.value = null
        if (pending != null && GameGate.isAgeSatisfied(context)) launch(context, pending)
    }

    fun agreed(context: Context, launch: GameLaunch) {
        GameGate.recordConsent(context, launch)
        _request.value = null
        open(context, launch)
    }

    fun dismiss() {
        _request.value = null
    }
}

/** The age and consent dialogs. Placed once, at the root of the main activity. */
@Composable
fun GameLaunchDialogs() {
    val request by GameLauncher.request.collectAsState()
    val context = LocalContext.current
    when (val current = request) {
        is GameLauncher.Request.Age -> AgeGateDialog(
            onConfirm = { year -> GameLauncher.ageDeclared(context, year) },
            onDismiss = GameLauncher::dismiss,
        )
        is GameLauncher.Request.Consent -> ConsentDialog(
            launch = current.launch,
            onAgree = { GameLauncher.agreed(context, current.launch) },
            onDismiss = GameLauncher::dismiss,
        )
        null -> Unit
    }
}

/**
 * 年龄确认: the forum doesn't carry a birth date, so the reader declares a
 * birth year, kept on this device only.
 */
@Composable
private fun AgeGateDialog(onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    val thisYear = remember { Year.now().value }
    var year by remember { mutableIntStateOf(thisYear - GameGate.MINIMUM_AGE) }
    val tooYoung = thisYear - year < GameGate.MINIMUM_AGE
    val years = remember { (thisYear downTo thisYear - 100).toList() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Nocturne.bg,
        title = { Text(stringResource(R.string.game_age_title), style = Type.heading(17), color = Nocturne.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.game_age_message, GameGate.MINIMUM_AGE),
                    style = Type.body(13),
                    color = Nocturne.textSecondary,
                )
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = (GameGate.MINIMUM_AGE - 2).coerceAtLeast(0))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp), state = listState) {
                    items(years) { value ->
                        val selected = value == year
                        Text(
                            value.toString(),
                            style = Type.body(16, if (selected) FontWeight.Bold else FontWeight.Normal),
                            color = if (selected) Nocturne.accent else Nocturne.text,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (selected) Nocturne.selected else Nocturne.bg)
                                .clickable { year = value }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                        )
                    }
                }
                if (tooYoung) {
                    Text(
                        stringResource(R.string.game_age_too_young, GameGate.MINIMUM_AGE),
                        style = Type.body(13),
                        color = Nocturne.danger,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(year) }, enabled = !tooYoung) {
                Text(stringResource(R.string.common_confirm), color = if (tooYoung) Nocturne.textTertiary else Nocturne.accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), color = Nocturne.textSecondary) }
        },
    )
}

/** 运行前确认: who made the game and, in plain words, what it may do. */
@Composable
private fun ConsentDialog(launch: GameLaunch, onAgree: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Nocturne.bg,
        title = { Text(stringResource(R.string.game_consent_title, launch.name), style = Type.heading(17), color = Nocturne.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                launch.authorUsername?.let {
                    Text(stringResource(R.string.game_consent_author, it), style = Type.body(13), color = Nocturne.textSecondary)
                }
                Text(stringResource(R.string.game_consent_message), style = Type.body(13), color = Nocturne.textSecondary)
                Text(stringResource(R.string.game_consent_can), style = Type.body(13, FontWeight.SemiBold), color = Nocturne.text)
                GameScopes.lines(launch.approvedScopes).forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                        Icon(Lucide.CircleCheck, null, tint = Nocturne.accent, modifier = Modifier.padding(top = 2.dp).size(14.dp))
                        Text(line, style = Type.body(13), color = Nocturne.text)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onAgree) { Text(stringResource(R.string.game_consent_agree), color = Nocturne.accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), color = Nocturne.textSecondary) }
        },
    )
}

/** Plain-language lines for the game scopes, for the consent and about dialogs. */
object GameScopes {
    @StringRes
    fun description(scope: String): Int? = when (scope) {
        "game.identity" -> R.string.game_scope_identity
        "game.realtime" -> R.string.game_scope_realtime
        "game.audio" -> R.string.game_scope_audio
        "game.haptics" -> R.string.game_scope_haptics
        "game.share" -> R.string.game_scope_share
        "game.energy.read" -> R.string.game_scope_energy_read
        "game.energy.stake" -> R.string.game_scope_energy_stake
        "game.energy.pay" -> R.string.game_scope_energy_pay
        "game.storage" -> R.string.game_scope_storage
        else -> null
    }

    @Composable
    fun lines(scopes: List<String>): List<String> {
        if (scopes.isEmpty()) return listOf(stringResource(R.string.game_scope_none))
        return scopes.map { scope -> description(scope)?.let { stringResource(it) } ?: scope }
    }
}

/**
 * §4.3 预热. Packages: while the app is in front on an unmetered network,
 * the config's `prewarm` list and the three games played most recently are
 * brought up to their current builds, at most every 30 minutes. The web view:
 * reading the default user agent loads the WebView provider, so the first
 * game doesn't pay for that on its loading screen.
 */
object GamePrewarmer {
    private const val INTERVAL_MILLIS = 30 * 60 * 1000L
    private const val RECENT_COUNT = 3
    private var lastRun = 0L
    private var warmed = false

    fun schedule(context: Context) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        if (now - lastRun < INTERVAL_MILLIS) return
        if (!GameFlags.enabled.value || !ServiceLocator.get.client.auth.isAuthenticated) return
        if (!GameGate.isAgeSatisfied(app) || !GameDownloader.isUnmetered(app)) return
        lastRun = now
        ServiceLocator.get.appScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            val api = GamesApi(ServiceLocator.get.client.api)
            val config = runCatchingCancellable { api.config() }.getOrNull()
            if (config?.enabled == false) return@launch
            val slugs = (config?.prewarm.orEmpty() + GamePackageManager.installed.take(RECENT_COUNT).map { it.first }).distinct()
            slugs.take(6).forEach { GamePackageManager.prewarm(it, api, app) }
        }
    }

    /** The games list is on screen; a game may well be next. */
    fun warmWebView(context: Context) {
        if (warmed) return
        warmed = true
        runCatching { WebSettings.getDefaultUserAgent(context.applicationContext) }
    }
}
