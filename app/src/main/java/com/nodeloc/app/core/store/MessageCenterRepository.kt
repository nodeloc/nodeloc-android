package com.nodeloc.app.core.store

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import com.nodeloc.app.core.network.MessageBusClient
import com.nodeloc.app.core.network.BusChannels
import com.nodeloc.app.core.util.runCatchingCancellable
import android.content.Context
import com.nodeloc.app.R
import com.nodeloc.app.core.model.ChatChannelSummary
import com.nodeloc.app.core.model.ChatChannelsResponse
import com.nodeloc.app.core.model.DiscourseNotification
import com.nodeloc.app.core.model.InboxNotification
import com.nodeloc.app.core.model.PrivateMessageSummary
import com.nodeloc.app.core.model.PrivateMessagesResponse
import com.nodeloc.app.core.network.DiscourseClient
import com.nodeloc.app.core.network.ApiNotification
import com.nodeloc.app.core.network.ApiNotificationList
import com.nodeloc.app.core.network.Legacy
import com.nodeloc.app.core.network.NodelocApi
import com.nodeloc.app.core.network.servesSnapshot
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.util.DiscourseFormat
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where a notification goes when tapped. */
sealed interface NotificationTarget {
    data class Topic(val topicId: Int, val postNumber: Int?) : NotificationTarget
    data class Chat(val channelId: Int, val messageId: Int?) : NotificationTarget
    data class Web(val url: String) : NotificationTarget
}

/**
 * One source of truth for notification wording, shared by the inbox rows and
 * the push banners so the same event never gets described two different ways.
 */
object NotificationFormatter {

    enum class Kind { Like, Comment, Message, System, Star }

    /**
     * Discourse's `notification_type` ids, as this deployment reports them in
     * `site.json`'s `notification_types` map — the core set plus the plugins
     * nodeloc runs. Plugin ids are assigned at registration, so they are
     * site-specific rather than universal; the `else` branch keeps an unknown
     * one merely miscategorised rather than lost.
     */
    object Type {
        const val MENTIONED = 1
        const val REPLIED = 2
        const val QUOTED = 3
        const val EDITED = 4
        const val LIKED = 5
        const val PRIVATE_MESSAGE = 6
        const val INVITED_TO_PRIVATE_MESSAGE = 7
        const val INVITEE_ACCEPTED = 8
        const val POSTED = 9
        const val MOVED_POST = 10
        const val LINKED = 11
        const val GRANTED_BADGE = 12
        const val INVITED_TO_TOPIC = 13
        const val CUSTOM = 14
        const val GROUP_MENTIONED = 15
        const val GROUP_MESSAGE_SUMMARY = 16
        const val WATCHING_FIRST_POST = 17
        const val TOPIC_REMINDER = 18
        const val LIKED_CONSOLIDATED = 19
        const val POST_APPROVED = 20
        const val MEMBERSHIP_REQUEST_ACCEPTED = 22
        const val MEMBERSHIP_REQUEST_CONSOLIDATED = 23
        const val BOOKMARK_REMINDER = 24
        const val REACTION = 25
        const val VOTES_RELEASED = 26
        const val EVENT_REMINDER = 27
        const val EVENT_INVITATION = 28
        const val CHAT_MENTION = 29
        const val CHAT_MESSAGE = 30
        const val CHAT_INVITATION = 31
        const val CHAT_GROUP_MENTION = 32
        const val CHAT_QUOTED = 33
        const val ASSIGNED = 34
        const val WATCHING_CATEGORY_OR_TAG = 36
        const val NEW_FEATURES = 37
        const val ADMIN_PROBLEMS = 38
        const val LINKED_CONSOLIDATED = 39
        const val CHAT_WATCHED_THREAD = 40
        const val BOOST = 43

        /** nodeloc's own plugins. */
        const val FOLLOWING = 800
        const val FOLLOWING_CREATED_TOPIC = 801
        const val FOLLOWING_REPLIED = 802
        const val REWARD_RECEIVED = 5000
        const val TOPIC_FEATURED = 6001
        const val LOTTERY_RESULT = 6002
    }

