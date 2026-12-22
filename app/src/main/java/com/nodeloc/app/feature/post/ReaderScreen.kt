package com.nodeloc.app.feature.post

import com.nodeloc.app.feature.compose.EmojiOverlay
import com.nodeloc.app.feature.compose.EmojiCodeTransformation
import com.nodeloc.app.feature.compose.rememberEmojiUrls
import com.nodeloc.app.feature.compose.emojiAwareEdit
import com.nodeloc.app.feature.compose.insertText
import com.composables.icons.lucide.Keyboard
import com.nodeloc.app.feature.compose.deleteBackward
import com.nodeloc.app.feature.compose.emojiPanelHeight
import com.nodeloc.app.feature.compose.EmojiPanel
import com.nodeloc.app.core.design.ActionSheetItem
import com.nodeloc.app.core.design.ActionSheet
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.Ban
import com.composables.icons.lucide.Flag
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.ChevronsDown
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import com.nodeloc.app.core.network.ServerFeatures
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Video
import com.nodeloc.app.feature.compose.ComposerBlock
import com.nodeloc.app.feature.compose.AutocompleteStrip
import com.nodeloc.app.feature.compose.EmojiPickerSheet
import com.nodeloc.app.feature.compose.insertEmoji
import com.nodeloc.app.feature.media.ImageEditRenderer
import com.nodeloc.app.feature.media.ImageEditorDialog
import com.nodeloc.app.feature.media.VideoEditorDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.composables.icons.lucide.Film
import com.nodeloc.app.feature.media.GifPickerSheet
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import com.nodeloc.app.core.design.UploadProgressRing
import com.nodeloc.app.core.design.HeaderNodeIdentity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.MessageSquareOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composables.icons.lucide.WifiOff
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Smile
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.CircleAlert
import com.nodeloc.app.core.design.ReportDialog
import com.nodeloc.app.core.design.ReportTarget
import com.nodeloc.app.core.design.BlockUserDialog
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.model.PostComment
import com.nodeloc.app.core.design.ConfirmDialog
import com.nodeloc.app.core.design.CapsuleIconButton
import com.nodeloc.app.core.design.BadgeTitleText
import com.nodeloc.app.core.design.EmptyStateView
import com.nodeloc.app.core.design.FloatingHeaderBar
import com.nodeloc.app.core.design.HeaderGroup
import com.nodeloc.app.core.design.GuestAvatar
import com.nodeloc.app.core.design.HairLine
import com.nodeloc.app.core.design.HeaderIconButton
import com.nodeloc.app.core.design.LowScoreFold
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.PostActionRow
import com.nodeloc.app.core.design.PostActionState
import com.nodeloc.app.core.design.NodelocLoader
import com.nodeloc.app.core.design.OnReachedEnd
import com.nodeloc.app.core.design.Radius
import com.nodeloc.app.core.design.RemoteAvatar
import com.nodeloc.app.core.design.Space
import com.nodeloc.app.core.design.TagChip
import com.nodeloc.app.core.design.NodeFlairChip
import com.nodeloc.app.core.design.ToastCenter
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.design.floatingHeaderInset
import com.nodeloc.app.core.design.isScrolledPastTop
import com.nodeloc.app.core.design.rememberDismissKeyboardOnPullDown
import com.nodeloc.app.core.design.rememberTapSafeOverscroll
import com.nodeloc.app.core.html.PostContentView
import com.nodeloc.app.core.model.ReplySort
import com.nodeloc.app.core.model.VoteDirection
import com.nodeloc.app.core.model.isVoteCollapsed
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.store.PostEdits
import com.nodeloc.app.core.network.DiscourseError
import com.nodeloc.app.core.network.isOfflineError
import com.nodeloc.app.core.html.PostImage
import com.nodeloc.app.feature.media.ImageViewerOverlay
import com.nodeloc.app.feature.media.ImageViewerSource
import com.nodeloc.app.feature.media.PostImageViewer
import com.nodeloc.app.feature.media.ViewerActions
import com.nodeloc.app.feature.media.imageViewerFor
import com.nodeloc.app.feature.media.VideoViewerOverlay
import com.nodeloc.app.feature.feed.ReaderSkeleton
import com.nodeloc.app.feature.feed.RepliesSkeleton
import com.nodeloc.app.feature.feed.RepostBadge
import com.nodeloc.app.feature.feed.RepostOriginCard
import com.nodeloc.app.feature.nav.AppViewModel
import com.nodeloc.app.feature.nav.LoginPromptContext
import com.nodeloc.app.feature.nav.Navigator
import com.nodeloc.app.feature.nav.Route
import kotlinx.coroutines.launch

/**
 * The reader.
 *
 * Everything — body, plugin cards, action bar and the whole reply tree — is one
 * LazyColumn. That is deliberate and load-bearing: putting a long thread inside
 * an eager column is what made the iOS build hang on specific devices, and the
 * same hazard exists here in the form of one enormous measure pass.
 */
