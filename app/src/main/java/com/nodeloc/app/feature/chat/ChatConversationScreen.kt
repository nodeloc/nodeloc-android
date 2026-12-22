package com.nodeloc.app.feature.chat

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.nodeloc.app.feature.compose.EmojiOverlay
import com.nodeloc.app.feature.compose.EmojiCodeTransformation
import com.nodeloc.app.feature.compose.rememberEmojiUrls
import com.nodeloc.app.feature.compose.emojiAwareEdit
import com.nodeloc.app.feature.compose.insertText
import com.nodeloc.app.feature.compose.emojiPanelHeight
import com.composables.icons.lucide.Keyboard
import com.nodeloc.app.feature.compose.deleteBackward
import com.nodeloc.app.feature.compose.EmojiPanel
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.FileProvider
import com.composables.icons.lucide.Ban
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Film
import com.composables.icons.lucide.Flag
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Paperclip
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Reply
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.User
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.Video
import com.nodeloc.app.core.design.Avatar
import com.nodeloc.app.feature.node.nodeColor
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import com.nodeloc.app.core.network.ServerFeatures
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import com.composables.icons.lucide.Plus
import com.nodeloc.app.core.design.UploadProgressRing
import com.nodeloc.app.core.design.ToastCenter
import com.nodeloc.app.feature.media.ImageEditRenderer
import com.nodeloc.app.feature.media.VideoEditorDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.WifiOff
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Smile
import com.nodeloc.app.core.design.ReportDialog
import com.nodeloc.app.core.design.ReportTarget
import com.nodeloc.app.core.design.BlockUserDialog
import com.nodeloc.app.R
import com.nodeloc.app.core.network.isOfflineError
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.ConfirmDialog
import com.nodeloc.app.core.design.EmptyStateView
import com.nodeloc.app.core.design.HeaderIconButton
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.NodelocLoader
import com.nodeloc.app.core.design.Radius
import com.nodeloc.app.core.design.RemoteAvatar
import com.nodeloc.app.core.design.RemoteImage
import com.nodeloc.app.core.design.Space
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.design.rememberTapSafeOverscroll
import com.nodeloc.app.core.design.rememberDismissKeyboardOnPullDown
import com.nodeloc.app.core.html.plainTextFromHtml
import com.nodeloc.app.core.html.InlineText
import com.nodeloc.app.core.html.PostBlock
import com.nodeloc.app.core.html.PostHtmlParser
import com.nodeloc.app.core.html.PostInline
import com.nodeloc.app.core.model.ChatMessage
import com.nodeloc.app.core.model.ChatNodeRoom
import com.nodeloc.app.core.model.ChatUser
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.util.DiscourseFormat
import com.nodeloc.app.core.util.runCatchingCancellable
import com.nodeloc.app.feature.compose.EmojiPickerSheet
import com.nodeloc.app.feature.compose.insertEmoji
import com.nodeloc.app.feature.media.ImageViewerOverlay
import com.nodeloc.app.feature.nav.Navigator
import com.composables.icons.lucide.Play
import com.nodeloc.app.core.model.DiscourseUpload
import com.nodeloc.app.feature.media.VideoViewerOverlay
import com.nodeloc.app.feature.media.ImageEditorDialog
import androidx.compose.foundation.layout.heightIn
import com.nodeloc.app.feature.media.RemoteVideoPreview
import com.nodeloc.app.feature.media.RemoteVideoPreviews
import com.nodeloc.app.feature.media.formatClock
import androidx.compose.ui.graphics.Color
import coil3.compose.AsyncImage

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatConversationScreen(
    channelId: Int,
    messageId: Int?,
    threadId: Int?,
    navigator: Navigator,
) {
    val viewModel: ChatViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val me = com.nodeloc.app.ServiceLocator.get.session.username
    var viewerImages by remember { mutableStateOf<List<String>>(emptyList()) }
    var viewerVideo by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf(TextFieldValue()) }
    var emojiPickerOpen by remember { mutableStateOf(false) }
    // The emoji in the keyboard's place, as opposed to the sheet above, which
    // is now only where its search lives.
    var emojiPanel by remember { mutableStateOf(false) }
    // The site's emoji drawn in the field as pictures; see EmojiField.
    val emojiUrls = rememberEmojiUrls()
    val emojiShown = remember(emojiUrls) { EmojiCodeTransformation(emojiUrls) }
    var draftLayout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    val scope = rememberCoroutineScope()
    var attachMenuOpen by remember { mutableStateOf(false) }
    // Held by the screen: the sheet that opens them closes on the tap.
    var reportingMessage by remember { mutableStateOf<Int?>(null) }
    var blockingUser by remember { mutableStateOf<String?>(null) }
    var trimmingVideo by remember { mutableStateOf<Uri?>(null) }
    var editingBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    /** PNG in, PNG out: flattening one to JPEG would fill its transparency. */
    var editingPng by remember { mutableStateOf(false) }
    var decodingImage by remember { mutableStateOf(false) }

    var channelMenuOpen by remember { mutableStateOf(false) }
    var membersOpen by remember { mutableStateOf(false) }
    var levelPickerOpen by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var leavingNode by remember { mutableStateOf(false) }
    /** Set for a node's group chat, which swaps the menu and may close the composer. */
    val room = state.channel?.node

    /** The message whose menu is open, and where its bubble is, if any. */
    var acting by remember { mutableStateOf<Pair<ChatMessage, Rect>?>(null) }
    var reactingTo by remember { mutableStateOf<ChatMessage?>(null) }
    var deleting by remember { mutableStateOf<ChatMessage?>(null) }
    val clipboard = LocalClipboardManager.current

    // One list: history, the "new messages" mark, and whatever this device has
    // sent and the server has not confirmed. Built here rather than in three
    // `item` blocks so that the anchor an older page has to be restored
    // against is a plain index into it.
    val rows = remember(state.visibleMessages, state.pending, state.isLoadingOlder, state.unreadFrom) {
        buildList {
            if (state.isLoadingOlder) add(ChatRow.Loading)
            val unreadFrom = state.unreadFrom
            val visible = state.visibleMessages
            visible.forEachIndexed { index, message ->
                val previous = visible.getOrNull(index - 1)
                val next = visible.getOrNull(index + 1)
                val day = chatDay(message.createdAt)
                val newDay = day != null && day != chatDay(previous?.createdAt)
                if (newDay) add(ChatRow.Day(day))
                val marked = unreadFrom != null && message.id > unreadFrom && none { it is ChatRow.Divider }
                if (marked) add(ChatRow.Divider(message.id))
                // The unread mark splits a run as well: the next message is
                // under a line, so it cannot lean on the name above the line.
                val nextMarked = unreadFrom != null && next != null &&
                    message.id <= unreadFrom && next.id > unreadFrom
                add(
                    ChatRow.Message(
                        message,
                        first = newDay || marked || !chatSameRun(previous, message),
                        last = nextMarked || !chatSameRun(message, next),
                    ),
                )
            }
            val lastIsMine = visible.lastOrNull()?.user?.username == me
            state.pending.forEachIndexed { index, pending ->
                add(ChatRow.Pending(pending, first = index == 0 && !lastIsMine))
            }
        }
    }

    // Same treatment as a topic reply: a camera JPEG is re-encoded upright and
    // at a sane size rather than sent whole and sideways, PNG stays PNG so a
    // screenshot keeps its transparency, and a GIF passes through untouched
    // because decoding it to a bitmap would send one frame of it.
    val onPickedImage: (Uri) -> Unit = picked@{ uri ->
        val sourceMime = context.contentResolver.getType(uri) ?: "image/jpeg"
        // An animated GIF goes up as it is. The editor works on a single
        // bitmap, so opening one there would quietly hand back the first frame
        // and call it a picture.
        if (sourceMime == "image/gif") {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                        .getOrNull()
                }
                if (bytes == null) ToastCenter.show(R.string.error_action_failed)
                else viewModel.sendMedia(bytes, "chat.gif", sourceMime)
            }
            return@picked
        }
        // Everything else goes through the same editor a post uses: crop and
        // annotate before it is sent, not after it is somebody else's to read.
        // Decoding a phone-camera JPEG takes long enough to freeze the
        // conversation if it happens on this thread.
        decodingImage = true
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) { ImageEditRenderer.decodeUpright(context, uri) }
            decodingImage = false
            if (bitmap == null) {
                ToastCenter.show(R.string.error_action_failed)
            } else {
                editingPng = sourceMime == "image/png"
                editingBitmap = bitmap
            }
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let(onPickedImage)
    }
    // Saved: the camera app can push this one out of memory, and the shot
    // comes back to a screen that no longer knows where it asked for it.
    var cameraShot by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val shot = cameraShot
        if (taken && shot != null) onPickedImage(shot)
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { trimmingVideo = it }
    }

    LaunchedEffect(channelId) { viewModel.bind(channelId, messageId, threadId) }

    // Opening a conversation lands at its end, and gets there without playing
    // the history back: `animateScrollToItem` from the top flings through every
    // message that has ever been sent. Keyed on the last message's id as well
    // as the count, because the cached snapshot and the network answer often
    // hold the same number of messages — and when they do, a count-keyed
    // effect never fires and the view keeps the snapshot's position under the
    // new content.
    /**
     * Whether the view follows the end of the conversation.
     *
     * True until the reader scrolls away from it, and true again the moment
     * they come back — which is the whole rule. The old flag was "have we
     * landed once", and the first landing happened on the *cached* page: the
     * network answer arrived a moment later with messages the snapshot did not
     * have, the one-shot had already been spent, and the new ones sat below
     * the fold. Leaving and re-entering worked only because by then the cache
     * held the newer page.
     */
    var stickToEnd by remember(channelId) { mutableStateOf(true) }
    var jumpedToTarget by remember(channelId) { mutableStateOf(messageId == null) }
    val lastMessageId = state.visibleMessages.lastOrNull()?.id

    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) to info.totalItemsCount
        }.collect { (last, total) ->
            if (total > 0) stickToEnd = last >= total - 2
        }
    }

    LaunchedEffect(rows.size, lastMessageId) {
        // The row index, not the message index: the list also carries the
        // unread mark and anything still being sent.
        val last = rows.lastIndex
        if (last < 0) return@LaunchedEffect

        // A notification names a message. The fetch centres the page on it,
        // and scrolling past it to the bottom would land the reader on
        // whatever happened to be newest instead.
        if (!jumpedToTarget) {
            val target = rows.indexOfFirst { it is ChatRow.Message && it.message.id == messageId }
            if (target >= 0) {
                jumpedToTarget = true
                stickToEnd = false
                listState.scrollToItem(target)
                return@LaunchedEffect
            }
        }

        if (!stickToEnd) return@LaunchedEffect
        listState.scrollToEnd(last)
        // Anything without a declared size — a link preview, an upload the
        // server never measured — settles a frame or two late. Hold the end
        // down while that happens, and stop the moment the reader takes the
        // scroll back.
        withTimeoutOrNull(1_000) {
            snapshotFlow { listState.canScrollForward }
                .collect { if (it && stickToEnd) listState.scrollToEnd(rows.lastIndex) }
        }
    }

    // Older history, asked for as the top comes into view. The page arrives
    // above everything on screen, which in a list measured from the top means
    // the content the reader was looking at is pushed down by exactly the
    // height of what was added — so the message that was at the top is put
    // back where it was, by id rather than by index.
    var anchor by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // Keyed on the flag as well as the list: a snapshot flow of the index only
    // emits when the index *changes*, and a conversation short enough to open
    // already at its top never changed it — so the first page the server said
    // it could follow was never asked for.
    LaunchedEffect(listState, state.canLoadMorePast) {
        if (!state.canLoadMorePast) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .collect { index ->
                if (index > 2) return@collect
                // Read through the view model, never through the `state` this
                // effect closed over: a LaunchedEffect keyed on the list keeps
                // the composition it started in, so the captured copy still
                // held the first page's oldest message — every scroll to the
                // top asked for the same page again, and the second answer,
                // being entirely messages already held, looked like the end of
                // the conversation.
                val messages = viewModel.state.value.messages
                anchor = messages.firstOrNull()?.id
                    ?.let { it to listState.firstVisibleItemScrollOffset }
                viewModel.loadOlder()
            }
    }
    LaunchedEffect(state.visibleMessages.firstOrNull()?.id) {
        val (anchorId, offset) = anchor ?: return@LaunchedEffect
        val index = rows.indexOfFirst { it is ChatRow.Message && it.message.id == anchorId }
        anchor = null
        if (index > 0) listState.scrollToItem(index, offset)
    }

    // Read as far as the reader actually got. Opening the channel is not the
    // claim — reaching the end of it is.
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.layoutInfo.let { it.visibleItemsInfo.lastOrNull()?.index to it.totalItemsCount }
        }
            .collect { (last, total) ->
                if (last != null && total > 0 && last >= total - 1 && viewModel.state.value.atNewest) {
                    viewModel.markReadToBottom()
                }
            }
    }

    // The keyboard shortens the list rather than covering it, and a shortened
    // list keeps its top — so the last message, the one being replied to, slides
    // out of sight. Keyed on the inset itself rather than on a visible/hidden
    // flag: it changes every frame of the keyboard's own animation, so the
    // conversation rides up with it instead of jumping afterwards.
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(imeBottom) {
        if (imeBottom > 0 && state.visibleMessages.isNotEmpty()) {
            listState.scrollToEnd(state.visibleMessages.lastIndex)
        }
    }

    val density = LocalDensity.current
    val panelHeight = emojiPanelHeight(emojiPanel) { emojiPanel = false }
    var headerHeight by remember { mutableIntStateOf(0) }
    var composerHeight by remember { mutableIntStateOf(0) }
    // Where this screen sits in the window: a bubble reports its bounds in the
    // window's terms, and the menu that opens beside it is laid out in ours.
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    val inbox by ServiceLocator.get.messageCenter.state.collectAsState()
    val summary = inbox.channels.firstOrNull { it.id == channelId }
    // Two people need no names: every bubble on the left is the other one.
    val oneToOne = summary?.isDirectMessage == true && summary.memberUsernames.count { it != me } <= 1
    var highlightId by remember { mutableStateOf<Int?>(null) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    // Choosing to reply is choosing to type: the keyboard comes up with the
    // quote instead of waiting for a second tap on the field.
    LaunchedEffect(state.replyTo?.id, state.editing?.id) {
        if (state.replyTo != null || state.editing != null) {
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
    }

    // The composer grows — a second line, a quote above it — and the list's
    // bottom padding grows with it. Someone at the end stays at the end.
    LaunchedEffect(composerHeight) {
        if (stickToEnd && rows.isNotEmpty()) listState.scrollToEnd(rows.lastIndex)
    }

    // What arrived while the reader was up in the history.
    var seenUpTo by remember(channelId) { mutableIntStateOf(0) }
    LaunchedEffect(stickToEnd, lastMessageId) {
        if (stickToEnd) seenUpTo = lastMessageId ?: 0
    }
    val newBelow = if (stickToEnd) 0 else state.visibleMessages.count { it.id > seenUpTo && it.user?.username != me }

    val jumpTo: (Int) -> Unit = { id ->
        val index = rows.indexOfFirst { it is ChatRow.Message && it.message.id == id }
        if (index < 0) {
            ToastCenter.show(R.string.chat_original_not_loaded)
        } else {
            scope.launch {
                stickToEnd = false
                listState.animateScrollToItem(index)
                highlightId = id
                delay(1_400)
                if (highlightId == id) highlightId = null
            }
        }
    }

    // The day each row belongs to, for the label that rides at the top while
    // the history scrolls.
    val rowDays = remember(rows) {
        var day: LocalDate? = null
        rows.map { row ->
            when (row) {
                is ChatRow.Day -> day = row.day
                is ChatRow.Message -> chatDay(row.message.createdAt)?.let { day = it }
                else -> Unit
            }
            day
        }
    }
    var dayShown by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            dayShown = true
        } else {
            delay(900)
            dayShown = false
        }
    }

    val openInfo: () -> Unit = {
        val others = state.members.filterNot { it.username == me }
        when {
            room != null -> viewModel.resolveNode { id, slug -> navigator.openNode(id, slug) }
            others.size == 1 -> navigator.openProfile(others.single().username)
            others.size > 1 -> membersOpen = true
            else -> channelMenuOpen = true
        }
    }

    BackHandler(enabled = acting != null) { acting = null }
    BackHandler(enabled = emojiPanel && acting == null) { emojiPanel = false }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Nocturne.bg)
            .onGloballyPositioned { rootOrigin = it.positionInWindow() },
    ) {
        val rootHeight = constraints.maxHeight
        val headerDp = with(density) { headerHeight.toDp() }
        val composerDp = with(density) { composerHeight.toDp() }
        CompositionLocalProvider(LocalChatBubbleWidth provides maxWidth * CHAT_BUBBLE_FRACTION) {
            if (state.isLoading && state.visibleMessages.isEmpty()) {
                Box(
                    Modifier.fillMaxSize().padding(top = headerDp, bottom = composerDp),
                    contentAlignment = Alignment.Center,
                ) {
                    NodelocLoader(height = 48.dp)
                }
            } else if (state.error != null && state.visibleMessages.isEmpty()) {
                // With no cached snapshot and no network this used to be an
                // empty list under a working composer: nothing said the
                // conversation had failed to load rather than being new.
                val offline = state.error?.isOfflineError() == true
                Box(Modifier.fillMaxSize().padding(top = headerDp, bottom = composerDp)) {
                    EmptyStateView(
                        icon = if (offline) Lucide.WifiOff else Lucide.CircleAlert,
                        title = stringResource(if (offline) R.string.error_offline else R.string.chat_load_failed),
                        retryLabel = stringResource(R.string.common_retry),
                        onRetry = viewModel::retry,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    // Down only. `imeNestedScroll` used to be here and drags
                    // both ways, so scrolling up through the history hauled the
                    // keyboard back into view a notch at a time — see
                    // rememberDismissKeyboardOnPullDown.
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(rememberDismissKeyboardOnPullDown()),
                    // The header and the composer float over the list, so the
                    // room they take is padding inside it: the first and last
                    // messages clear them, and everything between passes under.
                    // Rows carry their own gap above — tight inside a run from
                    // one person, wider between runs — so the list adds none.
                    contentPadding = PaddingValues(
                        start = Space.s3,
                        end = Space.s3,
                        top = headerDp,
                        bottom = composerDp + 4.dp,
                    ),
                    overscrollEffect = rememberTapSafeOverscroll(),
                ) {
                    items(rows, key = ChatRow::key) { row ->
                        when (row) {
                            is ChatRow.Loading ->
                                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                                    NodelocLoader(height = 20.dp)
                                }

                            is ChatRow.Day ->
                                Box(
                                    Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    DayPill(chatDayLabel(row.day))
                                }

                            is ChatRow.Divider -> UnreadDivider()

                            is ChatRow.Message -> MessageBubble(
                                message = row.message,
                                isMine = row.message.user?.username == me,
                                first = row.first,
                                last = row.last,
                                showSender = !oneToOne,
                                highlighted = highlightId == row.message.id,
                                canReply = room?.deny == null,
                                onOpenImage = { url -> viewerImages = listOf(url) },
                                onOpenVideo = { url -> viewerVideo = url },
                                onOpenLink = { navigator.openUrl(context, it) },
                                onOpenMention = { navigator.openProfile(it) },
                                onOpenProfile = { navigator.openProfile(it) },
                                onMention = { draft = insertMention(draft, it) },
                                onAct = { bounds -> acting = row.message to bounds },
                                onSwipeReply = { viewModel.startReply(row.message) },
                                onOpenQuoted = jumpTo,
                                onReact = { emoji -> viewModel.react(row.message, emoji) },
                            )

                            is ChatRow.Pending -> PendingBubble(row.message, row.first)
                        }
                    }
                }
            }
        }

        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { headerHeight = it.height }
                // Solid behind the status bar and the controls, clearing below
                // them: the conversation slides away under the header rather
                // than stopping at a line. Solid, not nearly: at nine parts in ten
                // the words underneath could still be read through the title.
                .background(
                    Brush.verticalGradient(
                        0f to Nocturne.bg,
                        0.8f to Nocturne.bg,
                        1f to Nocturne.bg.copy(alpha = 0f),
                    ),
                )
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 6.dp, bottom = 14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.s3),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.s3),
            ) {
                ChatDisc(Lucide.ArrowLeft, stringResource(R.string.common_back), onClick = navigator::back)
                // In a thread the header names the thread and keeps the channel
                // under it: a reply tree that looked exactly like the channel gave
                // no clue which of the two the composer was about to post to.
                val openThread = state.threads.firstOrNull { it.id == state.openThreadId }
                val showAvatar = state.openThreadId == null && summary != null
                Row(
                    Modifier
                        .weight(1f)
                        .height(ChatControlSize)
                        .clip(CircleShape)
                        .background(Nocturne.surface)
                        .border(1.dp, Nocturne.divider, CircleShape)
                        // The pill is the conversation, so it opens what the
                        // conversation is: the node, the person, or its people.
                        .clickable(onClick = openInfo)
                        .padding(start = if (showAvatar) 6.dp else 14.dp, end = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.s3),
                ) {
                    if (summary != null && showAvatar) {
                        // A node room wears the node's square, as it does in the list.
                        val ground = if (summary.nodeSlug != null && summary.avatarUrl == null) {
                            nodeColor(summary.nodeColorHex)
                        } else {
                            null
                        }
                        when {
                            ground != null ->
                                Avatar(summary.letter, size = 32.dp, cornerRadius = 9.dp, bg = ground, fg = Nocturne.neutral100)
                            summary.nodeSlug != null ->
                                RemoteAvatar(summary.avatarUrl, summary.letter, size = 32.dp, cornerRadius = 9.dp)
                            else -> RemoteAvatar(summary.avatarUrl, summary.letter, size = 32.dp)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                state.openThreadId == null -> state.title.ifEmpty { stringResource(R.string.chat_title) }
                                else -> openThread?.title
                                    ?: openThread?.originalMessage?.excerpt?.let(::plainTextFromHtml)
                                    ?: stringResource(R.string.chat_thread)
                            },
                            style = Type.body(14, FontWeight.SemiBold),
                            color = Nocturne.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // Who is at the other end, right now, takes the line
                        // under the name while it lasts. Presence is all the
                        // server offers — there is no "typing" event, only
                        // having the composer open.
                        val typing = when {
                            state.typing.isEmpty() -> null
                            state.typing.size == 1 -> stringResource(R.string.chat_typing_one, state.typing.first())
                            else -> pluralStringResource(R.plurals.chat_typing_many, state.typing.size, state.typing.size)
                        }
                        val under = typing ?: when {
                            state.openThreadId != null -> state.title.takeIf { it.isNotEmpty() }
                            room != null -> pluralStringResource(R.plurals.chat_node_subtitle, room.memberCount, room.memberCount)
                            else -> null
                        }
                        if (under != null) {
                            Text(
                                under,
                                style = Type.body(11),
                                color = if (typing != null) Nocturne.accent else Nocturne.muted(0.5f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (state.openThreadId != null) {
                    ChatDisc(Lucide.X, stringResource(R.string.chat_leave_thread)) { viewModel.openThread(null) }
                }
                ChatDisc(Lucide.EllipsisVertical, stringResource(R.string.common_more)) { channelMenuOpen = true }
            }
            if (ServerFeatures.CHAT_THREADS && state.threads.isNotEmpty() && state.openThreadId == null) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Space.page, vertical = Space.s2),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    overscrollEffect = rememberTapSafeOverscroll(),
                ) {
                    items(state.threads, key = { it.id }) { thread ->
                        Column(
                            Modifier
                                .width(160.dp)
                                .clip(RoundedCornerShape(Radius.md))
                                .background(Nocturne.surface)
                                .clickable { viewModel.openThread(thread.id) }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                thread.title ?: thread.originalMessage?.excerpt?.let(::plainTextFromHtml) ?: stringResource(R.string.chat_thread),
                                style = Type.body(12, FontWeight.Medium),
                                color = Nocturne.text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    pluralStringResource(
                                        R.plurals.common_replies_count,
                                        thread.replyCount ?: 0,
                                        thread.replyCount ?: 0,
                                    ),
                                    style = Type.body(11),
                                    color = Nocturne.muted(0.45f),
                                )
                                // A thread keeps its own unread, which the channel's
                                // badge does not carry — without this the only way
                                // to find a new reply was to open every thread.
                                val unread = thread.currentUserMembership?.unreadCount ?: 0
                                if (unread > 0) {
                                    Box(
                                        Modifier
                                            .clip(CircleShape)
                                            .background(Nocturne.accent)
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            if (unread > 99) "99+" else "$unread",
                                            style = Type.body(10, FontWeight.SemiBold),
                                            color = Nocturne.bg,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // The day the top of the screen belongs to, while the history moves.
        // Derived: the index changes on every frame of a scroll and the day it
        // falls in almost never does.
        val topDay by remember(rowDays) { derivedStateOf { rowDays.getOrNull(listState.firstVisibleItemIndex) } }
        androidx.compose.animation.AnimatedVisibility(
            visible = dayShown && topDay != null && listState.canScrollBackward,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = headerDp),
        ) {
            topDay?.let { DayPill(chatDayLabel(it)) }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = !stickToEnd && rows.isNotEmpty(),
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = Space.s4, bottom = composerDp + 8.dp),
        ) {
            Box {
                ChatDisc(Lucide.ChevronDown, stringResource(R.string.chat_scroll_to_latest)) {
                    scope.launch {
                        // Close enough to watch it travel; from far up the
                        // history that would be every message flying past.
                        val far = rows.lastIndex - listState.firstVisibleItemIndex > 40
                        if (!far) listState.animateScrollToItem(rows.lastIndex)
                        listState.scrollToEnd(rows.lastIndex)
                    }
                }
                if (newBelow > 0) {
                    Text(
                        if (newBelow > 99) "99+" else "$newBelow",
                        style = Type.body(10, FontWeight.SemiBold),
                        color = Nocturne.bg,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = (-8).dp)
                            .clip(CircleShape)
                            .background(Nocturne.accent)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { composerHeight = it.height }
                .background(
                    Brush.verticalGradient(
                        0f to Nocturne.bg.copy(alpha = 0f),
                        0.25f to Nocturne.bg,
                        1f to Nocturne.bg,
                    ),
                )
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding()
                .padding(top = 12.dp),
        ) {
            // A reader who may look but not post gets the reason where the
            // composer would be, rather than a field that refuses on send.
            if (room?.deny != null) NodeChatDenied(room) else Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.s3).padding(bottom = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(Space.s3),
            ) {
                val fieldShape = RoundedCornerShape(ChatControlSize / 2)
                Column(
                    Modifier
                        .weight(1f)
                        .clip(fieldShape)
                        .background(Nocturne.surface)
                        .border(1.dp, Nocturne.divider, fieldShape),
                ) {
                    // What the next message will do, when it is not simply a
                    // new one. Inside the field's own outline: it is part of
                    // what is being written, not a banner over the chat.
                    val composing = state.editing ?: state.replyTo
                    if (composing != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.s3),
                        ) {
                            Icon(
                                if (state.editing != null) Lucide.Pencil else Lucide.Reply,
                                null,
                                tint = Nocturne.accent,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (state.editing != null) {
                                        stringResource(R.string.chat_editing)
                                    } else {
                                        stringResource(
                                            R.string.chat_replying_to,
                                            composing.user?.name?.takeIf { it.isNotBlank() }
                                                ?: composing.user?.username.orEmpty(),
                                        )
                                    },
                                    style = Type.body(12, FontWeight.SemiBold),
                                    color = Nocturne.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    composing.cooked?.let(::plainTextFromHtml)?.takeIf { it.isNotBlank() }
                                        ?: composing.message?.takeIf { it.isNotBlank() }
                                        ?: ("[" + stringResource(R.string.compose_image) + "]"),
                                    style = Type.body(12),
                                    color = Nocturne.muted(0.55f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            ChatFieldIcon(Lucide.X, stringResource(R.string.common_cancel), size = 32.dp) {
                                if (state.editing != null) draft = TextFieldValue()
                                viewModel.cancelCompose()
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        // The site's own emoji, custom ones included: the picker reads
                        // `emojis.json`, which is where nodeloc's own sets live, and what
                        // it inserts is the `:shortcode:` the server cooks back into the
                        // right picture.
                        // One key, two faces: it offers whichever of the two
                        // is not showing.
                        ChatFieldIcon(
                            if (emojiPanel) Lucide.Keyboard else Lucide.Smile,
                            stringResource(if (emojiPanel) R.string.emoji_show_keyboard else R.string.compose_emoji),
                        ) {
                            if (emojiPanel) {
                                runCatching { focus.requestFocus() }
                                keyboard?.show()
                            } else {
                                emojiPanel = true
                                keyboard?.hide()
                            }
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { typed ->
                                val it = emojiAwareEdit(draft, typed, emojiUrls)
                                draft = it
                                // Presence is what the other end sees as "typing", and
                                // it lapses on its own — so it is renewed here rather
                                // than announced once.
                                if (it.text.isNotBlank()) viewModel.typing() else viewModel.stoppedTyping()
                            },
                            // Never disabled. Disabling it while a message was in
                            // flight took the focus away, and with the focus went the
                            // keyboard — every message cost a tap to get back to.
                            textStyle = Type.body(15).copy(color = Nocturne.text),
                            cursorBrush = SolidColor(Nocturne.accent),
                            // Grows with what is typed and then scrolls: a long
                            // message must not push the conversation off the
                            // screen. The scrolling is around the field, not
                            // in it: the emoji drawn over the text have to
                            // move with the text, and a field that scrolls
                            // itself does not say by how much.
                            visualTransformation = emojiShown,
                            onTextLayout = { draftLayout = it },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(max = ChatFieldMaxHeight)
                                .verticalScroll(rememberScrollState())
                                .focusRequester(focus)
                                .padding(vertical = 12.dp),
                            decorationBox = { inner ->
                                Box {
                                    if (draft.text.isEmpty()) {
                                        Text(
                                            stringResource(R.string.chat_message_hint),
                                            style = Type.body(15),
                                            color = Nocturne.muted(0.35f),
                                        )
                                    }
                                    inner()
                                    EmojiOverlay(draft.text, emojiUrls, draftLayout)
                                }
                            },
                        )
                        ChatFieldIcon(Lucide.Paperclip, stringResource(R.string.chat_attach), enabled = !state.isSending) {
                            attachMenuOpen = true
                        }
                    }
                }
                // Only while there is something to send or something going
                // up: an idle composer is one field, not a field and a dead
                // button.
                val sending = state.uploadProgress
                androidx.compose.animation.AnimatedVisibility(
                    visible = draft.text.isNotBlank() || sending != null || state.isSending,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut(),
                ) {
                    Box(
                        Modifier
                            .size(ChatControlSize)
                            .clip(CircleShape)
                            .background(Nocturne.accent)
                            .clickable(enabled = draft.text.isNotBlank()) {
                                // Cleared the moment it is on screen, put back only if
                                // the server refuses it.
                                viewModel.send(
                                    text = draft.text,
                                    onAccepted = {
                                        draft = TextFieldValue()
                                        viewModel.stoppedTyping()
                                        scope.launch { listState.scrollToEnd(rows.lastIndex) }
                                    },
                                    onRestore = { draft = TextFieldValue(it, TextRange(it.length)) },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            // The send button becomes the stop button while a clip is
                            // going up, which is where a hand already is and where
                            // every other messenger puts it. The ring takes its own
                            // taps; the button underneath is disabled on a blank draft.
                            sending != null ->
                                UploadProgressRing(sending, onCancel = viewModel::cancelUpload, diameter = 34.dp)

                            state.isSending -> NodelocLoader(height = 18.dp, tint = Nocturne.bg)

                            else -> Icon(
                                Lucide.Send,
                                stringResource(R.string.reader_send),
                                tint = Nocturne.bg,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
            if (emojiPanel && room?.deny == null) {
                EmojiPanel(
                    onPick = { draft = insertEmoji(draft, it) },
                    onPickText = { draft = insertText(draft, it) },
                    onBackspace = { draft = deleteBackward(draft) },
                    onSearch = { emojiPickerOpen = true },
                    modifier = Modifier.height(panelHeight),
                )
            }
        }

        acting?.let { (message, bounds) ->

            val isMine = message.user?.username == me
            MessageMenu(
                anchor = bounds.translate(-rootOrigin.x, -rootOrigin.y),
                alignEnd = isMine,
                topLimit = headerHeight,
                bottomLimit = rootHeight - composerHeight,
                isMine = isMine,
                canReply = room?.deny == null,
                // Only a node room's messages can be reported, and only by its members.
                canReport = ServerFeatures.CHAT_REPORT || room?.member == true,
                canModerate = room?.manager == true,
                onReport = {
                    acting = null
                    reportingMessage = message.id
                },
                onBlock = {
                    acting = null
                    message.user?.username?.let { blockingUser = it }
                },
                onQuickReact = { emoji ->
                    acting = null
                    viewModel.react(message, emoji)
                },
                onReply = {
                    acting = null
                    viewModel.startReply(message)
                },
                onEdit = {
                    acting = null
                    viewModel.startEdit(message).let { draft = TextFieldValue(it, TextRange(it.length)) }
                },
                onCopy = {
                    acting = null
                    clipboard.setText(
                        AnnotatedString(
                            message.message?.takeIf { it.isNotBlank() }
                                ?: message.cooked?.let(::plainTextFromHtml).orEmpty(),
                        ),
                    )
                    ToastCenter.show(R.string.chat_copied)
                },
                onPickReaction = {
                    acting = null
                    reactingTo = message
                },
                onDelete = {
                    acting = null
                    deleting = message
                },
                onDismiss = { acting = null },
            )
        }
    }

    if (channelMenuOpen) {
        ChatSheet(onDismiss = { channelMenuOpen = false }) {
            // A node room is not left or muted like a channel: it has three
            // levels of its own, and the only way out is the node's.
            if (room != null) {
                if (room.member) {
                    SheetRow(Lucide.Bell, stringResource(R.string.chat_notification_level)) {
                        channelMenuOpen = false
                        levelPickerOpen = true
                    }
                }
                SheetRow(Lucide.Users, stringResource(R.string.chat_node_open)) {
                    channelMenuOpen = false
                    viewModel.resolveNode { id, slug -> navigator.openNode(id, slug) }
                }
                // The owner cannot leave a node they own.
                if (room.member && !room.owner) {
                    SheetRow(Lucide.LogOut, stringResource(R.string.chat_node_leave), danger = true) {
                        channelMenuOpen = false
                        leavingNode = true
                    }
                }
            } else {
                // A category channel has no "profile" to show: its people are
                // whoever is in the node, which is the node's own page.
                if (state.channel?.isDirectMessage == true) {
                    val others = state.members.filterNot { it.username == me }
                    SheetRow(
                        if (others.size > 1) Lucide.Users else Lucide.User,
                        stringResource(if (others.size > 1) R.string.chat_members else R.string.chat_profile),
                    ) {
                        channelMenuOpen = false
                        // One other person is a profile; a group is a list of them.
                        val only = others.singleOrNull()
                        if (only != null) navigator.openProfile(only.username) else membersOpen = true
                    }
                }
                SheetRow(Lucide.Bell, stringResource(R.string.chat_notification_level)) {
                    channelMenuOpen = false
                    levelPickerOpen = true
                }
                SheetRow(Lucide.LogOut, stringResource(R.string.chat_leave), danger = true) {
                    channelMenuOpen = false
                    leaving = true
                }
            }
        }
    }

    if (attachMenuOpen) {
        ChatSheet(onDismiss = { attachMenuOpen = false }) {
            // The system's own pickers behind each one. A gallery grid of our
            // own would mean asking for the whole photo library to show it.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.page, vertical = Space.s4),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                AttachTile(Lucide.Image, stringResource(R.string.compose_image)) {
                    attachMenuOpen = false
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                AttachTile(Lucide.Camera, stringResource(R.string.chat_attach_camera)) {
                    attachMenuOpen = false
                    // Written to the cache the FileProvider already shares; the
                    // camera app needs somewhere it is allowed to put the file.
                    val shot = runCatching {
                        val file = java.io.File(context.cacheDir, "shared/chat-camera.jpg")
                        file.parentFile?.mkdirs()
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    }.getOrNull()
                    if (shot == null) {
                        ToastCenter.show(R.string.error_action_failed)
                    } else {
                        cameraShot = shot
                        try {
                            camera.launch(shot)
                        } catch (_: android.content.ActivityNotFoundException) {
                            // A device with no camera app at all.
                            ToastCenter.show(R.string.error_action_failed)
                        }
                    }
                }
                AttachTile(Lucide.Video, stringResource(R.string.compose_video)) {
                    attachMenuOpen = false
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }
                AttachTile(Lucide.Film, stringResource(R.string.compose_gif)) {
                    attachMenuOpen = false
                    imagePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.SingleMimeType("image/gif")),
                    )
                }
            }
        }
    }

    if (membersOpen) {
        ChatMembersSheet(
            members = state.members,
            onOpenProfile = {
                membersOpen = false
                navigator.openProfile(it)
            },
            onDismiss = { membersOpen = false },
        )
    }

    if (levelPickerOpen) {
        if (room != null) {
            NotificationLevelSheet(
                current = room.level,
                levels = NodeChatLevels,
                onPick = {
                    levelPickerOpen = false
                    viewModel.setNodeLevel(it)
                },
                onDismiss = { levelPickerOpen = false },
            )
        } else {
            NotificationLevelSheet(
                current = state.channel?.currentUserMembership?.notificationLevel ?: "mention",
                levels = ChatNotificationLevels,
                onPick = {
                    levelPickerOpen = false
                    viewModel.setNotificationLevel(it)
                },
                onDismiss = { levelPickerOpen = false },
            )
        }
    }

    if (leavingNode && room != null) {
        ConfirmDialog(
            title = stringResource(R.string.chat_node_leave_title, state.title),
            body = stringResource(
                if (room.private) R.string.chat_node_leave_detail_private else R.string.chat_node_leave_detail,
            ),
            confirmLabel = stringResource(R.string.chat_node_leave),
            onConfirm = {
                leavingNode = false
                viewModel.leaveNode { navigator.back() }
            },
            onDismiss = { leavingNode = false },
        )
    }

    if (leaving) {
        ConfirmDialog(
            title = stringResource(R.string.chat_leave_title),
            body = stringResource(R.string.chat_leave_detail),
            confirmLabel = stringResource(R.string.chat_leave),
            onConfirm = {
                leaving = false
                viewModel.leaveChannel { navigator.back() }
            },
            onDismiss = { leaving = false },
        )
    }

    if (emojiPickerOpen) {
        EmojiPickerSheet(
            onPick = { draft = insertEmoji(draft, it) },
            onDismiss = { emojiPickerOpen = false },
        )
    }

    reactingTo?.let { message ->
        EmojiPickerSheet(
            onPick = { emoji ->
                reactingTo = null
                viewModel.react(message, emoji)
            },
            onDismiss = { reactingTo = null },
        )
    }

    deleting?.let { message ->
        ConfirmDialog(
            title = stringResource(R.string.chat_delete_title),
            body = stringResource(R.string.chat_delete_detail),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                deleting = null
                viewModel.delete(message)
            },
            onDismiss = { deleting = null },
        )
    }

    reportingMessage?.let { messageId ->
        ReportDialog(ReportTarget.ChatMessage(channelId, messageId), null) { reportingMessage = null }
    }

    blockingUser?.let { username ->
        BlockUserDialog(username, onDismiss = { blockingUser = null })
    }

    editingBitmap?.let { bitmap ->
        ImageEditorDialog(
            source = bitmap,
            // Chat has nowhere to park a picture, so the editor sends it.
            sends = true,
            onCancel = { editingBitmap = null },
            onDone = { edited ->
                editingBitmap = null
                val png = editingPng
                scope.launch {
                    val bytes = withContext(Dispatchers.Default) {
                        if (png) ImageEditRenderer.encodePng(edited) else ImageEditRenderer.encode(edited)
                    }
                    viewModel.sendMedia(
                        bytes,
                        if (png) "chat.png" else "chat.jpg",
                        if (png) "image/png" else "image/jpeg",
                    )
                }
            },
        )
    }

    if (decodingImage) {
        Box(
            Modifier.fillMaxSize().background(Nocturne.bg.copy(alpha = 0.7f)),
            contentAlignment = Alignment.Center,
        ) {
            NodelocLoader(height = 44.dp)
        }
    }

    trimmingVideo?.let { uri ->
        VideoEditorDialog(
            source = uri,
            sends = true,
            onCancel = { trimmingVideo = null },
            onSend = { request ->
                trimmingVideo = null
                viewModel.sendVideo(request)
            },
        )
    }

    viewerVideo?.let { url ->
        VideoViewerOverlay(url = url) { viewerVideo = null }
    }

    if (viewerImages.isNotEmpty()) {
        ImageViewerOverlay(viewerImages, 0) { viewerImages = emptyList() }
    }
}

/**
 * Chat bubbles have no block structure to show — no headings, tables or code
 * fences survive the composer — so the blocks are flattened back to one inline
 * run, with the paragraph breaks that *are* content kept as line breaks.
 */
private fun chatInlines(cooked: String): List<PostInline> =
    PostHtmlParser.parseSync(cooked).blocks
        .mapNotNull {
            when (it) {
                is PostBlock.Paragraph -> it.inlines
                is PostBlock.Heading -> it.inlines
                else -> null
            }
        }
        .reduceOrNull { acc, next -> acc + PostInline.LineBreak + next }
        .orEmpty()
        // What is left of a picture message once the picture has moved to the
        // media tile can be markup with nothing in it — the link that wrapped
        // the image, a paragraph of whitespace. That is not text, and drawing
        // it gave the bubble an empty padded box beside the picture.
        .takeIf { it.any(::isVisibleInline) }
        .orEmpty()

private fun isVisibleInline(inline: PostInline): Boolean = when (inline) {
    is PostInline.Text -> inline.value.isNotBlank()
    is PostInline.Styled -> inline.value.isNotBlank()
    is PostInline.Link -> inline.children.any(::isVisibleInline)
    PostInline.LineBreak -> false
    else -> true
}

/**
 * One message.
 *
 * Who and when are inside the bubble: the name on the first of a run, the
 * time in the last line's own corner. They used to sit above it, which cost
 * every message a line of height and made five quick remarks from one person
 * five labelled boxes. Reading a busy room is reading runs, not rows.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: ChatMessage,
    isMine: Boolean,
    /** First of a run from one person: carries the name. */
    first: Boolean,
    /** Last of a run: the face sits beside it. */
    last: Boolean,
    /** False between two people, where a name and a face say nothing. */
    showSender: Boolean,
    highlighted: Boolean,
    canReply: Boolean,
    onOpenImage: (String) -> Unit,
    onOpenVideo: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    onOpenMention: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onMention: (String) -> Unit,
    /** Tap or hold, with where the bubble is so the menu can open beside it. */
    onAct: (Rect) -> Unit,
    onSwipeReply: () -> Unit,
    onOpenQuoted: (Int) -> Unit,
    onReact: (String) -> Unit,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val swipe = remember { Animatable(0f) }
    val threshold = with(density) { SwipeReplyDistance.toPx() }
    val swipeReply by rememberUpdatedState(onSwipeReply)
    // Read on a tap, never during composition: a bubble's position changes on
    // every frame of a scroll, and as state it would recompose the row each time.
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val act = { placed[0]?.takeIf { it.isAttached }?.let { onAct(it.boundsInWindow()) } ?: Unit }
    val username = message.user?.username.orEmpty()
    val named = first && !isMine && showSender

    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = if (first) 8.dp else 2.dp)
            .then(
                if (!canReply) Modifier else Modifier.pointerInput(message.id) {
                    // Pulling a message toward the left edge answers it. Tracked
                    // here rather than read back from the animation, which is
                    // a frame behind the finger.
                    var pulled = 0f
                    var armed = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            pulled = 0f
                            armed = false
                        },
                        onDragEnd = {
                            if (armed) swipeReply()
                            scope.launch { swipe.animateTo(0f) }
                        },
                        onDragCancel = { scope.launch { swipe.animateTo(0f) } },
                    ) { change, amount ->
                        change.consume()
                        pulled = (pulled + amount).coerceIn(-threshold * 1.3f, 0f)
                        scope.launch { swipe.snapTo(pulled) }
                        val reached = pulled <= -threshold
                        // Once, as it crosses: the hand learns where "far enough" is.
                        if (reached && !armed) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        armed = reached
                    }
                },
            ),
    ) {
        Icon(
            Lucide.Reply,
            null,
            tint = Nocturne.accent,
            modifier = Modifier
                // The side the message is pulled away from, in either direction of text.
                .align(AbsoluteAlignment.CenterRight)
                .padding(end = 6.dp)
                .size(20.dp)
                .graphicsLayer { alpha = (-swipe.value / threshold).coerceIn(0f, 1f) },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(swipe.value.roundToInt(), 0) },
            horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.Bottom,
        ) {
            if (!isMine && showSender) {
                if (last) {
                    RemoteAvatar(
                        DiscourseConfig.avatarUrl(message.user?.avatarTemplate, 80),
                        username.take(1).uppercase().ifEmpty { "?" },
                        size = ChatAvatarSize,
                        // Clipped before the click so the ripple is the circle the
                        // avatar already is, rather than the square around it.
                        //
                        // Tap opens who they are, hold addresses them: the two things
                        // you want from someone else's face in a conversation, and the
                        // second is otherwise typing a name you have to read off the
                        // screen first.
                        modifier = Modifier
                            .clip(CircleShape)
                            .combinedClickable(
                                enabled = username.isNotEmpty(),
                                onClick = { onOpenProfile(username) },
                                onLongClick = { onMention(username) },
                            ),
                    )
                } else {
                    // The run's face is beside its last message; the rest keep its column.
                    Spacer(Modifier.width(ChatAvatarSize))
                }
                Spacer(Modifier.width(6.dp))
            }
            Column(
                horizontalAlignment = if (isMine) Alignment.End else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val shape = remember(isMine, first, last) { chatBubbleShape(isMine, first, last) }
                val ground by animateColorAsState(
                    when {
                        highlighted -> Nocturne.highlight
                        isMine -> Nocturne.selected
                        else -> Nocturne.surface
                    },
                    label = "bubble",
                )
                val edited = stringResource(R.string.chat_edited)
                val time = remember(message.createdAt, message.edited, edited) {
                    buildString {
                        if (message.edited == true) append(edited).append("  ")
                        append(DiscourseFormat.clock(message.createdAt))
                    }
                }
                val timeStyle = Type.body(10)
                val measurer = rememberTextMeasurer()
                // The room the time needs at the end of the last line.
                val reserve = remember(time, density) {
                    with(density) { (measurer.measure(time, timeStyle).size.width.toDp() + 8.dp).toSp() }
                }
                val uploads = message.uploads.orEmpty()
                // `cooked` first, not `message`: the raw field is the markdown the
                // author typed, so every custom emoji rendered as `:xhj001:` and
                // every link as its bracket syntax. The parser is the same one the
                // reader uses, so chat gets emoji, mentions and links for free.
                //
                // A whole message, not an excerpt: its paragraph breaks are content,
                // and collapsing them ran a multi-paragraph message onto one line.
                val inlines = remember(message.cooked, message.message) {
                    message.cooked?.takeIf { it.isNotBlank() }?.let { chatInlines(it) }
                        // No cooked HTML yet — a message this client just sent and
                        // is echoing optimistically. Raw is all there is.
                        ?: message.message?.takeIf { it.isNotBlank() }
                            ?.let { listOf(PostInline.Text(it)) }
                        .orEmpty()
                }
                // Only a quote with something in it. A quoted picture arrives with
                // no excerpt, and without a name either the box was drawn empty —
                // a blank bubble sitting above the picture that answered it.
                val quoted = message.inReplyTo?.takeIf { parent ->
                    !parent.user?.username.isNullOrBlank() || !parent.excerpt.isNullOrBlank() || !parent.message.isNullOrBlank()
                }
                Column(
                    Modifier
                        .widthIn(max = LocalChatBubbleWidth.current)
                        .onGloballyPositioned { placed[0] = it }
                        .clip(shape)
                        .background(ground)
                        // Drawn over whatever is inside, which since a picture fills
                        // the bubble is often the picture: a white screenshot on a
                        // white page had no edge at all, and the message stopped
                        // looking like a message.
                        .border(1.dp, Nocturne.divider, shape)
                        // A tap is the menu, and so is a hold: there is nothing to
                        // select several messages for, so the two do not differ.
                        .combinedClickable(
                            onClick = act,
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                act()
                            },
                        ),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // No padding on the bubble itself: a picture is meant to reach its
                    // edges, and a margin around it makes the bubble a frame with a
                    // photograph inside rather than the photograph. Everything that is
                    // words asks for the margin, so only the media goes without.
                    if (named) {
                        Text(
                            message.user?.name?.takeIf { it.isNotBlank() } ?: username,
                            style = Type.body(12, FontWeight.SemiBold),
                            color = chatNameColor(username),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 7.dp),
                        )
                    }
                    // What this message answers, quoted the way the web quotes it: a
                    // reply with nothing above it is a non-sequitur in a busy channel.
                    quoted?.let { parent ->
                        val tint = chatNameColor(parent.user?.username.orEmpty())
                        Row(
                            Modifier
                                .padding(start = 8.dp, end = 8.dp, top = if (named) 0.dp else 8.dp)
                                .height(IntrinsicSize.Min)
                                .clip(RoundedCornerShape(Radius.sm))
                                .background(tint.copy(alpha = 0.12f))
                                // The quote is a way back to what was said.
                                .clickable(enabled = parent.id != null) { parent.id?.let(onOpenQuoted) },
                        ) {
                            Box(Modifier.width(3.dp).fillMaxHeight().background(tint))
                            Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                Text(
                                    parent.user?.name?.takeIf { it.isNotBlank() } ?: parent.user?.username.orEmpty(),
                                    style = Type.body(11, FontWeight.SemiBold),
                                    color = tint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    parent.excerpt?.let(::plainTextFromHtml)?.takeIf { it.isNotBlank() }
                                        ?: parent.message?.takeIf { it.isNotBlank() }
                                        // Nothing to quote in words: it was a picture.
                                        ?: ("[" + stringResource(R.string.compose_image) + "]"),
                                    style = Type.body(12),
                                    color = Nocturne.muted(0.6f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (uploads.isNotEmpty()) {
                        Box(Modifier.padding(top = if (named && quoted == null) 3.dp else 0.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                uploads.forEach { upload ->
                                    val url = DiscourseConfig.absoluteUrl(upload.url) ?: return@forEach
                                    if (upload.isVideoUpload) {
                                        ChatVideoTile(url, upload.originalFilename ?: stringResource(R.string.common_play)) {
                                            onOpenVideo(url)
                                        }
                                    } else {
                                        // The upload knows its own size, so the bubble can be the
                                        // right height before the bytes arrive. Without this the
                                        // picture is zero-high at layout time and the conversation
                                        // grows underneath whatever position it was just scrolled
                                        // to — which is what leaves an opened chat short of its end.
                                        val ratio = upload.width?.toFloat()
                                            ?.div((upload.height ?: 0).toFloat())
                                            ?.takeIf { it.isFinite() && it > 0f }
                                        RemoteImage(
                                            url,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(chatMediaHeight(ratio))
                                                .clickable { onOpenImage(url) },
                                            contentScale = ContentScale.Crop,
                                        )
                                    }
                                }
                            }
                            // A picture with no words has no last line to put the
                            // time on, so it goes on the picture.
                            if (inlines.isEmpty()) {
                                Text(
                                    time,
                                    style = timeStyle,
                                    color = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.45f))
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                    if (inlines.isNotEmpty()) {
                        Box(
                            Modifier.padding(
                                start = 12.dp,
                                end = 10.dp,
                                top = when {
                                    uploads.isNotEmpty() || quoted != null -> 2.dp
                                    named -> 0.dp
                                    else -> 7.dp
                                },
                                bottom = 6.dp,
                            ),
                        ) {
                            InlineText(
                                inlines = inlines,
                                size = 15,
                                lineExtra = 5,
                                onOpenLink = onOpenLink,
                                onOpenMention = onOpenMention,
                                trailingReserve = reserve,
                            )
                            Text(
                                time,
                                style = timeStyle,
                                color = Nocturne.muted(0.45f),
                                modifier = Modifier.align(Alignment.BottomEnd),
                            )
                        }
                    } else if (uploads.isEmpty()) {
                        // Neither words nor a picture survived; the bubble still
                        // says when.
                        Text(
                            time,
                            style = timeStyle,
                            color = Nocturne.muted(0.45f),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
                ReactionRow(message, onReact)
            }
        }
    }
}

/**
 * A bubble's corners, which say where it is in a run.
 *
 * Round all the way on the outside; on the speaker's side, tight between the
 * messages of one run and round at its two ends — so a run reads as one shape
 * with joints in it.
 */
private fun chatBubbleShape(isMine: Boolean, first: Boolean, last: Boolean): RoundedCornerShape {
    val round = 16.dp
    val tight = 5.dp
    val top = if (first) round else tight
    val bottom = if (last) round else tight
    return if (isMine) {
        RoundedCornerShape(topStart = round, topEnd = top, bottomEnd = bottom, bottomStart = round)
    } else {
        RoundedCornerShape(topStart = top, topEnd = round, bottomEnd = round, bottomStart = bottom)
    }
}

/**
 * The true bottom of the list.
 *
 * `scrollToItem` lines an item's *top* up with the viewport, which leaves the
 * tail of a tall message — a picture, a long quote — hanging below the fold.
 * The overscroll afterwards is clamped at the end of the content, so it lands
 * flush whatever the last message turns out to be.
 */
private suspend fun LazyListState.scrollToEnd(lastIndex: Int) {
    scrollToItem(lastIndex)
    scrollBy(100_000f)
}

/**
 * What the list holds, in one type.
 *
 * The history, the mark where the reader had got to, and the messages this
 * device has sent but the server has not confirmed — all in one list, so that
 * putting the scroll position back after an older page lands is an index into
 * it rather than arithmetic across three `item` blocks.
 */
private sealed interface ChatRow {
    val key: String

    data object Loading : ChatRow {
        override val key get() = "loading"
    }

    data class Divider(val beforeId: Int) : ChatRow {
        override val key get() = "divider"
    }

    /** The day everything under it was said on, until the next one. */
    data class Day(val day: LocalDate) : ChatRow {
        override val key get() = "d$day"
    }

    /**
     * [first] and [last] are its place in a run of messages from one person:
     * the name goes on the first, the face beside the last.
     */
    data class Message(val message: ChatMessage, val first: Boolean, val last: Boolean) : ChatRow {
        override val key get() = "m${message.id}"
    }

    data class Pending(val message: PendingChatMessage, val first: Boolean) : ChatRow {
        override val key get() = "p${message.localId}"
    }
}

internal fun chatDay(raw: String?): LocalDate? =
    DiscourseFormat.instant(raw)?.atZone(ZoneId.systemDefault())?.toLocalDate()

/**
 * Whether [next] carries on from [previous] closely enough to share a name.
 *
 * Same person, same day, and within a few minutes: somebody who comes back an
 * hour later is starting again, and a run that silently spanned the gap put
 * one name over two unrelated remarks.
 */
internal fun chatSameRun(previous: ChatMessage?, next: ChatMessage?): Boolean {
    val author = previous?.user?.username?.takeIf { it.isNotEmpty() } ?: return false
    if (next?.user?.username != author) return false
    val from = DiscourseFormat.instant(previous.createdAt) ?: return false
    val to = DiscourseFormat.instant(next.createdAt) ?: return false
    return chatDay(previous.createdAt) == chatDay(next.createdAt) &&
        Duration.between(from, to).abs() < CHAT_RUN_GAP
}

private val CHAT_RUN_GAP: Duration = Duration.ofMinutes(5)

/**
 * A name's colour, fixed per person.
 *
 * In a busy room the eye follows a colour sooner than it reads a name. Drawn
 * from the palette's own hues so it holds in both themes.
 */
@Composable
private fun chatNameColor(username: String): Color {
    val hues = listOf(Nocturne.accent, Nocturne.love, Nocturne.info, Nocturne.violet, Nocturne.gold, Nocturne.accent2700)
    return hues[username.hashCode().mod(hues.size)]
}

/** Today and yesterday by name, anything older by date, with the year once it differs. */
@Composable
private fun chatDayLabel(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> stringResource(R.string.inbox3_today)
        today.minusDays(1) -> stringResource(R.string.inbox3_yesterday)
        else -> remember(day) {
            val locale = java.util.Locale.getDefault()
            val skeleton = if (day.year == today.year) "MMMd" else "yMMMd"
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)
            // A skeleton can come back with a field java.time does not know.
            runCatching { DateTimeFormatter.ofPattern(pattern, locale).format(day) }
                .getOrElse { day.toString() }
        }
    }
}

@Composable
private fun DayPill(label: String, modifier: Modifier = Modifier) {
    Text(
        label,
        style = Type.body(11, FontWeight.Medium),
        color = Nocturne.muted(0.7f),
        modifier = modifier
            .clip(CircleShape)
            .background(Nocturne.surface)
            .border(1.dp, Nocturne.divider, CircleShape)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** Where the unread began when the channel was opened. */
@Composable
private fun UnreadDivider() {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s3),
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(Nocturne.accent.copy(alpha = 0.35f)))
        Text(
            stringResource(R.string.chat_unread_divider),
            style = Type.body(11, FontWeight.SemiBold),
            color = Nocturne.accent,
        )
        Box(Modifier.weight(1f).height(1.dp).background(Nocturne.accent.copy(alpha = 0.35f)))
    }
}

/**
 * A message on its way.
 *
 * The same shape as a sent one, dimmed, with the clock replaced by what it is
 * actually doing — so the conversation reads as continuous while the round
 * trip happens underneath it.
 */
@Composable
private fun PendingBubble(message: PendingChatMessage, first: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(top = if (first) 8.dp else 2.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        Column(horizontalAlignment = Alignment.End) {
            Column(
                Modifier
                    .widthIn(max = LocalChatBubbleWidth.current)
                    .clip(ChatBubbleShape)
                    .background(Nocturne.selected.copy(alpha = 0.6f))
                    .border(1.dp, Nocturne.divider, ChatBubbleShape),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
            // The picture it will be, at the size it will be, with how far it
            // has got drawn over it. The bubble is in the right place in the
            // conversation from the first frame, so nothing jumps when the
            // server answers and the real one takes its place.
            message.mediaPath?.let { path ->
                PendingMedia(path, message.isVideo, message.durationMs, message.progress)
            }
                if (message.text.isNotEmpty()) {
                    Text(
                        message.text,
                        style = Type.body(15),
                        color = Nocturne.muted(0.7f),
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 7.dp),
                    )
                }
                // Where the time goes on a message that has been sent, so a
                // conversation with one still going does not shuffle when it lands.
                Text(
                    stringResource(R.string.chat_sending),
                    style = Type.body(10),
                    color = Nocturne.muted(0.45f),
                    modifier = Modifier.align(Alignment.End).padding(start = 12.dp, end = 10.dp, bottom = 6.dp),
                )
            }
        }
    }
}

/** The outgoing picture or clip, dimmed, with the upload drawn over it. */
@Composable
private fun PendingMedia(path: String, isVideo: Boolean, durationMs: Long, progress: Float?) {
    val ratio = remember(path) {
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(path, options)
        (options.outWidth.toFloat() / options.outHeight).takeIf { it.isFinite() && it > 0f }
    }
    Box(Modifier.fillMaxWidth().height(chatMediaHeight(ratio))) {
        AsyncImage(
            model = java.io.File(path),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) {
            UploadProgressRing(progress ?: 0f, onCancel = null)
        }
        if (isVideo && durationMs > 0) {
            Text(
                formatClock(durationMs),
                style = Type.body(11, FontWeight.Medium),
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
    }
}

/**
 * One emoji, by the name the server calls it.
 *
 * Chat's reaction payload carries names and no URLs, and where a name's
 * picture lives is `emojis.json`'s business — the same lookup the reader's
 * reaction line goes through.
 */
@Composable
private fun EmojiImage(name: String, size: Dp) {
    var url by remember(name) { mutableStateOf<String?>(null) }
    LaunchedEffect(name) {
        url = runCatchingCancellable { ServiceLocator.get.siteRepository.emojiUrl(name) }.getOrNull()
    }
    RemoteImage(
        DiscourseConfig.absoluteUrl(url),
        modifier = Modifier.size(size),
        contentScale = ContentScale.Fit,
        placeholder = false,
    )
}

/** The faces already on a message; tapping one adds or takes back your own. */
@Composable
private fun ReactionRow(message: ChatMessage, onReact: (String) -> Unit) {
    val reactions = message.reactions.orEmpty().filter { it.count > 0 }
    if (reactions.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        reactions.forEach { reaction ->
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(if (reaction.reacted) Nocturne.accent100 else Nocturne.bg)
                    .clickable { onReact(reaction.emoji) }
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                EmojiImage(reaction.emoji, 14.dp)
                Text(
                    "${reaction.count}",
                    style = Type.body(11, FontWeight.Medium),
                    color = if (reaction.reacted) Nocturne.accent else Nocturne.muted(0.55f),
                )
            }
        }
    }
}

/**
 * What can be done to one message, opened beside it.
 *
 * Drawn in the screen itself rather than in a popup window: the bubble's
 * position is known in this layout's terms, and a second window measures from
 * somewhere else once the keyboard or the status bar is involved.
 *
 * It used to be a sheet at the foot of the screen, which put the choices as
 * far as possible from the message they were about, and with several bubbles
 * on screen left it to memory which one had been pressed.
 */
@Composable
private fun MessageMenu(
    /** The bubble, in this screen's coordinates. */
    anchor: Rect,
    /** Hang from the bubble's trailing edge: the reader's own messages. */
    alignEnd: Boolean,
    /** The band between the header and the composer; the menu stays inside it. */
    topLimit: Int,
    bottomLimit: Int,
    isMine: Boolean,
    canReply: Boolean,
    canReport: Boolean,
    /** A node's owner and moderators may delete anyone's message in its room. */
    canModerate: Boolean,
    onQuickReact: (String) -> Unit,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onPickReaction: () -> Unit,
    onDelete: () -> Unit,
    /** Somebody else's message: the two things you can do about one. */
    onReport: () -> Unit,
    onBlock: () -> Unit,
    onDismiss: () -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val appear by animateFloatAsState(if (shown) 1f else 0f, label = "menu")
    val rightward = alignEnd != (LocalLayoutDirection.current == LayoutDirection.Rtl)
    val cardShape = RoundedCornerShape(Radius.lg)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.22f * appear))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
    ) {
        Layout(
            content = {
                Column(
                    Modifier.graphicsLayer {
                        alpha = appear
                        scaleX = 0.92f + 0.08f * appear
                        scaleY = 0.92f + 0.08f * appear
                    },
                    horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // The handful of faces that carry most of what people mean, and
                    // the whole picker behind them for everything else.
                    if (ServerFeatures.CHAT_REACTIONS) {
                        Row(
                            Modifier
                                .shadow(8.dp, CircleShape)
                                .clip(CircleShape)
                                .background(Nocturne.surface)
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            QuickReactions.forEach { emoji ->
                                Box(
                                    Modifier.size(38.dp).clip(CircleShape).clickable { onQuickReact(emoji) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    EmojiImage(emoji, 24.dp)
                                }
                            }
                            ChatFieldIcon(Lucide.Plus, stringResource(R.string.chat_react), size = 38.dp, onClick = onPickReaction)
                        }
                    }
                    Column(
                        Modifier
                            .width(IntrinsicSize.Max)
                            .widthIn(min = 176.dp)
                            .shadow(8.dp, cardShape)
                            .clip(cardShape)
                            .background(Nocturne.surface)
                            .border(1.dp, Nocturne.divider, cardShape)
                            .padding(vertical = 4.dp),
                    ) {
                        if (canReply) MenuRow(Lucide.Reply, stringResource(R.string.reader_reply), onReply)
                        MenuRow(Lucide.Copy, stringResource(R.string.chat_copy), onCopy)
                        if (isMine) {
                            if (ServerFeatures.CHAT_EDIT) MenuRow(Lucide.Pencil, stringResource(R.string.chat_edit), onEdit)
                            MenuRow(Lucide.Trash2, stringResource(R.string.common_delete), onDelete, danger = true)
                        } else {
                            if (canReport) MenuRow(Lucide.Flag, stringResource(R.string.reader_report), onReport, danger = true)
                            MenuRow(Lucide.Ban, stringResource(R.string.post_more_block_author), onBlock, danger = true)
                            if (canModerate) {
                                MenuRow(Lucide.Trash2, stringResource(R.string.chat_node_delete_message), onDelete, danger = true)
                            }
                        }
                    }
                }
            },
        ) { measurables, constraints ->
            val menu = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
            val margin = 12.dp.roundToPx()
            val gap = 6.dp.roundToPx()
            val x = (if (rightward) anchor.right.roundToInt() - menu.width else anchor.left.roundToInt())
                .coerceIn(margin, (constraints.maxWidth - menu.width - margin).coerceAtLeast(margin))
            val below = anchor.bottom.roundToInt() + gap
            val above = anchor.top.roundToInt() - gap - menu.height
            val y = when {
                below + menu.height <= bottomLimit -> below
                above >= topLimit -> above
                // A message taller than the screen has no room on either side
                // of it: the menu goes over it, where the finger is.
                else -> ((topLimit + bottomLimit - menu.height) / 2).coerceAtLeast(topLimit)
            }
            layout(constraints.maxWidth, constraints.maxHeight) { menu.place(x, y) }
        }
    }
}

/** The four the web puts on its hover bar, in the same order. */
private val QuickReactions = listOf("+1", "heart", "joy", "tada")

@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit, danger: Boolean = false) {
    val tint = if (danger) Nocturne.danger else Nocturne.text
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, style = Type.body(15), color = tint, maxLines = 1)
    }
}

/** A sheet of choices about the conversation itself, each with its icon. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        containerColor = Nocturne.bg,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = Space.s6)) { content() }
    }
}

@Composable
private fun SheetRow(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val tint = if (danger) Nocturne.danger else Nocturne.text
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Space.page, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.card),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Text(label, style = Type.body(15), color = tint)
    }
}

/** One kind of thing to send, in the attach sheet. */
@Composable
private fun AttachTile(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(Radius.lg))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(Nocturne.accent100),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = Nocturne.accent, modifier = Modifier.size(24.dp))
        }
        Text(label, style = Type.body(12), color = Nocturne.muted(0.7f), maxLines = 1)
    }
}