    fun kind(type: Int): Kind = when (type) {
        // Someone valued something you wrote. `reaction` is discourse-reactions;
        // `reward_received` is the site's own points plugin, which is one of the
        // things people are here for — it used to land in "other".
        Type.LIKED, Type.LIKED_CONSOLIDATED, Type.REACTION, Type.REWARD_RECEIVED -> Kind.Like

        // Addressed to you personally, and chat counts: these fell through to
        // Star, so a chat mention escaped the "private messages" toggle and
        // banner as "other".
        Type.PRIVATE_MESSAGE, Type.INVITED_TO_PRIVATE_MESSAGE, Type.EVENT_INVITATION,
        Type.CHAT_MENTION, Type.CHAT_MESSAGE, Type.CHAT_INVITATION, Type.CHAT_GROUP_MENTION,
        Type.CHAT_QUOTED, Type.CHAT_WATCHED_THREAD, Type.INVITED_TO_TOPIC,
        -> Kind.Message

        // Someone wrote something you follow.
        Type.MENTIONED, Type.REPLIED, Type.QUOTED, Type.POSTED, Type.EDITED, Type.LINKED,
        Type.GROUP_MENTIONED, Type.WATCHING_FIRST_POST, Type.WATCHING_CATEGORY_OR_TAG,
        Type.LINKED_CONSOLIDATED, Type.FOLLOWING, Type.FOLLOWING_CREATED_TOPIC,
        Type.FOLLOWING_REPLIED,
        -> Kind.Comment

        // The site talking about itself rather than about a person.
        Type.GROUP_MESSAGE_SUMMARY, Type.INVITEE_ACCEPTED, Type.MOVED_POST, Type.CUSTOM,
        Type.TOPIC_REMINDER, Type.POST_APPROVED, Type.MEMBERSHIP_REQUEST_ACCEPTED,
        Type.MEMBERSHIP_REQUEST_CONSOLIDATED, Type.BOOKMARK_REMINDER, Type.VOTES_RELEASED,
        Type.EVENT_REMINDER, Type.ASSIGNED, Type.NEW_FEATURES, Type.ADMIN_PROBLEMS,
        Type.BOOST, Type.LOTTERY_RESULT, Type.TOPIC_FEATURED,
        -> Kind.System

        else -> Kind.Star
    }

    fun displayName(context: Context, notification: DiscourseNotification, kind: Kind): String =
        if (kind == Kind.System) {
            context.getString(R.string.notif_system)
        } else {
            // Not the site's name: a row headed by the forum's own brand tells
            // the reader the one thing they already know, and it was a literal
            // in code rather than a string anyone could translate.
            notification.data?.displayUsername
                ?: notification.data?.username
                ?: context.getString(R.string.notif_system)
        }

    fun text(context: Context, notification: DiscourseNotification, kind: Kind): String {
        val data = notification.data
        if (kind == Kind.System) {
            val group = data?.groupName ?: context.getString(R.string.notif_group_fallback)
            return data?.inboxCount
                ?.let { context.resources.getQuantityString(R.plurals.notif_group_inbox_count, it, group, it) }
                ?: context.getString(R.string.notif_group_inbox, group)
        }
        if (kind == Kind.Message) {
            return data?.topicTitle ?: context.getString(R.string.notif_private_message)
        }
        data?.topicTitle?.let { title ->
            return when (kind) {
                Kind.Like -> context.getString(R.string.notif_liked, title)
                Kind.Comment -> context.getString(R.string.notif_replied, title)
                else -> title
            }
        }
        data?.badgeName?.let { return context.getString(R.string.notif_badge, it) }
        return context.getString(R.string.notif_generic)
    }

    fun target(notification: DiscourseNotification): NotificationTarget? {
        notification.topicId?.let { return NotificationTarget.Topic(it, notification.postNumber) }
        val data = notification.data
        data?.chatChannelId?.let { return NotificationTarget.Chat(it, data.chatMessageId) }
        data?.badgeId?.let {
            return NotificationTarget.Web("${DiscourseConfig.BASE_URL}/badges/$it/${data.badgeSlug ?: "-"}")
        }
        if (data?.groupName != null && data.username != null) {
            return NotificationTarget.Web(
                "${DiscourseConfig.BASE_URL}/u/${data.username}/messages/group/${data.groupName}",
            )
        }
        return null
    }

    fun row(context: Context, notification: DiscourseNotification): InboxNotification {
        val kind = kind(notification.notificationType)
        return InboxNotification(
            id = notification.id,
            type = notification.notificationType,
            read = notification.read,
            title = displayName(context, notification, kind),
            detail = text(context, notification, kind),
            time = DiscourseFormat.relative(notification.createdAt),
            topicId = notification.topicId,
            postNumber = notification.postNumber,
            slug = notification.slug,
            username = notification.data?.username,
            chatChannelId = notification.data?.chatChannelId,
            chatMessageId = notification.data?.chatMessageId,
            badgeId = notification.data?.badgeId,
            badgeSlug = notification.data?.badgeSlug,
            groupName = notification.data?.groupName,
        )
    }
}

