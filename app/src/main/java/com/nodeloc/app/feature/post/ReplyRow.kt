package com.nodeloc.app.feature.post

import com.nodeloc.app.core.design.ActionSheetItem
import com.nodeloc.app.core.design.ActionSheet
import com.composables.icons.lucide.Ban
import com.composables.icons.lucide.Flag
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Undo2
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Ellipsis
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.EllipsisVertical
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Reply
import com.composables.icons.lucide.Heart
import com.composables.icons.lucide.ChevronUp
import com.nodeloc.app.R
import com.nodeloc.app.core.design.LocalReduceMotion
import com.nodeloc.app.core.design.LowScoreFold
import com.nodeloc.app.core.design.ConfirmDialog
import com.nodeloc.app.core.design.BadgeTitleText
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.NodelocLoader
import com.nodeloc.app.core.design.NodeFlairChip
import com.nodeloc.app.core.design.PillTone
import com.nodeloc.app.core.design.RemoteAvatar
import com.nodeloc.app.core.design.Space
import com.nodeloc.app.core.design.TagChip
import com.nodeloc.app.core.design.TagStyle
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.design.VoteControl
import com.nodeloc.app.core.design.colors
import com.nodeloc.app.core.html.PostContentView
import com.nodeloc.app.core.html.PostLinks
import com.nodeloc.app.core.html.PostVideo
import com.nodeloc.app.core.html.PostImage
import com.nodeloc.app.core.model.PostComment
import com.nodeloc.app.core.model.VoteDirection

/**
 * One vertical guide per ancestor level, and the indent they measure out.
 *
 * Every level draws its line, including the levels whose branch has no further
 * siblings: a long chain of one-reply-each is the common shape in a real
 * thread, and without the lines those replies just drift rightwards with
 * nothing tying them to the reply they answer.
 */
private val IndentStep = 14.dp
private val RailInset = Space.page
private val AvatarSize = 24.dp

/**
 * One row of the flattened reply tree.
 *
 * The rails are drawn from [PostComment.nestingDepth] rather than by nesting
 * composables, which is what lets the whole thread live in a flat LazyColumn:
 * each row measures on its own, no matter how deep the conversation goes.
 */