/**
 * A round control floating over the conversation: back, more, jump to the end.
 *
 * Its own disc, unlike the app's other header buttons, because there is no
 * bar behind it here — messages pass underneath.
 */
@Composable
private fun ChatDisc(icon: ImageVector, contentDescription: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(ChatControlSize)
            .clip(CircleShape)
            .background(Nocturne.surface)
            .border(1.dp, Nocturne.divider, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = Nocturne.text, modifier = Modifier.size(20.dp))
    }
}

/** A control inside the composer's own outline. */
@Composable
private fun ChatFieldIcon(
    icon: ImageVector,
    contentDescription: String,
    size: Dp = ChatControlSize,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(size).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = Nocturne.muted(0.6f), modifier = Modifier.size(22.dp))
    }
}

/**
 * Everyone in a group message.
 *
 * A one-to-one conversation goes straight to the other person's profile
 * instead — a list of one is a menu item that costs an extra tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatMembersSheet(
    members: List<ChatUser>,
    onOpenProfile: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        containerColor = Nocturne.bg,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = Space.s6)) {
            Text(
                pluralStringResource(R.plurals.chat_member_count, members.size, members.size),
                style = Type.body(12, FontWeight.SemiBold),
                color = Nocturne.muted(0.5f),
                modifier = Modifier.padding(horizontal = Space.page, vertical = Space.s2),
            )
            members.forEach { member ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOpenProfile(member.username) }
                        .padding(horizontal = Space.page, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.s3),
                ) {
                    RemoteAvatar(
                        DiscourseConfig.avatarUrl(member.avatarTemplate, 80),
                        member.username.take(1).uppercase(),
                        size = 32.dp,
                    )
                    Text(
                        member.name?.takeIf { it.isNotBlank() } ?: member.username,
                        style = Type.body(14),
                        color = Nocturne.text,
                    )
                }
            }
        }
    }
}

/**
 * How loudly a channel talks.
 *
 * The three the server keeps — `always`, `mention`, `never` — in that order,
 * because that is loudest-first and the one being turned down is the one
 * people come here to change.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotificationLevelSheet(
    current: String?,
    levels: List<Pair<String, Pair<Int, Int>>>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        containerColor = Nocturne.bg,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = Space.s6)) {
            Text(
                stringResource(R.string.chat_notification_level),
                style = Type.body(12, FontWeight.SemiBold),
                color = Nocturne.muted(0.5f),
                modifier = Modifier.padding(horizontal = Space.page, vertical = Space.s2),
            )
            levels.forEach { (level, labels) ->
                val (label, detail) = labels
                val selected = level == current
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPick(level) }
                        .padding(horizontal = Space.page, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        stringResource(label),
                        style = Type.body(14, if (selected) FontWeight.SemiBold else FontWeight.Normal),
                        color = if (selected) Nocturne.accent else Nocturne.text,
                    )
                    Text(stringResource(detail), style = Type.body(12), color = Nocturne.muted(0.5f))
                }
            }
        }
    }
}

/** The server's own enum names, paired with what they mean. */
private val ChatNotificationLevels = listOf(
    "always" to (R.string.chat_level_always to R.string.chat_level_always_detail),
    "mention" to (R.string.chat_level_mention to R.string.chat_level_mention_detail),
    "never" to (R.string.chat_level_never to R.string.chat_level_never_detail),
)