@Composable
fun ReaderScreen(
    topicId: Int,
    postNumber: Int?,
    app: AppViewModel,
    navigator: Navigator,
) {
    val viewModel: ReaderViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    val folderChoice by viewModel.folderChoice.collectAsState()
    folderChoice?.let { choice ->
        com.nodeloc.app.feature.profile.BookmarkFolderSheet(
            folders = choice.folders,
            current = choice.bookmark.folderId,
            onDismiss = viewModel::dismissFolderChoice,
            onCreate = viewModel::createFolderAndMove,
            onChoose = viewModel::moveBookmark,
        )
    }
    val isSignedIn by app.isSignedIn.collectAsState()
    // What 翻译 translates into, and what decides whether a post looks foreign.
    val serverLanguage by com.nodeloc.app.core.util.AppLocale.serverTag.collectAsState()
    val readerCode = remember(serverLanguage) { com.nodeloc.app.core.util.AppLocale.readingLanguage() }
    val currentUser by app.currentUser.collectAsState()
    // Node moderators count too: on 2.0 the node's own moderators pin, lock
    // and delete in it, not only site staff.
    val privileges by ServiceLocator.get.moderation.privileges.collectAsState()
    val isStaff = currentUser?.let { it.admin == true || it.moderator == true } == true ||
        privileges.moderates(state.nodeSlug.ifEmpty { null })
    val myName = currentUser?.username
    val opName = state.firstAuthor?.username
    val isTopicOwner = myName != null && opName != null && myName.equals(opName, ignoreCase = true)
    var moderatingTopic by remember { mutableStateOf(false) }
    var moderatingReply by remember { mutableStateOf<PostComment?>(null) }
    var historyPost by remember { mutableStateOf<Int?>(null) }
    /** The reply whose source is being edited, if any; the topic goes to the composer. */
    var editingPost by remember { mutableStateOf<Int?>(null) }

    // Null while the source is still being fetched, which is also what tells
    // the sheet there is nothing to type into yet. Not saveable: a rotation
    // mid-edit refetches, and refetching is cheaper than storing somebody's
    // half-rewritten post in the instance bundle.
    var editSource by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(editingPost) {
        val postId = editingPost
        editSource = null
        // A source that never arrives leaves the sheet on its loader with the
        // toast already shown — closing it out from under the reader would look
        // like the tap did nothing.
        if (postId != null) editSource = viewModel.postSource(postId)
    }

    // Coming back from the composer with the opening post rewritten. The thread
    // in hand is the one that was left behind, so it is refetched — and the
    // signal is only taken if it is this thread's post, so a reader looking at
    // something else leaves it for the one it belongs to.
    val savedElsewhere by PostEdits.saved.collectAsState()
    LaunchedEffect(savedElsewhere, state.firstPostId) {
        if (savedElsewhere != null && savedElsewhere == state.firstPostId) {
            PostEdits.consume()
            viewModel.reloadAfterEdit()
        }
    }
    var confirmDeleteTopic by remember { mutableStateOf(false) }
    val avatarUrl by app.avatarUrl.collectAsState()
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
    val scope = rememberCoroutineScope()

    // Saveable, like the draft they belong to: a rotation used to keep the
    // half-written reply but forget who it was addressed to, so it posted as a
    // top-level reply to the thread instead.
    var replyTargetNumber by rememberSaveable { mutableIntStateOf(-1) }
    var replyTargetAuthor by rememberSaveable { mutableStateOf("") }
    val replyTarget = replyTargetNumber.takeIf { it >= 0 }?.let { it to replyTargetAuthor }
    fun setReplyTarget(target: Pair<Int, String>?) {
        replyTargetNumber = target?.first ?: -1
        replyTargetAuthor = target?.second.orEmpty()
    }
    var replySheetOpen by rememberSaveable { mutableStateOf(false) }

    // Every way into the reply sheet comes through here. A node can require
    // membership to reply; the sheet used to open anyway, and the server's
    // refusal was a toast drawn under the sheet — a comment button that did
    // nothing. The reader is told before writing, with the join one tap away.
    fun openReply(target: Pair<Int, String>?) {
        if (isSignedIn && state.mustJoinToReply) {
            ToastCenter.showWithAction(R.string.reader_join_to_reply, R.string.lot2_join_node) { viewModel.joinNodeToReply() }
            return
        }
        setReplyTarget(target)
        replySheetOpen = true
    }
    // Hoisted out of the sheet: dismissing the sheet destroys its
    // composition, and a half-written reply must outlive that the same way
    // its attachments do.
    var replyDraft by rememberSaveable { mutableStateOf("") }
    var trimmingVideo by remember { mutableStateOf<Uri?>(null) }

    // The reply's picture on its way through the editor, and whether it is
    // replacing the one already attached rather than becoming the first.
    var editingReplyBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var decodingReplyImage by remember { mutableStateOf(false) }
    var replyImageReplacing by remember { mutableStateOf(false) }
    /** PNG in, PNG out, so a screenshot's transparency survives the round trip. */
    var replyImagePng by remember { mutableStateOf(false) }
    var replyVideoReplacing by remember { mutableStateOf(false) }
    var editingReplyVideoEdit by remember { mutableStateOf<com.nodeloc.app.feature.media.VideoEdit?>(null) }
    val replyImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val sourceMime = context.contentResolver.getType(uri) ?: "image/jpeg"
        // A GIF passes through untouched — it is animated, and decoding it to a
        // bitmap would post one frame of it.
        if (sourceMime == "image/gif") {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                }
                if (bytes == null) ToastCenter.show(R.string.error_action_failed)
                else viewModel.uploadReplyMedia(bytes, "reply.gif", sourceMime, ComposerBlock.MediaKind.Gif)
            }
            return@rememberLauncherForActivityResult
        }
        // Everything else goes through the editor first, as it does in the
        // composer: crop and annotate before the upload, not after it has
        // landed in a reply. Decoding a phone-camera JPEG takes long enough
        // that doing it inline would freeze the sheet.
        //
        // `decodeUpright` is still what reads it: this path used to send the
        // picked file's raw bytes, a 12-megapixel camera JPEG uploaded whole,
        // lying on its side because nothing read its EXIF, and named
        // `reply.heic` for a format the forum cannot display.
        replyImagePng = sourceMime == "image/png"
        replyImageReplacing = false
        decodingReplyImage = true
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) { ImageEditRenderer.decodeUpright(context, uri) }
            decodingReplyImage = false
            if (bitmap == null) ToastCenter.show(R.string.error_action_failed) else editingReplyBitmap = bitmap
        }
    }

    val replyVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let {
            replyVideoReplacing = false
            editingReplyVideoEdit = null
            trimmingVideo = it
        }
    }

    // A picture has to be fetched back before it can be edited again; a clip is
    // still on the device and only needs to be pointed at.
    fun editReplyMedia(index: Int) {
        val media = state.replyMedia.getOrNull(index) ?: return
        val source = media.sourceUri
        if (media.kind == ComposerBlock.MediaKind.Image) {
            replyImagePng = media.url.substringBefore('?').endsWith(".png", ignoreCase = true)
            replyImageReplacing = true
            decodingReplyImage = true
            scope.launch {
                val bitmap = viewModel.loadBitmap(DiscourseConfig.absoluteUrl(media.displayUrl).orEmpty())
                decodingReplyImage = false
                if (bitmap == null) {
                    replyImageReplacing = false
                    ToastCenter.show(R.string.error_action_failed)
                } else {
                    editingReplyBitmap = bitmap
                }
            }
        } else if (source != null) {
            replyVideoReplacing = true
            editingReplyVideoEdit = media.videoEdit
            trimmingVideo = Uri.parse(source)
        }
    }
    // Reporting used to open the site in a browser, which is the one place
    // the reader cannot see the reasons the server offers. Both of these are
    // held by the screen so a reply scrolling out of view cannot close them.
    var reportingPost by remember { mutableStateOf<Int?>(null) }
    var reportingAuthor by remember { mutableStateOf<String?>(null) }
    var blockingUser by remember { mutableStateOf<String?>(null) }
    // The post whose reactions are being read, if any.
    var reactionDetail by remember { mutableStateOf<Int?>(null) }
    var videoUrl by remember { mutableStateOf<String?>(null) }
    var videoPoster by remember { mutableStateOf<String?>(null) }
    // The same viewer the feed opens, carrying the same bar. Built from the
    // topic for a reply's pictures too — see `imageViewerFor`.
    var viewer by remember { mutableStateOf<PostImageViewer?>(null) }

    LaunchedEffect(topicId) { viewModel.bind(topicId) }
    listState.OnReachedEnd { viewModel.loadMoreComments() }
    // Each page of bodies that lands may carry pasted URLs and counted links.
    LaunchedEffect(state.firstPostId, state.comments.size) { viewModel.ensureLinkData() }

    // Deep link: once the thread is in place, scroll to the linked floor. Once
    // only — this used to re-key on the comment count, so every "load more"
    // and every expanded subtree dragged the reader back to the linked post.
    var jumpedToLink by rememberSaveable(topicId) { mutableStateOf(false) }
    LaunchedEffect(postNumber, state.comments.isNotEmpty()) {
        val target = postNumber ?: return@LaunchedEffect
        if (jumpedToLink || target <= 1 || state.comments.isEmpty()) return@LaunchedEffect
        val index = state.visibleComments.indexOfFirst { it.postNumber == target }
        if (index >= 0) {
            jumpedToLink = true
            listState.animateScrollToItem(index + HeaderItemCount)
        }
    }

    // Read progress: credit time to whatever is actually on screen. The whole
    // set each frame, not just arrivals — anything else never stops counting.
    LaunchedEffect(listState, state.comments) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.index } }
            .collect { indices ->
                val visible = state.visibleComments
                val onScreen = buildSet {
                    if (indices.any { it < HeaderItemCount }) add(1)
                    indices.forEach { index ->
                        visible.getOrNull(index - HeaderItemCount)?.let { add(it.postNumber) }
                    }
                }
                viewModel.setVisiblePosts(onScreen)
            }
    }

    // Drag the thread downwards and the keyboard goes with it — and only that;
    // see rememberDismissKeyboardOnPullDown.
    val dismissKeyboardOnPullDown = rememberDismissKeyboardOnPullDown()

    Box(Modifier.fillMaxSize().background(Nocturne.bg)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().nestedScroll(dismissKeyboardOnPullDown),
            contentPadding = PaddingValues(top = floatingHeaderInset, bottom = 96.dp),
            // At the end of a long thread this is what kept like, reply, tip
            // and collapse from answering at all; see rememberTapSafeOverscroll.
            overscrollEffect = rememberTapSafeOverscroll(),
        ) {
            state.offlineSavedAt?.let { savedAt ->
                item(key = "offline") {
                    com.nodeloc.app.core.design.OfflineBanner(
                        savedAt,
                        Modifier.padding(start = Space.page, end = Space.page, bottom = Space.s4),
                    )
                }
            }
            item {
                Column(
                    Modifier.padding(horizontal = Space.page),
                    verticalArrangement = Arrangement.spacedBy(Space.s4),
                ) {
                    AuthorHeader(state, navigator, onOpenHistory = { state.firstPostId?.let { historyPost = it }; Unit }.takeIf { state.firstPostVersion > 1 && (isStaff || state.firstPostCanEdit) })
                    // The title and the body select and copy; everything around
                    // them does not. One container each rather than one around
                    // both, so a drag cannot run from the title through the
                    // banner between them and come out holding all three.
                    // A translation asked for under the opening post brings its title along.
                    val opTranslation = state.firstPostId
                        ?.let { state.translations[it] ?: state.firstPostServerTranslation }
                        ?.takeUnless { it.showingOriginal }
                    val opContent = opTranslation?.content ?: state.content
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.lottery != null) LotteryTitleBadge()
                        SelectionContainer(Modifier.weight(1f)) {
                            Text(
                                opTranslation?.title ?: state.title,
                                style = Type.heading(18, FontWeight.SemiBold),
                                color = Nocturne.text,
                            )
                        }
                    }
                    if (state.tags.isNotEmpty()) TopicTagRow(state.tags, onOpen = navigator::openTag)
                    state.redEnvelope?.let { RedEnvelopeBanner(it) }
                    val body = @Composable {
                      SelectionContainer {
                        PostContentView(
                            content = opContent,
                            // A notch under the component default: a forum post
                            // is dense text, and 16sp reads like a pull quote.
                            baseSize = 15,
                            onOpenLink = {
                                viewModel.recordLinkClick(state.firstPostId, it)
                                navigator.openUrl(context, it)
                            },
                            onOpenImage = { image ->
                                viewer = imageViewerFor(opContent.images, image, state.imageViewerSource())
                            },
                            onOpenVideo = { video ->
                                videoUrl = DiscourseConfig.absoluteUrl(video.src)
                                videoPoster = DiscourseConfig.absoluteUrl(video.posterSrc)
                            },
                            links = state.linksFor(state.firstPostId),
                            onOpenMention = { navigator.openProfile(it) },
                            pollSlot = { name ->
                                state.polls.firstOrNull { it.pollName == name }?.let { poll ->
                                    PollView(
                                        poll = poll,
                                        myVotes = state.myPollVotes[name].orEmpty(),
                                        canVote = isSignedIn,
                                        onVote = { viewModel.vote(name, it) },
                                        onRemoveVote = { viewModel.removeVote(name) },
                                        onSetClosed = { viewModel.setPollClosed(name, it) },
                                        loadVoters = { viewModel.pollVoters(name, it) },
                                        cachedVoters = viewModel.cachedPollVoters(name),
                                    )
                                }
                            },
                        )
                      }
                    }
                    // The opening post folds by score like any other, which is
                    // what the web does: the plugin's class goes on every post
                    // in the stream, not only on replies.
                    val opFolded = isVoteCollapsed(
                        state.firstPostVoteScore,
                        state.voteCollapseThreshold,
                    ) && state.firstPostId !in state.expandedLowScore
                    if (opFolded) {
                        LowScoreFold(
                            maxHeight = 96.dp,
                            onExpand = { state.firstPostId?.let { viewModel.expandLowScore(it) } },
                        ) { body() }
                    } else {
                        body()
                    }
                    state.firstPostId?.let { opId ->
                        // Reading in another language: the opening post comes translated.
                        LaunchedEffect(opId, state.content, readerCode) {
                            viewModel.autoTranslate(opId, state.content, state.firstPostSourceLocale)
                        }
                        TranslateLine(
                            content = state.content,
                            sourceLocale = state.firstPostSourceLocale,
                            translation = state.translations[opId] ?: state.firstPostServerTranslation,
                            translating = opId in state.translating,
                            readerCode = readerCode,
                            onTranslate = { viewModel.translate(opId, it) },
                        )
                    }
                    // A repost: the topic it quotes, under whatever the
                    // reposter wrote. Opens the original.
                    state.repost?.let { origin ->
                        RepostOriginCard(origin, onOpen = { navigator.openTopic(origin.id) })
                    }
                    state.lottery?.let { lottery ->
                        LotteryCard(
                            lottery = lottery,
                            me = myName.takeIf { isSignedIn },
                            onDeadline = viewModel::lotteryDeadlinePassed,
                            loadParticipants = viewModel::lotteryParticipants,
                        )
                    }
                    TopicActionBar(
                        state = state,
                        isSignedIn = isSignedIn,
                        onLike = {
                            if (isSignedIn) viewModel.toggleFirstPostLike() else app.showLoginGate(LoginPromptContext.Vote)
                        },
                        onCastVote = { direction, face ->
                            if (isSignedIn) viewModel.voteOnFirstPost(direction, face)
                            else app.showLoginGate(LoginPromptContext.Vote)
                        },
                        onComment = {
                            openReply(null)
                        },
                        onRepost = {
                            if (isSignedIn) {
                                navigator.openCompose(repostTopicId = topicId, prefillTitle = state.title)
                            } else {
                                app.showLoginGate()
                            }
                        },
                        onReactionDetail = { reactionDetail = state.firstPostId },
                    )
                }
                // The band is a divider, and a divider that touches the row
                // above it reads as that row's own edge.
                Spacer(Modifier.height(Space.s2))
                // The same band that separates one thread from the next: the
                // post and its replies are two different things to read, and a
                // hairline says "next row" where this needs to say "next part".
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(Space.s3)
                        .background(Nocturne.surface),
                )
                // Inside the header slot rather than items of their own: every
                // jump and the read tracker count rows as index + HeaderItemCount.
                if (!state.isPrivateMessage && state.totalReplyCount > 0) {
                    RepliesHeading(state.totalReplyCount, state.replySort, onSort = viewModel::applySort)
                }
                state.bestAnswer?.let { answer ->
                    BestAnswerCard(
                        answer = answer,
                        byOp = state.acceptedByOp,
                        onOpenAuthor = { navigator.openProfile(it) },
                        onOpen = {
                            val index = state.visibleComments.indexOfFirst { it.postNumber == answer.postNumber }
                            if (index >= 0) scope.launch { listState.animateScrollToItem(index + HeaderItemCount) }
                        },
                        // The same rule as the reply menu's accept item: the topic's
                        // author or a moderator.
                        onWithdraw = viewModel::withdrawAccepted.takeIf { isSignedIn && state.canAccept && (isTopicOwner || isStaff) },
                    )
                }
            }

            if (state.repliesFailed) {
                item(key = "replies-failed") {
                    EmptyStateView(
                        // Deliberately not branching on state.error: that is set
                        // by a failed *thread* load and outlives it, so an old
                        // offline error would claim this unrelated failure was
                        // the network too.
                        icon = Lucide.MessageSquareOff,
                        title = stringResource(R.string.reader_replies_failed),
                        retryLabel = stringResource(R.string.common_retry),
                        onRetry = { viewModel.retryReplies() },
                    )
                }
            }

            itemsIndexed(
                state.visibleComments,
                key = { _, comment -> "${comment.id}-${comment.isLoadMore}" },
            ) { index, comment ->
                // A root reply and its descendants are one conversation. The
                // rails already say who answers whom inside a thread; the gap is
                // what says where one thread ends and the next begins.
                if (index > 0 && comment.nestingDepth == 0 && !comment.isLoadMore) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(Space.s3)
                            .background(Nocturne.surface),
                    )
                }
                // Each reply as it comes into view, not the whole thread at once.
                if (!comment.isLoadMore && !comment.deleted) {
                    LaunchedEffect(comment.id, readerCode) { viewModel.autoTranslate(comment.id, comment.content, comment.sourceLocale) }
                }
                ReplyRow(
                    comment = comment,
                    collapsed = comment.postNumber in state.collapsed,
                    isLoadingChildren = comment.loadMoreParent in state.loadingChildren,
                    onToggleCollapse = { viewModel.toggleCollapsed(comment.postNumber) },
                    onOpenAuthor = { navigator.openProfile(it) },
                    onLike = {
                        if (isSignedIn) viewModel.toggleReplyLike(comment.id) else app.showLoginGate(LoginPromptContext.Vote)
                    },
                    onVote = {
                        if (isSignedIn) viewModel.voteOnReply(comment.id, it) else app.showLoginGate(LoginPromptContext.Vote)
                    },
                    onPickFace = if (isSignedIn) { direction, face ->
                        viewModel.voteOnReply(comment.id, direction, face)
                    } else null,
                    lowScore = isVoteCollapsed(
                        comment.voteScore,
                        state.voteCollapseThreshold,
                    ) && comment.id !in state.expandedLowScore,
                    onExpandLowScore = { viewModel.expandLowScore(comment.id) },
                    onReply = {
                        if (isSignedIn) {
                            openReply(comment.postNumber to comment.author)
                        } else {
                            app.showLoginGate(LoginPromptContext.Reply)
                        }
                    },
                    onReactionDetail = { reactionDetail = comment.id },
                    // A reply has its own permalink; sharing the topic from a
                    // reply would drop whoever opens it at the wrong post.
                    onShare = {
                        navigator.share(
                            context,
                            "${DiscourseConfig.BASE_URL}/t/$topicId/${comment.postNumber}",
                            state.title,
                        )
                    },
                    bookmarked = comment.isBookmarked,
                    onBookmark = {
                        if (isSignedIn) viewModel.bookmarkPost(comment.id) else app.showLoginGate(LoginPromptContext.Bookmark)
                    },
                    onReport = {
                        reportingPost = comment.id
                        reportingAuthor = comment.authorName ?: comment.author
                    },
                    onBlockAuthor = { blockingUser = comment.author },
                    // Staff only, and only a top-level reply — the server
                    // refuses the rest, and an option that always fails is
                    // worse than one that is not there.
                    onTogglePin = { viewModel.togglePinned(comment.id) }
                        .takeIf { ServerFeatures.REPLY_PINNING && isStaff && comment.nestingDepth == 0 },
                    onEdit = { editingPost = comment.id },
                    onDelete = { viewModel.deletePost(comment.id) },
                    onRecover = { viewModel.recoverPost(comment.id) },
                    onToggleLock = { viewModel.setPostLocked(comment.id, !comment.locked) },
                    isStaff = isStaff,
                    onModerate = { moderatingReply = comment }.takeIf { isStaff },
                    onShowHistory = { historyPost = comment.id }.takeIf { comment.version > 1 && (isStaff || comment.canEdit) },
                    onOpenLink = {
                        viewModel.recordLinkClick(comment.id, it)
                        navigator.openUrl(context, it)
                    },
                    links = state.linksFor(comment.id),
                    onOpenImage = { image ->
                        viewer = imageViewerFor(comment.content.images, image, state.imageViewerSource(withActions = false))
                    },
                    onLoadMoreChildren = viewModel::loadMoreChildren,
                    translation = state.translations[comment.id] ?: comment.translatedContent?.let { translated ->
                        PostTranslation(sourceName = comment.sourceName ?: comment.sourceLocale.orEmpty(), content = translated, title = null)
                    },
                    translating = comment.id in state.translating,
                    readerCode = readerCode,
                    onTranslate = { viewModel.translate(comment.id, it) },
                    onOpenVideo = {
                        videoUrl = DiscourseConfig.absoluteUrl(it.src)
                        videoPoster = DiscourseConfig.absoluteUrl(it.posterSrc)
                    },
                    isOp = opName != null && comment.author.equals(opName, ignoreCase = true),
                    isAccepted = comment.postNumber == state.acceptedPostNumber,
                    // The server's rule, mirrored so the item is only offered
                    // where it can work: the topic's author or a moderator,
                    // never on the author's own replies or the actor's own.
                    onToggleAccepted = { viewModel.setAccepted(comment, comment.postNumber != state.acceptedPostNumber) }
                        .takeIf {
                            val mine = myName != null && comment.author.equals(myName, ignoreCase = true)
                            val byOp = opName != null && comment.author.equals(opName, ignoreCase = true)
                            isSignedIn && state.canAccept && !state.isPrivateMessage && comment.postNumber > 1 && !comment.deleted &&
                                (isTopicOwner || isStaff) &&
                                (comment.postNumber == state.acceptedPostNumber || (!mine && !byOp))
                        },
                    deletion = state.deletions[comment.postNumber],
                    canRevealOriginal = comment.canRecover ||
                        (myName != null && comment.author.equals(myName, ignoreCase = true)),
                    revealedSource = state.revealed[comment.id],
                    onToggleOriginal = { viewModel.toggleOriginal(comment.id) },
                    // The reply's own polls, not the topic's: each post carries
                    // its own, and a vote is recorded against the post holding
                    // the poll.
                    pollSlot = { name ->
                        comment.polls.firstOrNull { it.pollName == name }?.let { poll ->
                            PollView(
                                poll = poll,
                                myVotes = comment.myPollVotes[name].orEmpty(),
                                canVote = isSignedIn,
                                onVote = { viewModel.vote(name, it, postId = comment.id) },
                                onRemoveVote = { viewModel.removeVote(name, postId = comment.id) },
                                onSetClosed = { viewModel.setPollClosed(name, it, postId = comment.id) },
                                loadVoters = { viewModel.pollVoters(name, it, postId = comment.id) },
                                cachedVoters = viewModel.cachedPollVoters(name, postId = comment.id),
                            )
                        }
                    },
                )
            }

            // The replies are a second request, so they are still coming when
            // the post itself has rendered and the full-screen skeleton has
            // come off. Continuing the skeleton reads as the same load
            // finishing; the spinner that used to be here read as a second one
            // starting, which is what made opening a topic look like it loaded
            // twice. Paging further down is a genuinely new request, and keeps
            // the spinner.
            when {
                state.isLoading && state.comments.isEmpty() -> item { RepliesSkeleton() }

                state.isLoadingMore -> item {
                    Box(Modifier.fillMaxWidth().height(72.dp), contentAlignment = Alignment.Center) {
                        NodelocLoader(height = 40.dp)
                    }
                }
            }

            // Only once the thread has run out: above unloaded replies it would
            // sit where the next page is about to land.
            val relatedSource = state.relatedSource
            if (relatedSource != null && !state.hasMoreComments && !state.isLoading && !state.isLoadingMore) {
                item(key = "related") {
                    RelatedTopicsSection(
                        state = state,
                        source = relatedSource,
                        onSelect = viewModel::selectRelated,
                        onMore = viewModel::nextRelatedBatch,
                        onOpen = { navigator.openTopic(it) },
                        // Where the list came from: the node for its own list, the
                        // home feed for the site's hot one.
                        onBrowseMore = {
                            val node = state.categoryId
                            if (relatedSource == RelatedSource.Node && node != null) navigator.openNode(node, state.nodeSlug)
                            else navigator.navigate(Route.Home) { popUpTo(Route.Home) { inclusive = false }; launchSingleTop = true }
                        },
                    )
                }
            }
        }

        // First load has nothing to decorate: no title, no body, no replies. The
        // empty shell gets covered the same way a failed one does, with a shape
        // that promises an article rather than a list.
        if (state.isLoading && state.title.isEmpty()) {
            Box(Modifier.fillMaxSize().background(Nocturne.bg)) {
                ReaderSkeleton(Modifier.padding(top = floatingHeaderInset))
            }
        }

        // A topic that never arrived has to say so. The empty shell — author
        // row, zero counts, reply bar — reads as "this topic is blank" rather
        // than "this didn't load", so it gets covered rather than decorated.
        if (state.failedToLoad) {
            val offline = state.error?.isOfflineError() == true
            // Some nodes are members-only: a signed-out reader gets 403
            // login_required, which is a door to sign in at, not a fault.
            val needsLogin = !isSignedIn &&
                ((state.error as? DiscourseError.BadResponse)?.fault?.type == "login_required")
            Box(
                Modifier.fillMaxSize().background(Nocturne.bg),
                contentAlignment = Alignment.Center,
            ) {
                EmptyStateView(
                    icon = when {
                        offline -> Lucide.WifiOff
                        needsLogin -> Lucide.Lock
                        else -> Lucide.CircleAlert
                    },
                    title = stringResource(
                        when {
                            offline -> R.string.error_offline
                            needsLogin -> R.string.reader_login_required
                            (state.error as? DiscourseError)?.isNotFound == true -> R.string.error_not_found
                            else -> R.string.error_decoding
                        },
                    ),
                    retryLabel = stringResource(if (needsLogin) R.string.common_login else R.string.common_retry),
                    onRetry = { if (needsLogin) app.showLoginGate(LoginPromptContext.Content) else viewModel.load(topicId) },
                )
            }
        }

        ReaderHeader(
            state = state,
            avatarUrl = avatarUrl,
            isSignedIn = isSignedIn,
            showNodePill = listState.isScrolledPastTop(threshold = 60),
            scrolledUnder = listState.isScrolledPastTop(threshold = 0),
            onClose = navigator::back,
            onOpenNode = { state.categoryId?.let { navigator.openNode(it) } },
            onCopyLink = {
                clipboard?.setPrimaryClip(
                    android.content.ClipData.newPlainText("nodeloc", "${DiscourseConfig.BASE_URL}/t/$topicId"),
                )
                ToastCenter.show(R.string.reader_link_copied)
            },
            onShare = { navigator.share(context, "${DiscourseConfig.BASE_URL}/t/$topicId", state.title) },
            onBookmark = {
                if (isSignedIn) viewModel.bookmarkFirstPost() else app.showLoginGateAfterDismiss(LoginPromptContext.Bookmark)
            },
            onOpenProfile = { navigator.openProfile(it) },
            onOpenMe = navigator::openMe,
            onLogin = { app.showLoginGate() },
            onReport = {
                state.firstPostId?.let {
                    reportingPost = it
                    reportingAuthor = state.firstAuthor?.displayName ?: state.firstAuthor?.username
                }
            },
            onBlockAuthor = { state.firstAuthor?.username?.let { blockingUser = it } },
            // The topic goes to the full composer, not the sheet: it has a
            // title, it may have pictures, and those are the composer's job.
            onEditFirstPost = {
                state.firstPostId?.let {
                    navigator.openCompose(prefillTitle = state.title, editPostId = it)
                }
            },
            isStaff = isStaff,
            onModerate = { moderatingTopic = true },
            onDeleteTopic = { confirmDeleteTopic = true },
        )

        // While the reader can still buy, the lottery's bar takes the reply
        // bar's place; its round button still opens the same composer.
        val lotteryOpen = rememberLotteryOpen(state.lottery)
        val sellingLottery = state.lottery?.takeIf {
            lotteryOpen && isSignedIn && it.sellsTo(myName, opName)
        }
        val lotteryBuying by viewModel.lotteryBuying.collectAsState()
        val joiningNode by viewModel.joiningNode.collectAsState()
        if (!state.failedToLoad && sellingLottery != null) {
            LotteryBuyBar(
                lottery = sellingLottery,
                balance = currentUser?.gamificationScore?.toLong(),
                buying = lotteryBuying,
                onComment = {
                    openReply(null)
                },
                onBuy = viewModel::participateInLottery,
                modifier = Modifier.align(Alignment.BottomCenter),
                // The server's word (`viewer_is_member`) when it sent one, the
                // node directory's otherwise. Joining or a refusal reloads
                // the lottery, so the server's answer stays current.
                needsToJoinNode = sellingLottery.membersOnly &&
                    (sellingLottery.viewerIsMember ?: state.nodeJoined) == false,
                joiningNode = joiningNode,
                onJoinNode = viewModel::joinLotteryNode,
                // Posting a reply reloads the topic, and the lottery with it,
                // so the bar goes back to 买票 once the reply is in.
                needsToReply = sellingLottery.replyRequired && sellingLottery.viewerReplied == false,
            )
        } else if (!state.failedToLoad) {
            ReplyBar(
                isSignedIn = isSignedIn,
                mustJoin = isSignedIn && state.mustJoinToReply,
                replyTarget = replyTarget,
                draft = replyDraft,
                onClearTarget = { setReplyTarget(null) },
                onLogin = { app.showLoginGate(LoginPromptContext.Reply) },
                onOpen = { openReply(replyTarget) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            // From one conversation to the next without scrolling through
            // every answer inside it: in a thread that runs deep, the next
            // top-level reply can be several screens down.
            val roots = remember(state.visibleComments) {
                state.visibleComments.withIndex()
                    .filter { (_, comment) -> comment.nestingDepth == 0 && !comment.isLoadMore }
                    .map { it.index }
            }
            if (roots.size > 1) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(end = Space.page, bottom = 72.dp)
                        .size(44.dp)
                        .shadow(6.dp, CircleShape)
                        .clip(CircleShape)
                        .background(Nocturne.surface)
                        .border(1.dp, Nocturne.divider, CircleShape)
                        .clickable {
                            val at = listState.firstVisibleItemIndex - HeaderItemCount
                            // Past the last one it goes back to the first:
                            // a button that stops answering looks broken.
                            val next = roots.firstOrNull { it > at } ?: roots.first()
                            scope.launch { listState.animateScrollToItem(next + HeaderItemCount) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Lucide.ChevronsDown,
                        stringResource(R.string.reader_next_thread),
                        tint = Nocturne.text,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // The first post's own buttons, under the picture and under the clip.
        // A clip swiped to in the video feed belongs to a different topic: the
        // viewer casts its vote itself, and the rest of what those buttons do
        // needs a sheet or the composer — neither of which can open over a
        // full-screen dialog — so they take the reader to that topic instead.
        fun closeViewers() {
            viewer = null
            videoUrl = null
        }

        fun leaveFor(post: PostActionState): Boolean {
            val other = post.topicId?.takeIf { it != topicId } ?: return false
            closeViewers()
            navigator.openTopic(other)
            return true
        }

        val viewerActions = ViewerActions(
            onLike = {
                if (!isSignedIn) app.showLoginGate(LoginPromptContext.Vote) else if (!leaveFor(it)) viewModel.toggleFirstPostLike()
            },
            onCastVote = { post, direction, face ->
                if (!isSignedIn) app.showLoginGate(LoginPromptContext.Vote)
                else if (!leaveFor(post)) viewModel.voteOnFirstPost(direction, face)
            },
            onComment = {
                if (!leaveFor(it)) {
                    closeViewers()
                    openReply(null)
                }
            },
            onRepost = {
                if (!isSignedIn) {
                    app.showLoginGate()
                } else if (!leaveFor(it)) {
                    closeViewers()
                    navigator.openCompose(repostTopicId = topicId, prefillTitle = state.title)
                }
            },
        )

        videoUrl?.let { url ->
            VideoViewerOverlay(url, state.imageViewerSource(), topicId, viewerActions, posterUrl = videoPoster) { videoUrl = null }
        }

        if (replySheetOpen) {
            ReplySheet(
                replyTarget = replyTarget,
                text = replyDraft,
                onTextChange = { replyDraft = it },
                media = state.replyMedia,
                uploadProgress = state.replyUploadProgress,
                isSubmitting = state.isSubmitting,
                onClearTarget = { setReplyTarget(null) },
                onPickImage = {
                    replyImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onPickVideo = {
                    replyVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                },
                onSearchGifs = viewModel::searchGifs,
                onPickGif = viewModel::attachReplyGif,
                onRemoveMedia = viewModel::removeReplyMedia,
                onEditMedia = ::editReplyMedia,
                onCancelUpload = viewModel::cancelReplyUpload,
                onDismiss = { replySheetOpen = false },
                onSubmit = {
                    scope.launch {
                        val target = replyTarget?.first
                        // A failed send keeps the draft, its target and its
                        // attachments — the sheet stays open to try again — so
                        // the clearing happens only once the reply exists.
                        val created = viewModel.submitReply(replyDraft, target) {
                            replyDraft = ""
                            setReplyTarget(null)
                            replySheetOpen = false
                        }
                        if (created != null) {
                            val index = viewModel.state.value.visibleComments
                                .indexOfFirst { it.postNumber == created }
                            if (index >= 0) listState.animateScrollToItem(index + HeaderItemCount)
                        }
                    }
                },
            )
        }

        // The same sheet, not one shaped like it. Editing a reply is writing a
        // reply over again — the same field, autocomplete, attachments and send
        // button — and a second editor was a second place for all of that to
        // drift.
        editingPost?.let { postId ->
            ReplySheet(
                replyTarget = null,
                editing = true,
                pending = editSource == null,
                text = editSource.orEmpty(),
                onTextChange = { editSource = it },
                media = state.replyMedia,
                uploadProgress = state.replyUploadProgress,
                isSubmitting = state.isSubmitting,
                onClearTarget = {},
                onPickImage = {
                    replyImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onPickVideo = {
                    replyVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                },
                onSearchGifs = viewModel::searchGifs,
                onPickGif = viewModel::attachReplyGif,
                onRemoveMedia = viewModel::removeReplyMedia,
                onEditMedia = ::editReplyMedia,
                onCancelUpload = viewModel::cancelReplyUpload,
                onDismiss = { editingPost = null },
                onSubmit = {
                    viewModel.editPost(postId, editSource.orEmpty()) { editingPost = null }
                },
            )
        }

        // Undo offers from the moderation sheets surface here; without a host
        // the write still happens but the way back is never shown.
        com.nodeloc.app.feature.moderation.ModUndoHost()

        historyPost?.let { postId ->
            EditHistorySheet(postId, onDismiss = { historyPost = null }, onRolledBack = { viewModel.reloadAfterEdit() })
        }

        if (moderatingTopic) {
            com.nodeloc.app.feature.moderation.PostModerationSheet(
                topic = com.nodeloc.app.feature.moderation.ModTopicRef(
                    topicId = state.topicId.toLong(),
                    firstPostId = state.firstPostId?.toLong() ?: 0L,
                    title = state.title,
                    nodeSlug = state.nodeSlug.ifEmpty { null },
                    nodeName = state.nodeName.ifEmpty { null },
                    pinned = state.pinned,
                    closed = state.closed,
                    featured = state.featured,
                    authorUsername = state.firstAuthor?.username.orEmpty(),
                    authorId = null,
                ),
                navigator = navigator,
                onDismiss = { moderatingTopic = false },
                onChanged = { viewModel.reloadAfterEdit() },
            )
        }

        moderatingReply?.let { comment ->
            com.nodeloc.app.feature.moderation.ReplyModerationSheet(
                post = com.nodeloc.app.feature.moderation.ModPostRef(
                    postId = comment.id.toLong(),
                    topicId = state.topicId.toLong(),
                    postNumber = comment.postNumber,
                    nodeSlug = state.nodeSlug.ifEmpty { null },
                    excerpt = comment.content.excerpt(80),
                    authorUsername = comment.author,
                    authorId = null,
                    deleted = comment.deleted,
                ),
                navigator = navigator,
                onDismiss = { moderatingReply = null },
                onChanged = { viewModel.reloadAfterEdit() },
            )
        }

        if (confirmDeleteTopic) {
            ConfirmDialog(
                title = stringResource(R.string.reader_topic_delete_confirm),
                body = stringResource(R.string.reader_topic_delete_confirm_body),
                confirmLabel = stringResource(R.string.reader_topic_delete),
                onConfirm = {
                    confirmDeleteTopic = false
                    viewModel.deleteTopic { navigator.back() }
                },
                onDismiss = { confirmDeleteTopic = false },
            )
        }

        trimmingVideo?.let { uri ->
            VideoEditorDialog(
                source = uri,
                sends = false,
                initial = editingReplyVideoEdit,
                onCancel = {
                    trimmingVideo = null
                    replyVideoReplacing = false
                    editingReplyVideoEdit = null
                },
                onDone = { result ->
                    trimmingVideo = null
                    val replacing = replyVideoReplacing
                    replyVideoReplacing = false
                    editingReplyVideoEdit = null
                    viewModel.uploadReplyVideo(result, source = uri, replacing = replacing)
                },
            )
        }

        reportingPost?.let { postId ->
            ReportDialog(ReportTarget.Post(postId), reportingAuthor) {
                reportingPost = null
                reportingAuthor = null
            }
        }

        blockingUser?.let { username ->
            BlockUserDialog(username, onDismiss = { blockingUser = null })
        }

        editingReplyBitmap?.let { bitmap ->
            ImageEditorDialog(
                source = bitmap,
                onCancel = { editingReplyBitmap = null; replyImageReplacing = false },
                onDone = { edited ->
                    editingReplyBitmap = null
                    val replacing = replyImageReplacing
                    replyImageReplacing = false
                    scope.launch {
                        // PNG for a PNG: the editor can leave transparency
                        // behind it, and a screenshot re-encoded as JPEG
                        // composites that onto black.
                        val png = replyImagePng
                        val bytes = withContext(Dispatchers.Default) {
                            if (png) ImageEditRenderer.encodePng(edited) else ImageEditRenderer.encode(edited)
                        }
                        viewModel.uploadReplyMedia(
                            bytes = bytes,
                            fileName = if (png) "reply.png" else "reply.jpg",
                            mimeType = if (png) "image/png" else "image/jpeg",
                            replacing = replacing,
                        )
                    }
                },
            )
        }

        if (decodingReplyImage) {
            Box(
                Modifier.fillMaxSize().background(Nocturne.bg.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center,
            ) {
                NodelocLoader(height = 44.dp)
            }
        }

        viewer?.let { open ->
            ImageViewerOverlay(open.images, open.index, open.source, viewerActions) { viewer = null }
        }

        reactionDetail?.let { postId ->
            ReactionDetailSheet(
                postId = postId,
                onOpenProfile = { reactionDetail = null; navigator.openProfile(it) },
                onDismiss = { reactionDetail = null },
            )
        }

    }
}

/** Header block + hairline occupy one list slot ahead of the replies. */
private const val HeaderItemCount = 1

@Composable
private fun AuthorHeader(
    state: ReaderState,
    navigator: Navigator,
    /** Null unless the post was edited and the viewer may see its history (author, moderators). */
    onOpenHistory: (() -> Unit)? = null,
) {
    val author = state.firstAuthor
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
        RemoteAvatar(
            author?.avatarUrl,
            author?.initial ?: "?",
            size = 34.dp,
            modifier = Modifier.clickable(enabled = author != null) {
                author?.let { navigator.openProfile(it.username) }
            },
        )
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // 「昵称 u/用户名」, or a bold `u/用户名` without a nickname, the
                // same as the web's post page (design Post, 2026-12-15).
                AuthorName(
                    author?.username.orEmpty(),
                    author?.displayName,
                    modifier = Modifier.weight(1f, fill = false),
                    size = 14,
                )
                state.firstAuthorNodeFlair?.let { NodeFlairChip(it) }
                state.firstAuthorTitle?.takeIf { it.isNotBlank() }?.let {
                    BadgeTitleText(it, size = 11)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // The handle, as everywhere else a node is named in a list: it
                // is what the node is called in a link, and it is unambiguous
                // where two nodes share a display name.
                Text(
                    when {
                        state.isPrivateMessage -> state.pmHandle.ifBlank { state.pmName }
                        state.nodeSlug.isNotBlank() -> "n/${state.nodeSlug}"
                        else -> state.nodeName
                    },
                    style = Type.body(12),
                    color = Nocturne.accent,
                )
                Text("·", style = Type.body(12), color = Nocturne.muted(0.3f))
                Text(state.createdAt, style = Type.body(12), color = Nocturne.muted(0.45f))
                PostDeviceBadge(state.firstPostVia)
                if (state.repost != null) RepostBadge()
                // After the time rather than on a line of its own: this row is
                // already the line under the name, and a third one under a
                // 34dp avatar would leave the header taller than the title it
                // sits beneath.
                state.firstPostSource?.takeIf { it.isNotBlank() }?.let {
                    TagChip(stringResource(R.string.post_source_from, it))
                }
                if (onOpenHistory != null) {
                    Text(
                        stringResource(R.string.history_edited_times, state.firstPostVersion - 1),
                        style = Type.body(12),
                        color = Nocturne.textSecondary,
                        modifier = Modifier.clickable(onClick = onOpenHistory),
                    )
                }
            }
        }
    }
}

@Composable
private fun TopicActionBar(
    state: ReaderState,
    isSignedIn: Boolean,
    onLike: () -> Unit,
    onCastVote: (VoteDirection, String?) -> Unit,
    onComment: () -> Unit,
    onRepost: () -> Unit,
    onReactionDetail: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(top = Space.s3),
        verticalArrangement = Arrangement.spacedBy(Space.s2),
    ) {
        PostRecordLine(
            reactions = state.firstPostReactions,
            reactionCount = state.firstPostReactionCount,
            onReactionDetail = onReactionDetail,
        )

        PostActionRow(
            state = state.postActions(),
            onLike = onLike,
            onCastVote = onCastVote,
            onComment = onComment,
            onRepost = onRepost,
        )
    }
}

/**
 * The first post's buttons, as the shared row wants them.
 *
 * The same figures reach the full-screen viewer, which draws the same row over
 * the picture — see [ReaderState.imageViewerSource].
 */
private fun ReaderState.postActions(): PostActionState = PostActionState(
    postId = firstPostId,
    topicId = topicId,
    voteScore = firstPostVoteScore,
    voteDirection = firstPostVoteDirection,
    canVoteDown = firstPostCanVoteDown,
    liked = firstPostLiked,
    likeCount = firstPostLikeCount,
    commentCount = totalReplyCount,
)

@Composable
private fun ReaderHeader(
    state: ReaderState,
    avatarUrl: String?,
    isSignedIn: Boolean,
    showNodePill: Boolean,
    /** Anything at all under the bar; fills it in. Separate from the pill's cue. */
    scrolledUnder: Boolean,
    onClose: () -> Unit,
    onOpenNode: () -> Unit,
    onCopyLink: () -> Unit,
    onShare: () -> Unit,
    onBookmark: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenMe: () -> Unit,
    onLogin: () -> Unit,
    onReport: () -> Unit,
    onBlockAuthor: () -> Unit,
    onEditFirstPost: () -> Unit,
    /** Staff only. Absent for everyone else rather than shown and refused. */
    isStaff: Boolean,
    onModerate: () -> Unit,
    onDeleteTopic: () -> Unit,
) {
    var moreMenu by remember { mutableStateOf(false) }

    FloatingHeaderBar(
        scrolled = scrolledUnder,
        leading = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeaderIconButton(Lucide.X, stringResource(R.string.common_close), onClick = onClose)
                // The same three facts the node page's own bar shows, in the
                // same order: a topic's node should not look like a different
                // node depending on which screen names it.
                AnimatedVisibility(visible = showNodePill, enter = fadeIn(), exit = fadeOut()) {
                    // A private message has no node to name, so it names the
                    // conversation: the other person, or the group it went to.
                    if (state.isPrivateMessage) {
                        HeaderNodeIdentity(
                            handle = state.pmHandle,
                            name = state.pmName,
                            logoUrl = state.pmAvatarUrl,
                            letter = state.pmName.take(1).uppercase().ifEmpty { "?" },
                        )
                    } else {
                        HeaderNodeIdentity(
                            handle = "n/${state.nodeSlug}",
                            name = state.nodeName,
                            logoUrl = state.nodeLogoUrl,
                            letter = state.nodeName.take(1).uppercase().ifEmpty { "N" },
                            onClick = onOpenNode,
                        )
                    }
                }
            }
        },
        trailing = {
            HeaderGroup {
                // Reply order lives on the "N 条回复" heading (design: 日常 3);
                // a second control up here only made two places to change it.
                CapsuleIconButton(Lucide.EllipsisVertical, stringResource(R.string.common_more), onClick = { moreMenu = true })
                if (isSignedIn) {
                    RemoteAvatar(
                        avatarUrl,
                        stringResource(R.string.common_me),
                        size = 26.dp,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .clickable(onClick = onOpenMe),
                    )
                } else {
                    Box(Modifier.padding(horizontal = 4.dp).clickable(onClick = onLogin)) {
                        GuestAvatar(size = 26.dp)
                    }
                }
            }
        },
    )

    if (moreMenu) {
        // Closed first: reporting, blocking and deleting each open a dialog.
        fun then(action: () -> Unit): () -> Unit = { moreMenu = false; action() }
        ActionSheet(onDismiss = { moreMenu = false }) {
            ActionSheetItem(Lucide.Link, stringResource(R.string.reader_copy_link), onClick = then(onCopyLink))
            ActionSheetItem(Lucide.Share2, stringResource(R.string.common_share), onClick = then(onShare))
            ActionSheetItem(
                Lucide.Bookmark,
                stringResource(if (state.firstPostBookmarked) R.string.reader_unbookmark else R.string.reader_bookmark),
                onClick = then(onBookmark),
            )
            // The opening post's own actions. They are here rather than on
            // the post because the opening post is not a row with a menu of
            // its own — the topic header is what it has instead.
            if (state.firstPostCanEdit) {
                ActionSheetItem(Lucide.Pencil, stringResource(R.string.reader_edit_first), onClick = then(onEditFirstPost))
            }
            ActionSheetItem(Lucide.Flag, stringResource(R.string.reader_report), danger = true, onClick = then(onReport))
            ActionSheetItem(Lucide.Ban, stringResource(R.string.post_more_block_author), danger = true, onClick = then(onBlockAuthor))
            // Moderation last: these are the two that change the thread for
            // everybody, and they belong below the ones that only change it
            // for you. Pin, lock, feature, move and sanctions are in the
            // moderator sheet the first of them opens.
            if (isStaff) {
                ActionSheetItem(Lucide.Shield, stringResource(R.string.mod_entry_moderate), onClick = then(onModerate))
                ActionSheetItem(Lucide.Trash2, stringResource(R.string.reader_topic_delete), danger = true, onClick = then(onDeleteTopic))
            }
        }
    }
}

/**
 * The bar at the foot of a thread — a door, not a desk.
 *
 * Writing a reply needs room: a place for attachments, a toolbar, and a field
 * that can hold more than one line. None of that fits under a keyboard in a
 * 40dp strip, so the strip stops pretending and opens [ReplySheet] instead.
 */
@Composable
private fun ReplyBar(
    isSignedIn: Boolean,
    /** The node only lets members reply, and the reader is not one. */
    mustJoin: Boolean,
    replyTarget: Pair<Int, String>?,
    draft: String,
    onClearTarget: () -> Unit,
    onLogin: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            // Clear at the top, the page's own colour by the pill: the thread
            // runs out under it instead of stopping at a ruled line.
            .background(Brush.verticalGradient(0f to Nocturne.bg.copy(alpha = 0f), 0.4f to Nocturne.bg, 1f to Nocturne.bg))
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(top = 14.dp),
    ) {
        if (replyTarget != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.page + 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.reader_reply_to, replyTarget.second),
                    style = Type.body(12),
                    color = Nocturne.accent,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Lucide.X,
                    stringResource(R.string.reader_cancel_reply),
                    tint = Nocturne.muted(0.45f),
                    modifier = Modifier.size(16.dp).clickable(onClick = onClearTarget),
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.page)
                .padding(bottom = 8.dp)
                .shadow(6.dp, CircleShape)
                .clip(CircleShape)
                .background(Nocturne.surface)
                .border(1.dp, Nocturne.divider, CircleShape)
                .clickable { if (isSignedIn) onOpen() else onLogin() }
                .padding(horizontal = 18.dp, vertical = 12.dp),
        ) {
            // Showing the draft here is the only proof the user gets that
            // closing the sheet did not throw their reply away.
            val hasDraft = isSignedIn && draft.isNotBlank()
            Text(
                if (hasDraft) draft else stringResource(
                    when {
                        !isSignedIn -> R.string.reader_reply_guest
                        mustJoin -> R.string.reader_join_to_reply
                        else -> R.string.reader_reply_hint
                    },
                ),
                style = Type.body(14),
                color = if (hasDraft) Nocturne.text else Nocturne.muted(0.4f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The reply composer.
 *
 * A sheet rather than a screen: the thread stays visible behind it, which is
 * most of what a reply is answering.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReplySheet(
    replyTarget: Pair<Int, String>?,
    text: String,
    onTextChange: (String) -> Unit,
    media: List<ComposerBlock.Media>,
    /** Non-null only while a clip is going up; pictures are gone too fast. */
    uploadProgress: Float?,
    isSubmitting: Boolean,
    /** Rewriting a post rather than writing one; only the heading differs. */
    editing: Boolean = false,
    /** The post's source is still on its way; there is nothing to type into yet. */
    pending: Boolean = false,
    onClearTarget: () -> Unit,
    onPickImage: () -> Unit,
    onPickVideo: () -> Unit,
    onSearchGifs: suspend (String) -> List<com.nodeloc.app.core.model.KlipyGif>,
    onPickGif: (String) -> Unit,
    onRemoveMedia: (Int) -> Unit,
    onEditMedia: (Int) -> Unit,
    onCancelUpload: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit,
) {
    // The hoisted draft is a plain String; the sheet owns the caret, and a
    // reopened draft is resumed from its end rather than its start. Keyed on
    // the fetch so an edit picks its text up when it lands: a reply is never
    // pending, so its field is still remembered exactly once.
    var field by remember(pending) { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    var gifPickerOpen by remember { mutableStateOf(false) }
    var emojiPickerOpen by remember { mutableStateOf(false) }
    var emojiPanel by remember { mutableStateOf(false) }
    val emojiUrls = rememberEmojiUrls()
    val emojiShown = remember(emojiUrls) { EmojiCodeTransformation(emojiUrls) }
    var fieldLayout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // The sheet was opened to type in.
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Nocturne.bg,
    ) {
        val panelHeight = emojiPanelHeight(emojiPanel) { emojiPanel = false }
        // The sheet is a window of its own with a keyboard controller of its
        // own. The one read outside it belongs to the screen underneath, and
        // asking that one to show or hide the keyboard does nothing here.
        val sheetKeyboard = LocalSoftwareKeyboardController.current
        // The first step back puts the emoji away; the second, the sheet.
        androidx.activity.compose.BackHandler(enabled = emojiPanel) { emojiPanel = false }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.page)
                .padding(bottom = 16.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(Space.s3),
        ) {
            // Says which of the two this is. Nothing else changes: the same
            // field, the same attachments, the same send button — rewriting a
            // reply is the same act as writing one.
            if (editing) {
                Text(
                    stringResource(R.string.reader_edit_title),
                    style = Type.body(13, FontWeight.SemiBold),
                    color = Nocturne.muted(0.6f),
                )
            }

            if (replyTarget != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.reader_reply_to, replyTarget.second),
                        style = Type.body(12),
                        color = Nocturne.accent,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        Lucide.X,
                        stringResource(R.string.reader_cancel_reply),
                        tint = Nocturne.muted(0.45f),
                        modifier = Modifier.size(16.dp).clickable(onClick = onClearTarget),
                    )
                }
            }

            // Above the field, not over it: the keyboard already owns the
            // bottom half of the screen here.
            AutocompleteStrip(value = field, onPick = { field = it; onTextChange(it.text) })

            if (pending) {
                Box(Modifier.fillMaxWidth().heightIn(min = 96.dp), Alignment.Center) {
                    NodelocLoader(height = 20.dp, tint = Nocturne.accent)
                }
            } else {
                BasicTextField(
                    value = field,
                    onValueChange = { typed ->
                        field = emojiAwareEdit(field, typed, emojiUrls)
                        onTextChange(field.text)
                    },
                    textStyle = Type.body(15).copy(color = Nocturne.text, lineHeight = Type.lineHeight(15, 5)),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Nocturne.accent),
                    enabled = !isSubmitting,
                    // The site's emoji as pictures, not as their codes; see EmojiField.
                    visualTransformation = emojiShown,
                    onTextLayout = { fieldLayout = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp)
                        .focusRequester(focusRequester),
                    decorationBox = { inner ->
                        Box {
                            if (field.text.isEmpty()) {
                                Text(stringResource(R.string.reader_reply_hint), style = Type.body(15), color = Nocturne.muted(0.32f))
                            }
                            inner()
                            EmojiOverlay(field.text, emojiUrls, fieldLayout)
                        }
                    },
                )
            }

            if (media.isNotEmpty()) {
                ReplyMediaStrip(media, uploadProgress, onRemoveMedia, onEditMedia, onCancelUpload)
            }

            // The app's toast is drawn in the window under this sheet, so a
            // refused reply or a failed upload said nothing here: the send
            // button just came back. Whatever the toast says is said in the
            // sheet too, for as long as the toast is up.
            val notice by ToastCenter.notice.collectAsState()
            notice?.let { Text(it.text, style = Type.body(13), color = Nocturne.danger) }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.s6),
            ) {
                // One attachment per reply: whichever kind was picked first
                // is the kind this reply has, and there is no second slot.
                val canAttach = media.isEmpty()
                ReplyToolbarIcon(Lucide.Image, stringResource(R.string.compose_image), canAttach, onPickImage)
                ReplyToolbarIcon(Lucide.Video, stringResource(R.string.compose_video), canAttach, onPickVideo)
                ReplyToolbarIcon(Lucide.Film, stringResource(R.string.compose_gif), canAttach) {
                    gifPickerOpen = true
                }
                // One key, two faces: it offers whichever of the keyboard and
                // the emoji is not showing, and they trade places under the
                // reply instead of a second sheet covering it.
                ReplyToolbarIcon(
                    if (emojiPanel) Lucide.Keyboard else Lucide.Smile,
                    stringResource(if (emojiPanel) R.string.emoji_show_keyboard else R.string.compose_emoji),
                    true,
                ) {
                    if (emojiPanel) {
                        runCatching { focusRequester.requestFocus() }
                        sheetKeyboard?.show()
                    } else {
                        emojiPanel = true
                        sheetKeyboard?.hide()
                    }
                }
                Spacer(Modifier.weight(1f))
                val ready = (field.text.isNotBlank() || media.any { !it.isPending }) &&
                    !isSubmitting &&
                    !pending &&
                    media.none { it.isPending }
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (ready) Nocturne.accent else Nocturne.surface)
                        .clickable(enabled = ready) {
                            keyboard?.hide()
                            onSubmit()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSubmitting) {
                        NodelocLoader(height = 18.dp, tint = Nocturne.bg)
                    } else {
                        Icon(
                            Lucide.Send,
                            stringResource(R.string.reader_send),
                            tint = if (ready) Nocturne.bg else Nocturne.muted(0.35f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            if (emojiPanel) {
                EmojiPanel(
                    onPick = {
                        field = insertEmoji(field, it)
                        onTextChange(field.text)
                    },
                    onPickText = {
                        field = insertText(field, it)
                        onTextChange(field.text)
                    },
                    onBackspace = {
                        field = deleteBackward(field)
                        onTextChange(field.text)
                    },
                    onSearch = { emojiPickerOpen = true },
                    modifier = Modifier.height(panelHeight),
                    edge = 0.dp,
                )
            }
        }
    }

    // Stacked above the reply sheet rather than replacing it: picking a GIF or
    // searching the emoji is a detour, and the half-written reply stays where it was.
    if (emojiPickerOpen) {
        EmojiPickerSheet(
            onPick = {
                field = insertEmoji(field, it)
                onTextChange(field.text)
            },
            onDismiss = { emojiPickerOpen = false },
        )
    }

    if (gifPickerOpen) {
        GifPickerSheet(
            search = onSearchGifs,
            onDismiss = { gifPickerOpen = false },
            onPick = {
                onPickGif(it)
                gifPickerOpen = false
            },
        )
    }
}

