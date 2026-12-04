package com.nodeloc.app.feature.games

import android.app.Activity
import android.content.ClipData
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.NodelocTheme
import com.nodeloc.app.core.design.ToastCenter
import com.nodeloc.app.core.design.ToastHost
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.nodeloc.app.core.util.AppLocale
import com.nodeloc.app.feature.nav.LoginGate
import com.nodeloc.app.feature.nav.LoginPromptContext
import java.io.File

/**
 * The game container (§5.1): one game, full screen, in its own activity so it
 * can take the orientation its manifest asks for (the rest of the app is
 * portrait) and hide the system bars without touching the main window.
 *
 * singleTop: an invite link for the game already open reaches it through
 * [onNewIntent] as a `share.invite` event, not as a second copy.
 */
class GameActivity : ComponentActivity(), GameHost {
    private var session: GameSession? = null

    override val activity: Activity get() = this

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launch = launchFrom(intent)
        // A cold start from Recents: there is nothing to resume a game from.
        if (launch == null || savedInstanceState != null) {
            finish()
            return
        }
        ServiceLocator.init(this)
        ToastCenter.attach(this)
        GamePackageManager.init(this)
        GameFlags.init(this)

        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val session = GameSession(launch, this)
        this.session = session
        onBackPressedDispatcher.addCallback(this) { session.requestExit() }

        setContent {
            NodelocTheme {
                Box(Modifier.fillMaxSize()) {
                    GameScreen(session)
                    ToastHost()
                }
            }
        }
        session.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val launch = launchFrom(intent) ?: return
        val session = session ?: return
        if (launch.slug == session.slug) {
            session.deliverInvite(launch.room)
        } else {
            ToastCenter.show(R.string.game_exit_current_first)
        }
    }

    override fun onResume() {
        super.onResume()
        session?.onResume()
    }

    override fun onPause() {
        session?.onPause()
        super.onPause()
    }

    // RUNNING_LOW is deprecated from API 34, where the system stops sending
    // it; on older releases it is the one warning a game in front gets.
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            session?.onTrimMemory()
        }
    }

    override fun onDestroy() {
        session?.close()
        session = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ host

    override fun applyOrientation(orientation: String?) {
        requestedOrientation = when (orientation) {
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }
    }

    override fun share(text: String, link: String, image: File?): Boolean {
        val send = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_TEXT, "$text\n$link")
            type = "text/plain"
        }
        image?.let { picture ->
            runCatching {
                // Through the app's file provider, from a copy: the package
                // directory itself is never handed to another app.
                val shared = File(cacheDir, "shared").apply { mkdirs() }
                val copy = File(shared, "game-invite.${picture.extension.lowercase()}")
                picture.copyTo(copy, overwrite = true)
                val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", copy)
                send.putExtra(Intent.EXTRA_STREAM, uri)
                send.clipData = ClipData.newRawUri(null, uri)
                send.type = "image/*"
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        // Android's sheet doesn't say whether anything was sent; opening it is what counts.
        return runCatching { startActivity(Intent.createChooser(send, null)) }.isSuccess
    }

    override fun openSignIn() {
        // Sign-in lives in the main activity; the gate is waiting there when the game closes.
        LoginGate.show(LoginPromptContext.Game)
        session?.close()
    }

    override fun finishGame() {
        if (!isFinishing) finish()
    }

    fun openExternal(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    }

    companion object {
        private const val EXTRA_SLUG = "slug"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_LOGO = "logo"
        private const val EXTRA_SCOPES = "scopes"
        private const val EXTRA_AUTHOR = "author"
        private const val EXTRA_ROOM = "room"

        fun start(context: Context, launch: GameLaunch) {
            val intent = Intent(context, GameActivity::class.java).apply {
                putExtra(EXTRA_SLUG, launch.slug)
                putExtra(EXTRA_NAME, launch.name)
                putExtra(EXTRA_LOGO, launch.logoUrl)
                putExtra(EXTRA_SCOPES, launch.approvedScopes.toTypedArray())
                putExtra(EXTRA_AUTHOR, launch.authorUsername)
                putExtra(EXTRA_ROOM, launch.room)
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }

        private fun launchFrom(intent: Intent?): GameLaunch? {
            val slug = intent?.getStringExtra(EXTRA_SLUG)?.takeIf { it.isNotBlank() } ?: return null
            return GameLaunch(
                slug = slug,
                name = intent.getStringExtra(EXTRA_NAME) ?: slug,
                logoUrl = intent.getStringExtra(EXTRA_LOGO),
                approvedScopes = intent.getStringArrayExtra(EXTRA_SCOPES)?.toList().orEmpty(),
                authorUsername = intent.getStringExtra(EXTRA_AUTHOR),
                room = intent.getStringExtra(EXTRA_ROOM),
            )
        }
    }
}