/** A node room's three, in the order the web lists them; quiet is where everyone starts. */
private val NodeChatLevels = listOf(
    ChatNodeRoom.LEVEL_QUIET to (R.string.chat_node_level_quiet to R.string.chat_node_level_quiet_detail),
    ChatNodeRoom.LEVEL_NOTIFY to (R.string.chat_node_level_notify to R.string.chat_node_level_notify_detail),
    ChatNodeRoom.LEVEL_OFF to (R.string.chat_node_level_off to R.string.chat_node_level_off_detail),
)

/**
 * Why this reader cannot post in a node room, in the composer's place.
 *
 * The codes are the server's. A new member's wait is counted down in minutes
 * and re-read as time passes; the view model asks the server again when it is
 * over, and the composer comes back on its own.
 */
@Composable
private fun NodeChatDenied(room: ChatNodeRoom) {
    val until = remember(room.denyUntil) { DiscourseFormat.instant(room.denyUntil) }
    val minutes by produceState(initialValue = minutesUntil(until), until) {
        while (true) {
            value = minutesUntil(until)
            delay(15_000)
        }
    }
    val text = when (room.deny) {
        "new_member" ->
            if (minutes > 0) pluralStringResource(R.plurals.chat_node_deny_new_member, minutes, minutes)
            else stringResource(R.string.chat_node_deny_new_member_soon)
        "managers" -> stringResource(R.string.chat_node_deny_managers)
        "muted" -> stringResource(R.string.chat_node_deny_muted)
        "read_only" -> stringResource(R.string.chat_node_deny_read_only)
        else -> stringResource(R.string.chat_node_deny_not_member)
    }
    Text(
        text,
        style = Type.body(13),
        color = Nocturne.muted(0.55f),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = Space.page, vertical = 14.dp),
    )
}

