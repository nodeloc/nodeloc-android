package com.nodeloc.app.feature.games

import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Hand
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.VolumeX
import com.composables.icons.lucide.X
import com.nodeloc.app.BuildConfig
import com.nodeloc.app.R
import com.nodeloc.app.core.design.BlockUserDialog
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.RemoteAvatar
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.network.DiscourseConfig

/** Behind the loading screen and the page until the manifest names a colour. */
private val DEFAULT_GAME_BACKGROUND = Color(0xFF0B0F0E)

/** `#rrggbb` from the manifest. */
internal fun parseCssHex(raw: String?): Color? {
    val hex = raw?.trim()?.removePrefix("#")?.takeIf { it.length == 6 } ?: return null
    val value = hex.toLongOrNull(16) ?: return null
    return Color(0xFF000000 or value)
}

/**
 * What the game's activity shows (§5.1): the web view edge to edge, a
 * native loading screen over it until `nl.ready()`, the capsule, and the
 * native dialogs and sheets the game can ask for but never draw.
 */
@Composable
fun GameScreen(session: GameSession) {
    val background = parseCssHex(session.pkg?.manifest?.background) ?: DEFAULT_GAME_BACKGROUND
    val showsLoading = session.phase != GameSession.Phase.Running
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = WindowInsets.safeDrawing
    SideEffect {
        with(density) {
            val left = if (direction == LayoutDirection.Ltr) insets.getLeft(this, direction) else insets.getRight(this, direction)
            val right = if (direction == LayoutDirection.Ltr) insets.getRight(this, direction) else insets.getLeft(this, direction)
            session.safeArea = GameInsets(
                top = insets.getTop(this).toDp().value,
                right = right.toDp().value,
                bottom = insets.getBottom(this).toDp().value,
                left = left.toDp().value,
            )
        }
    }

    Box(Modifier.fillMaxSize().background(background)) {
        key(session.webViewGeneration) {
            session.webView?.let { view ->
                AndroidView(
                    factory = {
                        (view.parent as? ViewGroup)?.removeView(view)
                        view
                    },
                    // The session owns the view and destroys it on close.
                    onRelease = {},
                    modifier = Modifier.fillMaxSize().alpha(if (showsLoading) 0f else 1f),
                )
            }
        }

        AnimatedVisibility(visible = showsLoading, enter = fadeIn(), exit = fadeOut()) {
            GameLoadingView(session, background)
        }

        GameCapsule(
            session,
            Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(end = 10.dp, top = 6.dp)
                .onGloballyPositioned { coordinates ->
                    val bounds = coordinates.boundsInRoot()
                    with(density) {
                        session.capsuleRect = GameRect(
                            left = bounds.left.toDp().value,
                            top = bounds.top.toDp().value,
                            width = bounds.width.toDp().value,
                            height = bounds.height.toDp().value,
                        )
                    }
                },
        )

        session.toast?.let { text ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text,
                    style = Type.body(14, FontWeight.SemiBold),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.75f), CircleShape)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }

    GameDialogs(session)
    GameEnergySheets(session)
}

// ------------------------------------------------------------------- loading

/** Drawn natively so it shows at once: logo, name, progress; on failure 退出 / 重试. */
@Composable
private fun GameLoadingView(session: GameSession, background: Color) {
    Column(
        Modifier.fillMaxSize().background(background).padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        RemoteAvatar(
            DiscourseConfig.absoluteUrl(session.launch.logoUrl),
            session.launch.name.take(1),
            size = 84.dp,
            cornerRadius = 22.dp,
        )
        Spacer(Modifier.height(18.dp))
        Text(session.launch.name, style = Type.heading(18, FontWeight.Bold), color = Color.White)
        Spacer(Modifier.height(18.dp))
        when (val phase = session.phase) {
            is GameSession.Phase.Failed -> {
                Text(
                    phase.message,
                    style = Type.body(14),
                    color = Color.White.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LoadingButton(stringResource(R.string.game_exit_short), filled = false) { session.close() }
                    LoadingButton(stringResource(R.string.common_retry), filled = true) { session.retry() }
                }
            }
            else -> {
                val fraction = when (phase) {
                    is GameSession.Phase.Preparing -> (phase.step as? GamePreparePhase.Downloading)?.fraction ?: 0.0
                    else -> session.loadingProgress
                }
                LinearProgressIndicator(
                    progress = { fraction.toFloat() },
                    modifier = Modifier.width(200.dp),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.2f),
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(8.dp))
                val percent = (fraction * 100).toInt()
                val status = when (phase) {
                    is GameSession.Phase.Preparing -> when (val step = phase.step) {
                        GamePreparePhase.Checking -> stringResource(R.string.game_checking)
                        is GamePreparePhase.Downloading -> stringResource(R.string.game_downloading, (step.fraction * 100).toInt())
                        GamePreparePhase.Verifying -> stringResource(R.string.game_verifying)
                    }
                    else -> stringResource(R.string.game_loading, percent)
                }
                Text(status, style = Type.body(12), color = Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

@Composable
private fun LoadingButton(label: String, filled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 110.dp, height = 40.dp)
            .background(if (filled) Color.White else Color.White.copy(alpha = 0.15f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = Type.body(15, FontWeight.SemiBold), color = if (filled) Color.Black else Color.White)
    }
}

// ------------------------------------------------------------------- capsule

/** The shared capsule: 更多 (about, share, mute, block, clear data, exit) and ✕. */
@Composable
private fun GameCapsule(session: GameSession, modifier: Modifier) {
    var menuOpen by remember { mutableStateOf(false) }
    var blocking by remember { mutableStateOf(false) }
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.35f),
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
        modifier = modifier,
    ) {
        Row(Modifier.height(32.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                CapsuleButton(Lucide.EllipsisVertical, stringResource(R.string.common_more)) { menuOpen = true }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    MenuItem(Lucide.Info, stringResource(R.string.game_menu_about)) {
                        menuOpen = false
                        session.showsAbout = true
                    }
                    MenuItem(Lucide.Share2, stringResource(R.string.common_share)) {
                        menuOpen = false
                        session.share(session.launch.name, GameShareModule.inviteUrl(session.slug, null), null)
                    }
                    if (session.isMuted) {
                        MenuItem(Lucide.Volume2, stringResource(R.string.game_menu_unmute)) { session.setMuted(false) }
                    } else {
                        MenuItem(Lucide.VolumeX, stringResource(R.string.game_menu_mute)) { session.setMuted(true) }
                    }
                    if (session.launch.authorUsername != null) {
                        MenuItem(Lucide.Hand, stringResource(R.string.game_menu_block_author), danger = true) {
                            menuOpen = false
                            blocking = true
                        }
                    }
                    if (BuildConfig.DEBUG) {
                        MenuItem(Lucide.Timer, "DEBUG 休息提醒") {
                            menuOpen = false
                            session.debugTriggerPlayReminder()
                        }
                    }
                    MenuItem(Lucide.Trash2, stringResource(R.string.game_menu_clear_data), danger = true) {
                        menuOpen = false
                        session.clearData()
                    }
                    MenuItem(Lucide.CircleX, stringResource(R.string.game_menu_exit), danger = true) {
                        menuOpen = false
                        session.requestExit()
                    }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 7.dp).background(Color.White.copy(alpha = 0.3f)))
            CapsuleButton(Lucide.X, stringResource(R.string.common_close)) { session.requestExit() }
        }
    }
    val author = session.launch.authorUsername
    if (blocking && author != null) {
        BlockUserDialog(author, onDismiss = { blocking = false }, onBlocked = { session.close() })
    }
}