/** Attachments staged for a reply, at the same size the composer uses. */
@Composable
private fun ReplyToolbarIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Icon(
        icon,
        label,
        tint = Nocturne.muted(if (enabled) 0.55f else 0.22f),
        // A dimmed icon that does nothing on tap reads as a broken button; the
        // toast is the only place the rule can be said.
        modifier = Modifier.size(22.dp).clickable {
            if (enabled) onClick() else ToastCenter.show(R.string.reader_reply_one_media)
        },
    )
}


/**
 * What the full-screen viewer's bar says about this topic — the same five
 * things a feed row would have handed it.
 *
 * A private message has no node, so the conversation's own handle stands in
 * rather than leaving the top of the viewer blank.
 */
private fun ReaderState.imageViewerSource(
    /**
     * A reply's picture opens this same viewer, and the buttons under it would
     * be the *first* post's — a vote cast from a photograph in a reply would
     * land on the topic. It gets the counts and no buttons, as it always had.
     */
    withActions: Boolean = true,
): ImageViewerSource = ImageViewerSource(
    node = if (isPrivateMessage) pmHandle else "n/$nodeSlug",
    title = title,
    authorName = firstAuthor?.displayName?.takeIf { it.isNotBlank() }
        ?: firstAuthor?.username.orEmpty(),
    avatarUrl = firstAuthor?.avatarUrl,
    avatarLetter = firstAuthor?.initial ?: title.take(1),
    likeCount = firstPostLikeCount,
    commentCount = totalReplyCount,
    actions = postActions().takeIf { withActions },
)