/** Rounded up: "0 minutes" for the last forty seconds would read as now. */
private fun minutesUntil(until: java.time.Instant?): Int {
    val left = (until ?: return 0).toEpochMilli() - System.currentTimeMillis()
    return if (left <= 0) 0 else ((left + 59_999) / 60_000).toInt()
}

/**
 * Whether this upload is a clip rather than a picture.
 *
 * By extension, because that is all chat gives us: the message processor only
 * measures and thumbnails images, so a video arrives with no width, no height
 * and nothing else to tell it apart.
 */
private val DiscourseUpload.isVideoUpload: Boolean
    get() = fileExtension?.lowercase() in setOf("mp4", "mov", "m4v", "webm", "mkv", "avi", "3gp", "m3u8")

/**
 * How large a picture or a clip is allowed to be in a bubble.
 *
 * A message is read at a glance and scrolled past; a portrait photograph at the
 * full width of the bubble is four hundred points tall and pushes everything
 * said around it off the screen. Tapping it opens the viewer, which is where a
 * picture is meant to be looked at.
 */
/**
 * The widest a bubble gets, as a share of the screen; its media takes the
 * same, so it reaches both edges. A fixed width left a third of a wide phone
 * empty beside every long message and overran a narrow one.
 */
private const val CHAT_BUBBLE_FRACTION = 0.78f