@Composable
fun ReplyRow(
    comment: PostComment,
    collapsed: Boolean,
    isLoadingChildren: Boolean,
    onToggleCollapse: () -> Unit,
    onOpenAuthor: (String) -> Unit,
    onLike: () -> Unit,
    onVote: (VoteDirection) -> Unit,
    /** Casts a named face; null where the reader cannot vote at all. */
    onPickFace: ((VoteDirection, String) -> Unit)?,
    /** The site folded this reply for its score; see LowScoreFold. */
    lowScore: Boolean,
    onExpandLowScore: () -> Unit,
    onReply: () -> Unit,
    onReactionDetail: () -> Unit,
    onShare: () -> Unit,
    /** Already bookmarked: the menu offers to take it off instead. */
    bookmarked: Boolean,
    onBookmark: () -> Unit,
    onReport: () -> Unit,
    onBlockAuthor: () -> Unit,
    /** Null when the reader is not staff: pinning is theirs alone. */
    onTogglePin: (() -> Unit)?,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onRecover: () -> Unit,
    onToggleLock: () -> Unit,
    /** Staff, for the lock item — everything else is gated by the server's flags. */
    isStaff: Boolean,
    /** Moderators: the reply's moderation sheet (delete with a reason, sanction the author). */
    onModerate: (() -> Unit)? = null,
    /** Edited posts, for the author and moderators: the edit history sheet. */
    onShowHistory: (() -> Unit)? = null,
    onOpenLink: (String) -> Unit,
    onOpenImage: (PostImage) -> Unit,
    onOpenVideo: (PostVideo) -> Unit,
    onLoadMoreChildren: (Int) -> Unit,
    pollSlot: @Composable (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Link cards and this reply's click counts; see [ReaderState.linksFor]. */
    links: PostLinks = PostLinks.Empty,
    /** Written by the topic's author: the 楼主 pill. */
    isOp: Boolean = false,
    /** This reply is the topic's accepted answer. */
    isAccepted: Boolean = false,
    /** Null for everyone who may not accept or withdraw an answer here. */
    onToggleAccepted: (() -> Unit)? = null,
    /** What the activity log says about a deleted reply; null when it says nothing. */
    deletion: ReplyDeletion? = null,
    /** The author and moderators may open a deleted reply's source. */
    canRevealOriginal: Boolean = false,
    /** The source, once opened. */
    revealedSource: String? = null,
    onToggleOriginal: () -> Unit = {},
    /** A translation asked for under this reply; see [PostTranslation]. */
    translation: PostTranslation? = null,
    translating: Boolean = false,
    /** The reader's server language; [TranslateLine] offers 翻译 against it. */
    readerCode: String = "",
    /** Null hides 翻译 altogether. */
    onTranslate: ((String?) -> Unit)? = null,
) {
    if (comment.isLoadMore) {
        LoadMoreRow(comment, isLoadingChildren) { onLoadMoreChildren(comment.loadMoreParent) }
        return
    }

    val depth = comment.nestingDepth
    // Held by the row, not by the dots: a long press anywhere on the reply
    // opens the same menu the dots do.
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    // The whole row collapses, not just the glyphs in it. Children that mean
    // something else — the avatar, links, the action icons — claim their own
    // taps first, so hoisting this costs them nothing and makes the padding,
    // the indent and the blank space beside the timestamp work too.
    Row(
        modifier
            .fillMaxWidth()
            .replyRails(depth, Nocturne.divider)
            .combinedClickable(
                onClick = onToggleCollapse,
                onLongClick = {
                    if (!comment.deleted) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menuOpen = true
                    }
                },
            ),
    ) {
        Spacer(Modifier.width(RailInset + IndentStep * depth))
        if (comment.deleted) {
            DeletedReply(comment, deletion, canRevealOriginal, revealedSource, onToggleOriginal, onRecover)
            return@Row
        }
        Column(
            Modifier
                .weight(1f)
                .padding(end = Space.page, top = 10.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s2),
        ) {
            // The face is on the name's line, not in a column of its own: a
            // column cost every reply forty points of width all the way down,
            // and at the fourth level that left the words a third of the screen.
            Row(verticalAlignment = Alignment.CenterVertically) {
                RemoteAvatar(
                    comment.avatarUrl,
                    comment.author.take(1).uppercase(),
                    variant = comment.id % 2,
                    size = AvatarSize,
                    modifier = Modifier.clip(CircleShape).clickable { onOpenAuthor(comment.author) },
                )
                Spacer(Modifier.width(8.dp))
                AuthorRow(comment, collapsed, isOp, isAccepted, onShowHistory)
            }

            // Collapsing hides a whole subtree, so the body slides rather than
            // vanishes — otherwise everything below it jumps and the reader
            // loses their place. Honours the reader's reduce-motion setting.
            val motion = !LocalReduceMotion.current
            AnimatedVisibility(
                visible = !collapsed,
                enter = if (motion) expandVertically(CollapseSize) + fadeIn(CollapseAlpha) else EnterTransition.None,
                exit = if (motion) shrinkVertically(CollapseSize) + fadeOut(CollapseAlpha) else ExitTransition.None,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.s2)) {
                    val shown = translation?.takeUnless { it.showingOriginal }?.content ?: comment.content
                    val body = @Composable {
                        PostContentView(
                            content = shown,
                            baseSize = 15,
                            lineExtra = 7,
                            onOpenLink = onOpenLink,
                            onOpenImage = onOpenImage,
                            // Both were left at their no-op defaults: a poll in
                            // a reply rendered as a blank gap where the
                            // placeholder was, and a video drew its poster and
                            // play button but did nothing when tapped.
                            onOpenVideo = onOpenVideo,
                            onOpenMention = onOpenAuthor,
                            pollSlot = pollSlot,
                            links = links,
                        )
                    }
                    // Folded by score, which is a different thing from the
                    // collapse above: that one is the reader hiding a subtree,
                    // this one is the site saying the thread thought little of
                    // this reply. The actions stay out of the fold — voting on
                    // a folded post is how it gets unfolded for everyone.
                    if (lowScore) LowScoreFold(maxHeight = 64.dp, onExpand = onExpandLowScore) { body() }
                    else body()

                    comment.redEnvelopeClaim?.pointsReceived?.let { points ->
                        TagChip(stringResource(R.string.reader_claimed_points, points), style = TagStyle.Accent2)
                    }

                    ActionRow(
                        comment = comment,
                        menuOpen = menuOpen,
                        onMenu = { menuOpen = it },
                        topLevel = depth == 0,
                        onLike = onLike,
                        onVote = onVote,
                        onPickFace = onPickFace,
                        onReply = onReply,
                        onReactionDetail = onReactionDetail,
                        onShare = onShare,
                        bookmarked = bookmarked,
                        onBookmark = onBookmark,
                        onReport = onReport,
                        onBlockAuthor = onBlockAuthor,
                        onTogglePin = onTogglePin,
                        onEdit = onEdit,
                        onDelete = onDelete,
                        onRecover = onRecover,
                        onToggleLock = onToggleLock,
                        isStaff = isStaff,
                        onModerate = onModerate,
                        onShowHistory = onShowHistory,
                        isAccepted = isAccepted,
                        onToggleAccepted = onToggleAccepted,
                        // In the row, not on a line of its own above it: one
                        // more small control costs a reply no height.
                        translate = onTranslate?.takeIf { !comment.deleted }?.let { pick ->
                            {
                                TranslateLine(
                                    content = comment.content,
                                    sourceLocale = comment.sourceLocale,
                                    translation = translation,
                                    translating = translating,
                                    readerCode = readerCode,
                                    onTranslate = pick,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * A deleted reply keeps its floor and its place in the tree — the replies
 * under it still answer something — but not its author or its words. Who
 * removed it, and why, come from the activity log; the source is fetched on
 * demand for the two kinds of people the server will give it to.
 */
@Composable
private fun DeletedReply(
    comment: PostComment,
    deletion: ReplyDeletion?,
    canReveal: Boolean,
    revealed: String?,
    onToggleOriginal: () -> Unit,
    onRecover: () -> Unit,
) {
    Row(Modifier.padding(top = 10.dp, bottom = 8.dp, end = Space.page)) {
        Box(
            Modifier.size(AvatarSize).clip(CircleShape).background(Nocturne.neutral300),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Lucide.Trash2, null, tint = Nocturne.textTertiary, modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.reader2_deleted_header, comment.time),
                style = Type.body(13),
                color = Nocturne.textSecondary,
            )
            val byAuthor = deletion?.actor != null && deletion.actor.equals(comment.author, ignoreCase = true)
            val notice = when {
                deletion == null -> stringResource(R.string.reader_deleted_badge)
                byAuthor -> stringResource(R.string.reader2_deleted_by_author)
                deletion.reason != null -> stringResource(R.string.reader2_deleted_by_mod_reason, deletion.reason)
                else -> stringResource(R.string.reader2_deleted_by_mod)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Nocturne.neutral200)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(notice, style = Type.body(14), color = Nocturne.textSecondary, modifier = Modifier.weight(1f))
                if (canReveal) {
                    Text(
                        stringResource(if (revealed != null) R.string.reader2_hide_original else R.string.reader2_view_original),
                        style = Type.body(14, FontWeight.SemiBold),
                        color = Nocturne.accent,
                        modifier = Modifier.clickable(onClick = onToggleOriginal),
                    )
                }
            }
            if (revealed != null) {
                val panel = RoundedCornerShape(10.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(panel)
                        .background(Nocturne.bg)
                        .border(1.dp, Nocturne.neutral500, panel)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallPill(stringResource(R.string.reader2_original_private), PillTone.Warning)
                        Text(
                            stringResource(R.string.reader3_original_of, comment.author),
                            style = Type.body(12),
                            color = Nocturne.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(revealed, style = Type.body(14), color = Nocturne.textSecondary)
                }
            }
            // Who can undo it, said where the undo is: the server lets only the
            // author bring back what they deleted themselves.
            when {
                deletion == null -> Unit
                byAuthor -> Text(stringResource(R.string.reader3_deleted_self_note), style = Type.body(12), color = Nocturne.textTertiary)
                deletion.actor != null ->
                    Text(stringResource(R.string.reader3_deleted_actor, deletion.actor), style = Type.body(12), color = Nocturne.textTertiary)
            }
            // Recovery stays where it was, under the placeholder rather than in
            // a menu the placeholder no longer has.
            if (comment.canRecover) {
                Text(
                    stringResource(R.string.reader_recover),
                    style = Type.body(13, FontWeight.SemiBold),
                    color = Nocturne.accent,
                    modifier = Modifier.clickable(onClick = onRecover),
                )
            }
        }
    }
}

@Composable
private fun AuthorRow(
    comment: PostComment,
    collapsed: Boolean,
    isOp: Boolean,
    isAccepted: Boolean,
    onShowHistory: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Everything identifying the author is one weighted group, and the
        // chevron follows it. Weighting the title *and* a trailing spacer split
        // the leftover space between them, which left the chevron parked
        // mid-row on anyone who has a title.
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 「昵称 u/用户名」, or a bold `u/用户名` without a nickname, the
            // same as the web's post page (design Post, 2026-12-15).
            AuthorName(
                comment.author,
                comment.authorName,
                modifier = Modifier.weight(1f, fill = false),
                // The topic's author stands out down the whole thread by colour, not
                // only by the pill, which is easy to miss at a scroll.
                color = if (isOp) Nocturne.accent else Nocturne.text,
            )
            if (isOp) SmallPill(stringResource(R.string.reader2_op), PillTone.Accent)
            if (isAccepted) SmallPill(stringResource(R.string.reader2_best_answer), PillTone.Accent)
            comment.flairUrl?.let {
                RemoteAvatar(it, "", size = 14.dp)
            }
            comment.nodeFlair?.let { NodeFlairChip(it) }
            comment.authorTitle?.takeIf { it.isNotBlank() }?.let {
                BadgeTitleText(it, size = 11, modifier = Modifier.weight(1f, fill = false))
            }
            // Before the time rather than after: the server has already moved
            // this reply to the top, and the badge is what stops that looking
            // like the sort being wrong.
            if (comment.pinned) {
                Icon(
                    Lucide.Pin,
                    stringResource(R.string.reader_pinned_badge),
                    tint = Nocturne.accent,
                    modifier = Modifier.size(12.dp),
                )
            }
            Text("· ${comment.time}", style = Type.body(13), color = Nocturne.textSecondary, maxLines = 1)
            PostDeviceBadge(comment.postedVia)
            // An edited reply says so beside its time, for everyone; only those
            // the server shows the history to can open it from here.
            if (comment.version > 1) {
                Text(
                    "· " + stringResource(R.string.chat_edited),
                    style = Type.body(12),
                    color = Nocturne.textTertiary,
                    maxLines = 1,
                    modifier = if (onShowHistory != null) Modifier.clickable(onClick = onShowHistory) else Modifier,
                )
            }
            if (comment.locked) {
                TagChip(stringResource(R.string.reader_locked_badge))
            }
            // After the time, the same place the opening post keeps it. A line
            // of its own was the web's shape and it does not survive the move:
            // there a reply is a wide block with room under the name, here it
            // is a narrow indented one, and the extra line cost every reply in
            // the thread height for a badge most of them do not have.
            comment.source?.takeIf { it.isNotBlank() }?.let {
                TagChip(stringResource(R.string.post_source_from, it))
            }
        }
        if (comment.hasChildren || collapsed) {
            Icon(
                if (collapsed) Lucide.ChevronDown else Lucide.ChevronUp,
                stringResource(if (collapsed) R.string.common_expand else R.string.common_collapse),
                tint = Nocturne.textTertiary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** The 18-high pill beside a reply's name; StatusPill's 22 crowds a 13sp line. */
@Composable
private fun SmallPill(text: String, tone: PillTone) {
    val (ground, ink) = tone.colors()
    Box(
        Modifier.height(18.dp).clip(CircleShape).background(ground).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.body(11, FontWeight.Bold), color = ink, maxLines = 1)
    }
}

@Composable
private fun ActionRow(
    comment: PostComment,
    menuOpen: Boolean,
    onMenu: (Boolean) -> Unit,
    /** A reply to the topic itself, which spells 回复 out; deeper ones show the arrow alone. */
    topLevel: Boolean,
    onLike: () -> Unit,
    onVote: (VoteDirection) -> Unit,
    onPickFace: ((VoteDirection, String) -> Unit)?,
    onReply: () -> Unit,
    onReactionDetail: () -> Unit,
    onShare: () -> Unit,
    /** Already bookmarked: the menu offers to take it off instead. */
    bookmarked: Boolean,
    onBookmark: () -> Unit,
    onReport: () -> Unit,
    onBlockAuthor: () -> Unit,
    onTogglePin: (() -> Unit)?,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onRecover: () -> Unit,
    onToggleLock: () -> Unit,
    isStaff: Boolean,
    onModerate: (() -> Unit)? = null,
    onShowHistory: (() -> Unit)? = null,
    isAccepted: Boolean,
    onToggleAccepted: (() -> Unit)?,
    translate: (@Composable () -> Unit)? = null,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val ink = Nocturne.textSecondary
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        // What was said about the reply sits at the start; what the reader can
        // do to it is gathered at the end, under the thumb, in the order the
        // hand uses them least to most: the dots, reply, the vote.
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // The tally of faces is what was actually said, beside the reply it
        // was said to.
        ReactionSummary(
            reactions = comment.reactions,
            total = comment.reactionCount,
            onClick = onReactionDetail,
        )
        translate?.invoke()
        Spacer(Modifier.weight(1f))
        // Out of the menu for the people who can use it: the board puts
        // 采纳 in the row itself, since accepting is what a question's author
        // came back to do. Everyone else still sees no trace of it.
        onToggleAccepted?.let { toggle ->
            Row(
                Modifier.clickable(onClick = toggle),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Lucide.CircleCheck, null, tint = if (isAccepted) Nocturne.accent else ink, modifier = Modifier.size(15.dp))
                Text(
                    stringResource(if (isAccepted) R.string.reader3_accepted else R.string.reader3_accept),
                    style = Type.body(13, FontWeight.Bold),
                    color = if (isAccepted) Nocturne.accent else ink,
                )
            }
        }

        Box {
            Icon(
                Lucide.Ellipsis,
                stringResource(R.string.common_more),
                tint = Nocturne.textTertiary,
                modifier = Modifier.clip(CircleShape).clickable { onMenu(true) }.padding(2.dp).size(20.dp),
            )
            if (menuOpen) {
                // Closed first: several of these open a dialog of their own.
                fun then(action: () -> Unit): () -> Unit = { onMenu(false); action() }
                ActionSheet(onDismiss = { onMenu(false) }) {
                    ActionSheetItem(Lucide.Share2, stringResource(R.string.common_share), onClick = then(onShare))
                    ActionSheetItem(
                        Lucide.Bookmark,
                        stringResource(if (bookmarked) R.string.reader_unbookmark else R.string.reader_bookmark),
                        onClick = then(onBookmark),
                    )
                    onToggleAccepted?.let { toggle ->
                        ActionSheetItem(
                            Lucide.CircleCheck,
                            stringResource(if (isAccepted) R.string.reader2_unmark_answer else R.string.reader2_mark_answer),
                            onClick = then(toggle),
                        )
                    }
                    onTogglePin?.let { toggle ->
                        ActionSheetItem(
                            Lucide.Pin,
                            stringResource(if (comment.pinned) R.string.reader_unpin else R.string.reader_pin),
                            onClick = then(toggle),
                        )
                    }
                    // Offered exactly when the server said so. `can_edit` already
                    // weighs the edit window, the trust level, the lock, whether
                    // the topic is archived — deciding any of that here would be a
                    // second opinion, and a stale one.
                    if (comment.canEdit) {
                        ActionSheetItem(Lucide.Pencil, stringResource(R.string.reader_edit), onClick = then(onEdit))
                    }
                    if (comment.canRecover) {
                        ActionSheetItem(Lucide.Undo2, stringResource(R.string.reader_recover), onClick = then(onRecover))
                    }
                    if (onShowHistory != null) {
                        ActionSheetItem(Lucide.History, stringResource(R.string.history_title), onClick = then(onShowHistory))
                    }
                    if (isStaff) {
                        ActionSheetItem(
                            Lucide.Lock,
                            stringResource(if (comment.locked) R.string.reader_unlock else R.string.reader_lock),
                            onClick = then(onToggleLock),
                        )
                        if (onModerate != null) {
                            ActionSheetItem(Lucide.Shield, stringResource(R.string.mod_entry_moderate), onClick = then(onModerate))
                        }
                    }
                    // The ones that cannot be taken back, last and in the
                    // warning colour, away from where a thumb lands first.
                    ActionSheetItem(Lucide.Flag, stringResource(R.string.reader_report), danger = true, onClick = then(onReport))
                    ActionSheetItem(
                        Lucide.Ban,
                        stringResource(R.string.post_more_block_author),
                        danger = true,
                        onClick = then(onBlockAuthor),
                    )
                    if (comment.canDelete) {
                        ActionSheetItem(Lucide.Trash2, stringResource(R.string.reader_delete), danger = true) {
                            onMenu(false)
                            confirmDelete = true
                        }
                    }
                }
            }

            // Deleting is the one action here with nothing to undo from the
            // app, so it asks. The wording says where the post goes rather
            // than only that it goes.
            if (confirmDelete) {
                ConfirmDialog(
                    title = stringResource(R.string.reader_delete_confirm),
                    body = stringResource(R.string.reader_delete_confirm_body),
                    confirmLabel = stringResource(R.string.reader_delete),
                    onConfirm = { confirmDelete = false; onDelete() },
                    onDismiss = { confirmDelete = false },
                )
            }
        }
        Row(
            Modifier.clip(CircleShape).clickable(onClick = onReply).padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            // 20, up from 16: replying is the row's main act and was its
            // smallest target.
            Icon(
                Lucide.Reply,
                if (topLevel) null else stringResource(R.string.reader_reply),
                tint = ink,
                modifier = Modifier.size(20.dp),
            )
            // Spelled out where a thread starts and nowhere under it: down a
            // long chain the word repeated on every line was most of the row.
            if (topLevel) {
                Text(stringResource(R.string.reader_reply), style = Type.body(14, FontWeight.Bold), color = ink)
            }
        }
        // Last in the row, at the right edge. discourse-vote replaces the heart rather than joining it: the upvote
        // *is* the like, so both would be the same button twice.
        if (comment.voteScore != null) {
            VoteControl(
                direction = comment.voteDirection,
                score = comment.voteScore,
                canVoteDown = comment.canVoteDown,
                onVote = onVote,
                onPickFace = onPickFace,
                iconSize = 18.dp,
                textSize = 13,
                ground = false,
            )
        } else {
            Row(
                Modifier.clickable(onClick = onLike),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    // Lucide has no solid heart, so the tint carries the state alone.
                    Lucide.Heart,
                    stringResource(R.string.reader_like),
                    tint = if (comment.isLiked) Nocturne.love else ink,
                    modifier = Modifier.size(18.dp),
                )
                if (comment.votes > 0) {
                    Text("${comment.votes}", style = Type.body(13, FontWeight.Bold), color = ink)
                }
            }
        }
    }
}

@Composable
private fun LoadMoreRow(comment: PostComment, isLoading: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().replyRails(comment.nestingDepth, Nocturne.divider)) {
        Spacer(Modifier.width(RailInset + IndentStep * comment.nestingDepth))
        Row(
            Modifier
                .weight(1f)
                .clickable(enabled = !isLoading, onClick = onClick)
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isLoading) {
                NodelocLoader(height = 16.dp)
            } else {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Nocturne.accent))
            }
            Text(
                pluralStringResource(R.plurals.reader_load_more_replies, comment.loadMoreRemaining, comment.loadMoreRemaining),
                style = Type.body(13, FontWeight.Medium),
                color = Nocturne.accent,
            )
        }
    }
}