@Composable
private fun ReplyMediaStrip(
    media: List<ComposerBlock.Media>,
    uploadProgress: Float?,
    onRemove: (Int) -> Unit,
    onEdit: (Int) -> Unit,
    onCancelUpload: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val itemWidth = (maxWidth - Space.s3 * 2) / 2.5f
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Space.s3),
        ) {
            media.forEachIndexed { index, item ->
                Box(
                    Modifier
                        .width(itemWidth)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(Radius.md))
                        .background(Nocturne.surface),
                ) {
                    AsyncImage(
                        model = item.pendingPreview?.let { java.io.File(it) }
                            ?: DiscourseConfig.absoluteUrl(item.displayUrl)
                            // A clip whose poster upload failed still has the frame here.
                            ?: item.posterPath?.let { java.io.File(it) },
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (item.isPending) {
                        Box(
                            Modifier.matchParentSize().background(Nocturne.bg.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            // A clip is slow enough that a spinner is a worse
                            // answer than a number.
                            if (uploadProgress != null) {
                                UploadProgressRing(uploadProgress, onCancel = onCancelUpload, diameter = 38.dp)
                            } else {
                                NodelocLoader(height = 22.dp)
                            }
                        }
                    } else {
                        Row(
                            Modifier.align(Alignment.TopEnd).padding(5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            // A GIF from Klipy is hosted elsewhere and a clip
                            // restored without its file has nothing to reopen.
                            if (item.isReeditable) {
                                ReplyMediaAction(
                                    Lucide.Pencil,
                                    stringResource(R.string.compose_media_edit),
                                ) { onEdit(index) }
                            }
                            ReplyMediaAction(
                                Lucide.Trash2,
                                stringResource(R.string.compose_media_remove),
                            ) { onRemove(index) }
                        }
                    }
                }
            }
        }
    }
}

/** One control on a reply's attachment: a dark disc with an icon in it. */
@Composable
private fun ReplyMediaAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(Nocturne.bg.copy(alpha = 0.82f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = Nocturne.text, modifier = Modifier.size(13.dp))
    }
}