/** Set by the screen from its own width; the fallback is only for previews. */
private val LocalChatBubbleWidth = compositionLocalOf { 280.dp }

/** The header's discs, the composer's height and its buttons: one size, so they line up. */
private val ChatControlSize = 44.dp
private val ChatAvatarSize = 32.dp

/** How far a message is pulled before letting go answers it. */
private val SwipeReplyDistance = 56.dp

/** Named once, because the clip, the border and the media all have to agree. */
private val ChatBubbleShape = RoundedCornerShape(16.dp)
private val ChatMediaMaxHeight = 320.dp

/**
 * How tall the media is when it spans the bubble.
 *
 * Width is not a question: it takes the whole bubble, which is what filling it
 * means, and leaves no band of bubble colour down either side. Height follows
 * the shape until the cap, past which a very tall picture is shown cropped
 * rather than turned into a column half a screen high. Tapping it opens the
 * viewer, which shows the whole of it.
 */
@Composable
private fun chatMediaHeight(ratio: Float?): Dp {
    val shape = ratio?.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
    return (LocalChatBubbleWidth.current / shape).coerceAtMost(ChatMediaMaxHeight)
}

/**
 * A clip in a bubble: its own first frame, a play badge and how long it runs.
 *
 * The frame and the length are read off the file itself, because chat's
 * serialiser has neither — see [RemoteVideoPreviews]. Until that answers, and
 * for a clip it cannot open, the tile keeps the filename it used to be, so a
 * video never disappears from a message just because it could not be measured.
 */