/**
 * Collapse motion.
 *
 * A deceleration curve, not the default spring: a spring starts from zero
 * velocity and spends its first frames barely moving, which reads as a pause
 * before the collapse rather than the collapse itself. This leaves at full
 * speed on the first frame and settles into place.
 *
 * The fade is deliberately shorter than the height change. Run at the same
 * length it dims the text while the row is still full height, and the eye
 * reads that as "something happened" before it reads "this is closing".
 */
private val CollapseSize = tween<IntSize>(durationMillis = 160, easing = LinearOutSlowInEasing)
private val CollapseAlpha = tween<Float>(durationMillis = 90, easing = LinearEasing)

/**
 * The ancestor guides, drawn rather than laid out.
 *
 * A laid-out rail has to `fillMaxHeight`, which forces `IntrinsicSize.Min` on
 * the row — and an intrinsic pass reports [AnimatedVisibility]'s *target* size,
 * not its animated one. The rails and the row height would then sit still for
 * the whole collapse and snap on the final frame. Drawing them takes the real,
 * animated height every frame instead, and costs no measure pass at all.
 */
private fun Modifier.replyRails(depth: Int, color: Color): Modifier = drawBehind {
    val step = IndentStep.toPx()
    // One physical pixel, not one dp: a rail is a hairline, and scaling it with
    // density turns it into a bar on a phone with a dense screen.
    val lineWidth = 1f
    val start = RailInset.toPx()
    repeat(depth) { level ->
        drawRect(
            color = color,
            topLeft = Offset(start + level * step, 0f),
            size = Size(lineWidth, size.height),
        )
    }
}