@Composable
private fun CapsuleButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(width = 44.dp, height = 32.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(17.dp))
    }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = if (danger) Nocturne.danger else Nocturne.text) },
        leadingIcon = { Icon(icon, null, tint = if (danger) Nocturne.danger else Nocturne.textSecondary) },
        onClick = onClick,
    )
}

// ------------------------------------------------------------------- dialogs

@Composable
private fun GameDialogs(session: GameSession) {
    val context = LocalContext.current

    if (session.isConfirmingExit) {
        GameAlert(
            title = stringResource(R.string.game_exit_title),
            body = session.exitGuardMessage ?: stringResource(R.string.game_exit_message),
            confirm = stringResource(R.string.game_exit_short),
            dismiss = stringResource(R.string.game_continue),
            danger = true,
            onConfirm = {
                session.isConfirmingExit = false
                session.close()
            },
            onDismiss = { session.isConfirmingExit = false },
        )
    }

    session.externalLink?.let { url ->
        GameAlert(
            title = stringResource(R.string.game_open_link_title),
            body = url,
            confirm = stringResource(R.string.game_open),
            dismiss = stringResource(R.string.common_cancel),
            onConfirm = {
                session.externalLink = null
                (context as? GameActivity)?.openExternal(url)
            },
            onDismiss = { session.externalLink = null },
        )
    }

    if (session.showsSignInPrompt) {
        GameAlert(
            title = stringResource(R.string.game_sign_in_title),
            body = stringResource(R.string.game_sign_in_message),
            confirm = stringResource(R.string.game_sign_in_go),
            dismiss = stringResource(R.string.common_cancel),
            onConfirm = session::startSignIn,
            onDismiss = session::cancelSignIn,
        )
    }

    if (session.showsPlayReminder) {
        GameAlert(
            title = stringResource(R.string.game_break_title),
            body = stringResource(R.string.game_break_message),
            confirm = stringResource(R.string.game_menu_exit),
            dismiss = stringResource(R.string.game_continue),
            onConfirm = {
                session.showsPlayReminder = false
                session.requestExit()
            },
            onDismiss = { session.showsPlayReminder = false },
        )
    }

    if (session.showsAbout) {
        AlertDialog(
            onDismissRequest = { session.showsAbout = false },
            containerColor = Nocturne.bg,
            title = { Text(session.launch.name, style = Type.heading(17), color = Nocturne.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    session.launch.authorUsername?.let {
                        Text(stringResource(R.string.game_consent_author, it), style = Type.body(13), color = Nocturne.textSecondary)
                    }
                    session.pkg?.manifest?.version?.let {
                        Text(stringResource(R.string.game_version, it), style = Type.body(13), color = Nocturne.textSecondary)
                    }
                    Text(stringResource(R.string.game_consent_can), style = Type.body(13, FontWeight.SemiBold), color = Nocturne.text)
                    GameScopes.lines(session.bridge?.grantedScopes?.toList()?.sorted() ?: session.launch.approvedScopes).forEach {
                        Text("· $it", style = Type.body(13), color = Nocturne.text)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { session.showsAbout = false }) {
                    Text(stringResource(R.string.common_close), color = Nocturne.accent)
                }
            },
        )
    }
}

@Composable
internal fun GameAlert(
    title: String,
    body: String,
    confirm: String,
    dismiss: String,
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Nocturne.bg,
        title = { Text(title, style = Type.heading(17), color = Nocturne.text) },
        text = { Text(body, style = Type.body(13), color = Nocturne.textSecondary) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirm, color = if (danger) Nocturne.danger else Nocturne.accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(dismiss, color = Nocturne.textSecondary) }
        },
    )
}