@Composable
private fun ChatVideoTile(url: String, filename: String, onOpen: () -> Unit) {
    val context = LocalContext.current
    var preview by remember(url) { mutableStateOf<RemoteVideoPreview?>(null) }
    LaunchedEffect(url) { preview = RemoteVideoPreviews.of(context, url) }

    val shown = preview
    if (shown == null) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.sm))
                .background(Nocturne.bg)
                .clickable(onClick = onOpen)
                .padding(horizontal = Space.card, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s3),
        ) {
            Icon(
                Lucide.Play,
                stringResource(R.string.common_play),
                tint = Nocturne.accent,
                modifier = Modifier.size(18.dp),
            )
            Text(
                filename,
                style = Type.body(13),
                color = Nocturne.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }

    val poster = remember(shown.posterPath) { java.io.File(shown.posterPath) }
    val ratio = remember(shown.posterPath) {
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(shown.posterPath, options)
        (options.outWidth.toFloat() / options.outHeight).takeIf { it.isFinite() && it > 0f }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(chatMediaHeight(ratio))
            .background(Nocturne.bg)
            .clickable(onClick = onOpen),
    ) {
        AsyncImage(
            model = poster,
            contentDescription = filename,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // On the frame rather than beside it, and dark under the glyph, because
        // a white play arrow on a pale still is nothing at all.
        Box(
            Modifier
                .align(Alignment.Center)
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Lucide.Play,
                stringResource(R.string.common_play),
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
        if (shown.durationMs > 0) {
            Text(
                formatClock(shown.durationMs),
                style = Type.body(11, FontWeight.Medium),
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
    }
}

/**
 * `@name ` at the caret, with a space in front of it where one is needed.
 *
 * The same shape as the emoji picker's insert, and for the same reason: what
 * Discourse stores is text, and a mention is only a mention because of how it
 * is written.
 */
private fun insertMention(value: TextFieldValue, username: String): TextFieldValue {
    val at = value.selection.start.coerceIn(0, value.text.length)
    val end = value.selection.end.coerceIn(at, value.text.length)
    val before = value.text.take(at)
    val lead = if (before.isEmpty() || before.last().isWhitespace()) "" else " "
    val inserted = "$lead@$username "
    return TextFieldValue(
        value.text.replaceRange(at, end, inserted),
        TextRange(at + inserted.length),
    )
}

/** Six lines of the composer's type and its padding, near enough; past it the field scrolls. */
private val ChatFieldMaxHeight = 152.dp