/** The inbox's filter chips, plus the kinds they do not name. */
enum class NoteCategory { Reply, Mention, Vote, Follow, Points, Moderation, System, Other }

/**
 * A notification as the native list describes it.
 *
 * There is no moderation kind on the server: a report to handle, a queue that
 * filled up, a withdrawal to approve all arrive as `system` notes. What marks
 * them as work for a moderator is where they point — the site's `/admin/`
 * pages or a node's `/n/{slug}/manage` — so that is what [category] reads.
 */
data class NotificationMeta(
    val kind: String,
    val category: NoteCategory,
    val actor: String?,
    val actorCount: Int,
    val excerpt: String?,
    val topicTitle: String?,
    val title: String?,
    val body: String?,
    val path: String?,
    /** The post the note is about: 1 is the topic itself, anything higher a comment in it. */
    val postNumber: Int? = null,
    val createdAt: String? = null,
    /** Whether the viewer already follows the actor — what decides the 回关 button. */
    val followingActor: Boolean = false,
) {
    companion object {
        private val NODE_MANAGE = Regex("^/n/[^/]+/manage")

        fun of(item: ApiNotification, followingActor: Boolean = false): NotificationMeta {
            val data = item.data as? JsonObject
            fun field(name: String): String? =
                (data?.get(name) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val path = field("path")
            val category = when (item.kind) {
                "reply", "watching", "message" -> NoteCategory.Reply
                "mention" -> NoteCategory.Mention
                "vote" -> NoteCategory.Vote
                "follow", "followed_topic", "node_topic", "node_hot_topic" -> NoteCategory.Follow
                "system" -> when {
                    path != null && (path.startsWith("/admin/") || path == "/admin" || NODE_MANAGE.containsMatchIn(path)) ->
                        NoteCategory.Moderation
                    field("type") == "points" -> NoteCategory.Points
                    else -> NoteCategory.System
                }
                else -> NoteCategory.Other
            }
            return NotificationMeta(
                kind = item.kind,
                category = category,
                actor = item.actor,
                actorCount = item.actorCount,
                excerpt = field("excerpt")?.let(DiscourseFormat::plainText),
                topicTitle = item.topicTitle,
                title = field("title"),
                body = field("body"),
                path = path,
                postNumber = item.postNumber,
                createdAt = item.createdAt,
                followingActor = followingActor,
            )
        }
    }
}

/** A page of notifications, and the cursor the server handed back for the next one. */
data class NotificationPage(
    val rows: List<Pair<InboxNotification, NotificationMeta>>,
    val nextBefore: Long?,
)

/** Only the flag the shared notification DTO does not carry; everything else is read through that. */
@Serializable
private data class FollowFlags(val notifications: List<FollowFlag> = emptyList())

@Serializable
private data class FollowFlag(val id: Int = 0, val followingActor: Boolean = false)

data class MessageCenterState(
    val notifications: List<InboxNotification> = emptyList(),
    /** What the native list says about each row that the legacy row has no room for; keyed by id. */
    val notificationMeta: Map<Int, NotificationMeta> = emptyMap(),
    /** Where the shared list's next page starts; null when the first page was all there is. */
    val notificationsNextBefore: Long? = null,
    val conversations: List<PrivateMessageSummary> = emptyList(),
    val groupConversations: List<PrivateMessageSummary> = emptyList(),
    val messageGroups: List<String> = emptyList(),
    val selectedGroup: String? = null,
    val channels: List<ChatChannelSummary> = emptyList(),
    val unreadNotifications: Int = 0,
    val unreadPrivateMessages: Int = 0,
    val unreadChat: Int = 0,
    val isLoading: Boolean = false,
    val isLoadingGroup: Boolean = false,
    val needsLogin: Boolean = false,
    val error: Throwable? = null,
    /** Set while the lists are the saved ones because the server was unreachable. */
    val offlineSavedAt: Long? = null,
) {
    /** What the bottom Message tab badges. */
    val unreadTotal: Int get() = unreadNotifications + unreadPrivateMessages + unreadChat

    val visibleConversations: List<PrivateMessageSummary>
        get() = if (selectedGroup == null) conversations else groupConversations
}

/**
 * Shared inbox state: the tab badge and the inbox screen read the same counts
 * rather than each running its own fetch.
 */
class MessageCenterRepository(
    private val baseContext: Context,
    private val client: DiscourseClient,
    private val session: SessionRepository,
    private val bus: MessageBusClient,
    private val snapshots: com.nodeloc.app.core.network.SnapshotStore,
) : AccountScoped {
    /** Read per use: the rows are built in the app's language, which can change while this lives. */
    private val context: Context get() = com.nodeloc.app.core.util.AppLocale.localized(baseContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var badgeSubscription: MessageBusClient.Subscription? = null

    /** One subscription covering every channel this account follows. */
    private var chatSubscription: MessageBusClient.Subscription? = null
    private var watchedChatChannels: Set<String> = emptySet()
    private var chatRefresh: Job? = null
    private val _state = MutableStateFlow(MessageCenterState())
    val state: StateFlow<MessageCenterState> = _state.asStateFlow()

    private var loaded = false

    // The tab badge and the inbox screen both call load(); without this they
    // raced and each fired the same four requests.
    private val loadMutex = Mutex()

    suspend fun reload() = load(force = true)

    suspend fun load(force: Boolean = false) = loadMutex.withLock {
        if (!client.auth.isAuthenticated) {
            _state.value = MessageCenterState(needsLogin = true)
            loaded = false
            return@withLock
        }
        // Inside the lock, so a refresh requested while a load is in flight is
        // honoured rather than absorbed by it — that dropped the very
        // notification the bus had just signalled.
        if (loaded && !force) return@withLock
        _state.value = _state.value.copy(isLoading = true, needsLogin = false, error = null)

        // Nothing on screen yet: the inbox as last seen, at once, while the
        // network is asked. What the server answers replaces it wholesale.
        val savedNotes = snapshots.loadRaw(NOTIFICATIONS_SNAPSHOT)
        val savedChannels = snapshots.load(CHANNELS_SNAPSHOT, ChatChannelsResponse.serializer())
        if (_state.value.notifications.isEmpty() && _state.value.channels.isEmpty()) {
            val notes = savedNotes?.let { runCatching { notificationPage(it.value) }.getOrNull() }?.rows.orEmpty()
            val chats = savedChannels?.let { runCatching { channels(it.value) }.getOrNull() }.orEmpty()
            if (notes.isNotEmpty() || chats.isNotEmpty()) {
                _state.value = _state.value.copy(
                    notifications = notes.map { it.first },
                    notificationMeta = notes.associate { it.first.id to it.second },
                    channels = chats,
                )
            }
        }

        var error: Throwable? = null
        var offlineSince: Long? = null
        // force: the cached CurrentUser is whatever bootstrap fetched, so its
        // unread count never moved and the badge was frozen at launch value.
        val current = session.refresh(force = true)
        val groups = current?.groups.orEmpty().filter { it.hasMessages == true }.map { it.name }

        val page = runCatchingCancellable { fetchNotificationPage(filter = null) }
            .recoverCatching { failure ->
                // The network, not the request: the saved page stands in,
                // and the screen says how old it is instead of failing.
                val saved = savedNotes?.takeIf { failure.servesSnapshot() } ?: throw failure
                notificationPage(saved.value).also { offlineSince = saved.savedAt }
            }
            .onFailure { error = it }
            .getOrNull()
        val fetched = page?.rows.orEmpty()
        val notifications = fetched.map { it.first }
        val meta = fetched.associate { it.first.id to it.second }

        val username = session.username
        val conversations = if (username != null) {
            runCatchingCancellable { conversations(client.privateMessages(username), username) }
                .onFailure { if (error == null) error = it }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val channels = runCatchingCancellable {
            client.chatChannels().also { snapshots.store(CHANNELS_SNAPSHOT, ChatChannelsResponse.serializer(), it) }
        }
            .recoverCatching { failure ->
                val saved = savedChannels?.takeIf { failure.servesSnapshot() } ?: throw failure
                offlineSince = minOf(offlineSince ?: saved.savedAt, saved.savedAt)
                saved.value
            }
            .map(::channels)
            .onFailure { if (error == null) error = it }
            .getOrDefault(emptyList())

        // copy, not a fresh state: rebuilding it silently dropped whichever
        // group inbox the user had selected.
        _state.value = _state.value.copy(
            notifications = notifications,
            notificationMeta = meta,
            notificationsNextBefore = page?.nextBefore,
            conversations = conversations,
            messageGroups = groups,
            channels = channels,
            // Counted from the rows themselves, so the badge and the list it
            // opens onto cannot disagree. The server's own count is the
            // fallback for when that fetch is the one that failed.
            //
            // Messages and chat are excluded because the two counts below
            // already carry them — Discourse's own `unread_notifications`
            // leaves out the same high-priority kinds for the same reason, and
            // counting every row would show each private message twice.
            unreadNotifications = if (error == null || notifications.isNotEmpty()) {
                countUnread(notifications)
            } else {
                current?.unreadNotifications ?: 0
            },
            unreadPrivateMessages = conversations.count { it.unread },
            unreadChat = channels.sumOf { it.unreadCount },
            isLoading = false,
            error = error,
            offlineSavedAt = offlineSince,
        )
        // Only a clean pass counts as loaded, or a failure caches itself until
        // something calls reload(). A pass served from disk is not clean.
        loaded = error == null && offlineSince == null

        // Not `current?.id`. That is this minute's `session/current.json`, and
        // one flaky answer to it used to leave the whole session with nothing
        // subscribed — no badge, no live chat — until the inbox was opened by
        // hand. The cached user serves just as well for a subscription, and
        // the chat channels need no user at all.
        val userId = current?.id ?: session.currentUser.value?.id
        userId?.let(::watchNotifications)
        watchChat(userId, channels.map { channel -> channel.id })
    }

    /**
     * Keeps the chat rows and their unread counts live.
     *
     * A chat message raises no notification unless it names you, so the
     * notification channel above never hears about the ordinary traffic of a
     * group — the inbox sat on whatever it had fetched, and a conversation
     * could go all day without the list noticing. Discourse has no single
     * channel that says "your chat changed" either: the web subscribes to
     * `/chat/{id}/new-messages` per channel, which is why this resubscribes
     * whenever the set of channels does.
     *
     * `/chat/user-tracking-state/{id}` is the same user reading somewhere else
     * — the web, another device — and is what takes the badge back down.
     */
    private fun watchChat(userId: Int?, channelIds: List<Int>) {
        val wanted = buildList {
            // Only this one needs to know who is asking.
            userId?.let { add(BusChannels.chatUserTracking(it)) }
            channelIds.forEach { add(BusChannels.chatNewMessages(it)) }
        }
        if (wanted.isEmpty() || wanted.toSet() == watchedChatChannels) return
        watchedChatChannels = wanted.toSet()
        chatSubscription?.cancel()
        chatSubscription = bus.subscribe(wanted) { refreshChatSoon() }
    }

    /**
     * One refetch per burst.
     *
     * A busy group carries several messages a second, and each of them is an
     * event: without this, an active channel would have the inbox refetching
     * on a loop. The channel list alone is refetched — [reload] is four
     * requests, and nothing else on the inbox changed.
     */
    private fun refreshChatSoon() {
        chatRefresh?.cancel()
        chatRefresh = scope.launch {
            delay(CHAT_REFRESH_DEBOUNCE_MILLIS)
            refreshChannels()
        }
    }

    /** The chat rows, and nothing else. Silent: this is nobody's own action. */
    suspend fun refreshChannels() {
        if (!client.auth.isAuthenticated) return
        val channels = runCatchingCancellable { channels(client.chatChannels()) }.getOrNull() ?: return
        _state.value = _state.value.copy(
            channels = channels,
            unreadChat = channels.sumOf { it.unreadCount },
        )
    }

    /**
     * Keeps the badge live.
     *
     * Signal-only, like every other bus subscription here: the event says this
     * user's notifications changed, and the refetch goes through the mapper
     * that already exists rather than a second, divergent one.
     */
    private fun watchNotifications(userId: Int) {
        if (badgeSubscription != null) return
        badgeSubscription = bus.subscribe(listOf(BusChannels.notifications(userId))) {
            scope.launch { reload() }
        }
    }

    /**
     * The native list, read directly rather than through the Discourse-shaped
     * facade: that mapping keeps a type number and a title and drops the rest —
     * the actor's avatar, how many voted, a system note's body and the path it
     * links to — which is everything the inbox rows and filters are built from.
     *
     * [filter] is the server's own (`reply`, `mention`, `system`, …); null is all.
     */
    suspend fun fetchNotifications(filter: String?): List<Pair<InboxNotification, NotificationMeta>> =
        fetchNotificationPage(filter).rows

    /**
     * One page of the list, and where the next one starts.
     *
     * The body is decoded twice: `following_actor` is not on the shared DTO,
     * and it is the only way to know whether a follower has been followed
     * back without asking about each of them in turn.
     */
    suspend fun fetchNotificationPage(filter: String?, before: Long? = null): NotificationPage {
        val raw = client.api.getRaw(
            "api/v1/notifications",
            buildList {
                add("limit" to "50")
                filter?.let { add("filter" to it) }
                before?.let { add("before" to it.toString()) }
            },
        )
        // The unfiltered first page is the inbox as it opens, and what a cold
        // start without a network shows; kept as sent, since it is read twice.
        if (filter == null && before == null) snapshots.storeRaw(NOTIFICATIONS_SNAPSHOT, raw)
        return notificationPage(raw)
    }

    private fun notificationPage(raw: String): NotificationPage {
        val list = NodelocApi.json.decodeFromString<ApiNotificationList>(raw)
        val following = runCatching { NodelocApi.json.decodeFromString<FollowFlags>(raw) }.getOrNull()
            ?.notifications.orEmpty()
            .associate { it.id to it.followingActor }
        return NotificationPage(
            rows = list.notifications.map { item ->
                val row = NotificationFormatter.row(context, Legacy.notification(item))
                    .copy(avatarUrl = DiscourseConfig.absoluteUrl(item.actorAvatar))
                row to NotificationMeta.of(item, following[item.id] == true)
            },
            nextBefore = list.nextBefore,
        )
    }

    /** The next page of the shared list, appended where the badge and the "all" view read it. */
    suspend fun loadMoreNotifications() {
        val before = _state.value.notificationsNextBefore ?: return
        val page = fetchNotificationPage(null, before)
        val known = _state.value.notifications.map { it.id }.toSet()
        val fresh = page.rows.filter { it.first.id !in known }
        _state.value = _state.value.copy(
            notifications = _state.value.notifications + fresh.map { it.first },
            notificationMeta = _state.value.notificationMeta + fresh.associate { it.first.id to it.second },
            notificationsNextBefore = page.nextBefore,
        ).let { it.copy(unreadNotifications = countUnread(it.notifications)) }
    }

    /**
     * Puts a read note back to unread, for a reader who wants it to keep
     * nagging. Optimistic like reading it; a failure restores the row and is
     * rethrown so the screen can say so — this one the user asked for.
     */
    suspend fun markNotificationUnread(id: Int) {
        val row = _state.value.notifications.firstOrNull { it.id == id }
        if (row != null && row.read) {
            _state.value = _state.value.copy(
                notifications = _state.value.notifications.map { if (it.id == id) it.copy(read = false) else it },
            ).let { it.copy(unreadNotifications = countUnread(it.notifications)) }
        }
        try {
            client.api.sendRaw("POST", "api/v1/notifications/unread", buildJsonObject { put("id", id) })
        } catch (error: Throwable) {
            if (row != null) {
                _state.value = _state.value.copy(
                    notifications = _state.value.notifications.map { if (it.id == id) row else it },
                ).let { it.copy(unreadNotifications = countUnread(it.notifications)) }
            }
            throw error
        }
    }

    /** After a follow back, every note from that person should stop offering one. */
    fun setFollowingActor(actor: String, following: Boolean) {
        val meta = _state.value.notificationMeta
        if (meta.values.none { it.actor.equals(actor, ignoreCase = true) }) return
        _state.value = _state.value.copy(
            notificationMeta = meta.mapValues { (_, m) ->
                if (m.actor.equals(actor, ignoreCase = true)) m.copy(followingActor = following) else m
            },
        )
    }

    /**
     * One notification, read because the user opened it.
     *
     * Counted off the rows like [unreadNotifications] itself, so the segment
     * badge, the tab badge and the list cannot drift apart.
     */
    suspend fun markNotificationRead(id: Int) {
        val previous = _state.value
        val row = previous.notifications.firstOrNull { it.id == id }
        // A filtered list reaches further back than the 50 the badge counts,
        // so a row opened there may not be here; it still has to be marked.
        if (row == null) {
            runCatchingCancellable { client.markNotificationsRead(id) }
            return
        }
        if (row.read) return
        _state.value = previous.copy(
            notifications = previous.notifications.map { if (it.id == id) it.copy(read = true) else it },
        ).let { it.copy(unreadNotifications = countUnread(it.notifications)) }
        runCatchingCancellable { client.markNotificationsRead(id) }.onFailure {
            _state.value = _state.value.copy(
                notifications = previous.notifications,
                unreadNotifications = previous.unreadNotifications,
            )
        }
    }

    /** The explicit "mark all read" action in the inbox header. */
    suspend fun markNotificationsRead() {
        val previous = _state.value
        if (previous.unreadNotifications == 0) return
        _state.value = previous.copy(
            unreadNotifications = 0,
            notifications = previous.notifications.map { it.copy(read = true) },
        )
        runCatchingCancellable { client.markNotificationsRead() }.onFailure {
            // Rolled back rather than toasted: opening the inbox is not an
            // action the user asked to succeed, but a badge that clears itself
            // and then silently comes back is worse than one that never moved.
            _state.value = _state.value.copy(
                unreadNotifications = previous.unreadNotifications,
                notifications = previous.notifications,
            )
        }
    }

    fun markConversationRead(id: Int) {
        val updated = _state.value.conversations.map { if (it.id == id) it.copy(unread = false) else it }
        _state.value = _state.value.copy(
            conversations = updated,
            unreadPrivateMessages = updated.count { it.unread },
        )
    }

    /**
     * The header's "mark all read", on the messages tab.
     *
     * A conversation is a topic and its unread flag is `last_read_post_number <
     * highest_post_number`, so the server-side move is the same bulk dismissal
     * the web client uses. Rolled back on failure for the same reason as
     * [markNotificationsRead].
     */
    suspend fun markAllConversationsRead() {
        val previous = _state.value
        val unread = previous.conversations.filter { it.unread }
        if (unread.isEmpty()) return
        _state.value = previous.copy(
            conversations = previous.conversations.map { it.copy(unread = false) },
            unreadPrivateMessages = 0,
        )
        runCatchingCancellable { client.dismissTopicPosts(unread.map { it.id }) }.onFailure {
            _state.value = _state.value.copy(
                conversations = previous.conversations,
                unreadPrivateMessages = previous.unreadPrivateMessages,
            )
        }
    }

    /**
     * The same, on the chat tab.
     *
     * Chat has no bulk endpoint: a channel is marked read by naming the message
     * the reader got to, so this is one call per channel. A channel whose last
     * message we do not know is left alone rather than guessed at.
     */
    suspend fun markAllChatRead() {
        val targets = _state.value.channels.filter { it.unreadCount > 0 && it.lastMessageId != null }
        targets.forEach { markChatChannelRead(it.id, it.lastMessageId!!) }
    }

    suspend fun markChatChannelRead(channelId: Int, messageId: Int) {
        // A quiet node room's grey dot is its unread; it goes with the count.
        val updated = _state.value.channels.map { if (it.id == channelId) it.copy(unreadCount = 0, quietNew = false) else it }
        _state.value = _state.value.copy(channels = updated, unreadChat = updated.sumOf { it.unreadCount })
        runCatchingCancellable { client.markChatChannelRead(channelId, messageId) }
    }

    /**
     * Messages and chat are excluded because the two other counts already carry
     * them — Discourse's own `unread_notifications` leaves out the same
     * high-priority kinds for the same reason, and counting every row would
     * show each private message twice.
     */
    private fun countUnread(rows: List<InboxNotification>): Int = rows.count {
        !it.read && NotificationFormatter.kind(it.type) != NotificationFormatter.Kind.Message
    }

    /** `null` shows the personal inbox; a group name fetches that group's PMs. */
    suspend fun selectGroup(group: String?) {
        val username = session.username
        if (group == null || username == null) {
            _state.value = _state.value.copy(selectedGroup = null, groupConversations = emptyList())
            return
        }
        // A group arriving from a notification may not be in the fetched list
        // yet; surface it as a chip so the filter reads as selected.
        val groups = if (group in _state.value.messageGroups) {
            _state.value.messageGroups
        } else {
            _state.value.messageGroups + group
        }
        _state.value = _state.value.copy(selectedGroup = group, messageGroups = groups, isLoadingGroup = true)
        val result = runCatchingCancellable { conversations(client.groupPrivateMessages(username, group), username) }
            .getOrDefault(emptyList())
        // Guard against a slow response landing after the user switched away.
        if (_state.value.selectedGroup == group) {
            _state.value = _state.value.copy(groupConversations = result, isLoadingGroup = false)
        }
    }

    fun clear() {
        loaded = false
        _state.value = MessageCenterState(needsLogin = true)
    }

    override suspend fun resetForSignOut() {
        badgeSubscription?.cancel()
        badgeSubscription = null
        chatSubscription?.cancel()
        chatSubscription = null
        watchedChatChannels = emptySet()
        chatRefresh?.cancel()
        clear()
    }

    private companion object {
        /** Long enough to swallow a burst, short enough to feel immediate. */
        const val CHAT_REFRESH_DEBOUNCE_MILLIS = 500L
    }

    /**
     * The counterpart is whoever on the thread isn't the current user, avatar
     * resolved from the top-level `users`; unread is last-read trailing the
     * highest post.
     */
    private fun conversations(response: PrivateMessagesResponse, me: String): List<PrivateMessageSummary> {
        val usersById = response.users.orEmpty().associateBy { it.id }
        return response.topicList.topics.map { topic ->
            val participantIds = topic.participants.orEmpty().mapNotNull { it.userId }
            val counterpartId = participantIds.firstOrNull { usersById[it]?.username != me }
                ?: participantIds.firstOrNull()
            val counterpart = counterpartId?.let { usersById[it] }
            val name = counterpart?.name?.takeIf { it.isNotEmpty() } ?: counterpart?.username ?: context.getString(R.string.inbox_messages)
            PrivateMessageSummary(
                id = topic.id,
                title = topic.fancyTitle ?: topic.title ?: name,
                excerpt = DiscourseFormat.plainText(topic.excerpt),
                time = DiscourseFormat.relative(topic.lastPostedAt ?: topic.bumpedAt),
                unread = (topic.lastReadPostNumber ?: 0) < (topic.highestPostNumber ?: 0),
                counterpartName = name,
                avatarUrl = DiscourseConfig.avatarUrl(counterpart?.avatarTemplate),
                letter = name.take(1).uppercase(),
            )
        }
    }

    private fun channels(response: ChatChannelsResponse): List<ChatChannelSummary> {
        val tracking = response.tracking
        return response.allChannels.map { channel ->
            val title = channel.title ?: channel.unicodeTitle
                ?: channel.chatable?.users?.firstOrNull()?.username
                ?: channel.chatable?.name
                ?: context.getString(R.string.chat_channel)
            val membershipUnread = channel.currentUserMembership?.unreadCount ?: 0
            val trackedUnread = tracking?.state(channel.id)?.totalUnreadCount ?: 0
            val room = channel.node
            ChatChannelSummary(
                id = channel.id,
                title = title,
                letter = title.take(1).uppercase(),
                avatarUrl = if (room != null) {
                    DiscourseConfig.absoluteUrl(room.logoUrl)
                } else {
                    DiscourseConfig.avatarUrl(channel.chatable?.users?.firstOrNull()?.avatarTemplate)
                },
                lastMessage = channel.lastMessage?.excerpt?.let { DiscourseFormat.plainText(it) }
                    ?: channel.lastMessage?.message.orEmpty(),
                time = DiscourseFormat.relative(channel.lastMessage?.createdAt),
                unreadCount = maxOf(membershipUnread, trackedUnread),
                isDirectMessage = channel.isDirectMessage,
                lastMessageId = channel.lastMessage?.id,
                lastReadMessageId = channel.currentUserMembership?.lastReadMessageId,
                lastActivityAt = channel.lastMessage?.createdAt,
                memberUsernames = channel.chatable?.users.orEmpty().map { it.username }.filter { it.isNotEmpty() },
                nodeSlug = room?.slug,
                nodeColorHex = room?.color,
                quietNew = room != null && room.quiet && room.hasNew,
                mentionsOnly = room != null && room.quiet,
                lastSender = channel.lastMessage?.user
                    ?.takeIf { room != null || channel.chatable?.users.orEmpty().size > 1 }
                    ?.let { user -> user.name?.takeIf { it.isNotBlank() } ?: user.username }
                    .orEmpty(),
                nodeLevel = room?.level,
            )
        }
            // The response hands back every direct message first and every
            // group after, whatever has happened in them — which buries an
            // active group under conversations that ended weeks ago. Sorted by
            // what actually happened last instead. ISO-8601 in UTC sorts
            // chronologically as text, so no parsing is needed to do it.
            .sortedWith(
                compareByDescending<ChatChannelSummary> { it.lastActivityAt.orEmpty() }
                    .thenBy { it.title },
            )
    }
}

private const val NOTIFICATIONS_SNAPSHOT = "inbox-notifications"
private const val CHANNELS_SNAPSHOT = "inbox-channels"
