package com.nodeloc.app.core.network

import com.nodeloc.app.core.model.VoteDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The mappers against answers captured from a real 2.0 server (seed data on a
 * local instance). If the server's shapes move, these are what notice.
 */
class LegacyMappingTest {

    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("fixtures/api/$name.json")) { "missing fixture $name" }.readText()

    private inline fun <reified T> decode(name: String): T = NodelocApi.json.decodeFromString(fixture(name))

    @Test
    fun `topic list rows keep the old meaning`() {
        val list = decode<ApiTopicList>("topics")
        assertNotNull("the first page carries a cursor", list.nextCursor)
        val source = list.topics.first { it.author == "alice" || it.author != null }
        val row = Legacy.topicListItem(source, nodeId = 8)
        assertEquals(source.id, row.id)
        assertEquals(8, row.categoryId)
        assertEquals((source.replyCount ?: 0) + 1, row.postsCount)
        assertEquals(source.voteScore, row.opVoteScore)
        assertEquals(source.tags, row.tags.orEmpty().map { it.name })

        val users = Legacy.topicUsers(list.topics)
        val author = users.first { it.id == row.posters!!.single().userId }
        assertEquals(source.author, author.username)
    }

    @Test
    fun `unread is rebuilt from the reader's mark`() {
        val read = ApiTopicSummary(id = 1, replyCount = 9, lastReadPostNumber = 4, unreadCount = 6)
        val row = Legacy.topicListItem(read, null)
        assertEquals(4, row.lastReadPostNumber)
        assertEquals(10, row.highestPostNumber)

        val never = Legacy.topicListItem(ApiTopicSummary(id = 2, replyCount = 3), null)
        assertNull(never.lastReadPostNumber)
        assertEquals(4, never.highestPostNumber)
    }

    @Test
    fun `a topic page becomes a post stream without action rows`() {
        val page = decode<ApiTopicPage>("topic_1")
        assertTrue("fixture has a small action post", page.posts.any { it.kind == "action" })
        val topic = Legacy.topicResponse(page, nodeId = 22, viewer = Legacy.Viewer(id = 3, canModerate = false))
        assertEquals(page.topic.id, topic.id)
        assertEquals(22, topic.categoryId)
        assertTrue(topic.postStream.posts.none { it.cooked.isNullOrEmpty() })
        val first = topic.postStream.posts.first()
        assertEquals(1, first.postNumber)
        assertEquals(page.posts.first().upvotes, first.likeCount)
        // Alice voted the first post up in the seed.
        assertEquals(VoteDirection.Up.wire, first.voteDirection)
        assertTrue(first.likedByMe)
        val mine = topic.postStream.posts.first { it.username == "alice" }
        assertTrue(mine.yours)
        assertTrue(mine.canEdit)
        assertFalse(first.canEdit)
    }

    @Test
    fun `the thread's pre-order list becomes a tree`() {
        val thread = decode<ApiThreadPage>("thread_2")
        val roots = Legacy.tree(thread.posts, Legacy.Viewer(null, false))
        assertEquals(listOf(2, 3, 5), roots.map { it.postNumber })
        assertEquals(listOf(4), roots.first().children.orEmpty().map { it.postNumber })
        assertEquals(1, roots.first().directReplyCount)
    }

    @Test
    fun `polls keep their names and option ids`() {
        val polls = decode<ApiPollList>("polls_59").polls
        val poll = Legacy.poll(polls.single())
        assertEquals("poll", poll.pollName)
        assertTrue(poll.isMultiple)
        assertEquals(listOf("1", "2", "3"), poll.options.orEmpty().map { it.id })
        assertTrue(Legacy.pollVotes(polls).isEmpty())
    }

    @Test
    fun `newer poll fields reach the reader and older ones still work`() {
        val newer = NodelocApi.json.decodeFromString(
            ApiPoll.serializer(),
            """{"id":7,"name":"poll","type":"regular","closed":true,"closes_at":"2026-12-10T00:00:00Z","closed_at":"2026-12-08T00:00:00Z","public_voters":true,"allow_change_vote":false,"can_close":true}""",
        )
        val poll = Legacy.poll(newer)
        assertEquals("2026-12-10T00:00:00Z", poll.close)
        assertEquals("2026-12-08T00:00:00Z", poll.closedAt)
        assertEquals(true, poll.isPublic)
        assertTrue(poll.votesAreFinal)
        assertEquals(true, poll.canClose)

        val older = Legacy.poll(NodelocApi.json.decodeFromString(ApiPoll.serializer(), """{"id":7,"name":"poll","type":"regular"}"""))
        assertFalse(older.votesAreFinal)
        assertEquals(null, older.canClose)
    }

    @Test
    fun `poll result visibility reads either field, the newer one first`() {
        fun results(json: String) =
            Legacy.poll(NodelocApi.json.decodeFromString(ApiPoll.serializer(), """{"id":7,"name":"poll",$json}""")).results

        assertEquals("on_close", results(""""results_visibility":"after_close""""))
        assertEquals("on_vote", results(""""results_visibility":"after_vote""""))
        assertEquals("staff_only", results(""""results_visibility":"staff_only""""))
        assertEquals("always", results(""""results_visibility":"always""""))
        assertEquals("on_close", results(""""results":"on_close""""))
        assertEquals("staff_only", results(""""results":"always","results_visibility":"staff_only""""))
        assertEquals("on_close", results(""""results":"on_close","results_visibility":"""""))
        assertEquals(null, results(""""type":"regular""""))
    }

    @Test
    fun `voters fall back to bare names from an older server`() {
        val older = NodelocApi.json.decodeFromString(ApiPollVoters.serializer(), """{"voters":{"3":["alice"]}}""")
        assertEquals(listOf(ApiPollVoter("alice")), older.byOption["3"])
        val newer = NodelocApi.json.decodeFromString(
            ApiPollVoters.serializer(),
            """{"voters":{"3":["alice"]},"users":{"3":[{"username":"alice","avatar_url":"/a.png"}]}}""",
        )
        assertEquals("/a.png", newer.byOption["3"]?.single()?.avatarUrl)
    }

    @Test
    fun `notifications land on the types the inbox branches on`() {
        val list = decode<ApiNotificationList>("notifications")
        val mapped = list.notifications.map(Legacy::notification)
        val message = mapped.first { it.notificationType == NotificationTypes.CHAT_MESSAGE }
        assertNotNull("a message notification opens its conversation", message.data?.chatChannelId)
        assertEquals("bob", message.data?.username)
        val vote = list.notifications.indexOfFirst { it.kind == "vote" }
        assertTrue(mapped[vote].notificationType in setOf(NotificationTypes.LIKED, NotificationTypes.LIKED_CONSOLIDATED))
        assertNotNull(mapped[vote].topicId)
        val system = mapped[list.notifications.indexOfFirst { it.kind == "system" }]
        assertEquals(0, system.notificationType)
        assertNotNull("a system notice shows its own title", system.data?.topicTitle)
    }

    @Test
    fun `chat overview splits into channels and conversations`() {
        val overview = decode<ApiChatOverview>("chat")
        val channels = overview.channels.map(Legacy::channel)
        assertTrue(channels.none { it.isDirectMessage })
        val direct = Legacy.direct(overview.directs.single())
        assertTrue(direct.isDirectMessage)
        assertEquals("bob", direct.chatable?.users?.single()?.username)
        assertEquals(overview.directs.single().unreadCount, direct.currentUserMembership?.unreadCount)
    }

    @Test
    fun `chat pages come out oldest first`() {
        val page = decode<ApiChatPage>("channel_1_messages")
        val mapped = Legacy.chatPage(page, 1)
        assertEquals(mapped.messages.map { it.id }.sorted(), mapped.messages.map { it.id })
        assertTrue(mapped.messages.all { it.chatChannelId == 1 && it.user != null })
        assertEquals(page.nextBefore != null, mapped.meta?.canLoadMorePast)
    }

    @Test
    fun `profiles carry stats and role`() {
        val profile = Legacy.profile(decode("user_bob"))
        assertEquals("bob", profile.user.username)
        assertEquals(10, profile.user.postCount)
        assertEquals(32, profile.user.likesReceived)
        assertEquals(false, profile.user.admin)
    }

    @Test
    fun `nodes keep ids, slugs and parents`() {
        val nodes = decode<ApiNodeList>("nodes").nodes
        val vps = nodes.first { it.slug == "vps" }
        val category = Legacy.category(vps)
        assertEquals(vps.id, category.id)
        assertEquals(vps.parentId, category.parentCategoryId)
        assertEquals("/n/vps", category.url)
    }

    @Test
    fun `report reasons round-trip through the old action type ids`() {
        val types = Legacy.reportTypes()
        types.forEach { assertEquals(it.nameKey, Legacy.reportReasonFor(it.id)) }
        assertTrue(types.all { it.isFlag && "Post" in it.appliesTo })
    }

    @Test
    fun `synthetic user ids are stable and never collide with small real ids`() {
        assertEquals(Legacy.syntheticUserId("Alice"), Legacy.syntheticUserId("alice"))
        assertTrue(Legacy.syntheticUserId("alice") > 1_000_000)
        assertEquals(0, Legacy.syntheticUserId(null))
    }

    @Test
    fun `list rows can be voted on through their first post`() {
        val list = decode<ApiTopicList>("topics")
        val source = list.topics.first { it.firstPostId != null }
        val row = Legacy.topicListItem(source, null)
        assertEquals(source.firstPostId, row.opPostId)
        assertEquals(Legacy.direction(source.viewerVote ?: 0), row.opVoteDirection)
        assertTrue(row.opCanVoteDown)
    }

    @Test
    fun `profiles carry the social counts`() {
        val envelope = decode<ApiUserEnvelope>("user_bob")
        assertEquals(true, envelope.user.canMessage)
        val profile = Legacy.profile(envelope)
        assertEquals(envelope.user.followerCount, profile.user.totalFollowers)
        assertEquals(envelope.user.followingCount, profile.user.totalFollowing)
        assertEquals(envelope.user.viewerFollowing, profile.user.isFollowed)
    }

    @Test
    fun `my nodes decode joined, favourites and muted`() {
        val mine = decode<ApiMyNodes>("me_nodes")
        assertTrue(mine.joined.isNotEmpty())
        assertTrue(mine.joined.all { it.slug.isNotEmpty() && it.notificationLevel != null })
    }

    @Test
    fun chatPicturesMoveFromHtmlToUploads() {
        val (html, images) = Legacy.chatImages(
            "<p>看这个 <img class=\"emoji em-img\" src=\"/emoji/smile.png\" alt=\":smile:\"></p>" +
                "<p><img src=\"/uploads/original/ad/ad39.png\" alt=\"\"></p>",
        )
        assertEquals(1, images.size)
        assertEquals("/uploads/original/ad/ad39.png", images[0].url)
        assertEquals("png", images[0].fileExtension)
        assertTrue("emoji stays inline", html.contains("emoji"))
        assertFalse(html.contains("ad39"))
        assertFalse("no empty paragraph left", html.contains("<p></p>"))

        val plain = "<p>只有文字</p>"
        assertEquals(plain to emptyList<Any>(), Legacy.chatImages(plain))
    }

    @Test
    fun chatVideosBecomeStreamTilesOnceReady() {
        val ready = "a".repeat(40)
        val pending = "b".repeat(40)
        val html = "<p>片段</p><div class=\"video-embed\" data-provider=\"upload\" data-video-id=\"$ready\"></div>" +
            "<div class=\"video-embed\" data-provider=\"upload\" data-video-id=\"$pending\"></div>"
        val (cooked, uploads) = Legacy.chatImages(
            html,
            mapOf(
                ready to ApiVideo(sha1 = ready, status = "ready", hlsUrl = "/uploads/videos/$ready/master.m3u8", width = 720, height = 1280),
                pending to ApiVideo(sha1 = pending, status = "processing"),
            ),
        )
        assertEquals(1, uploads.size)
        assertEquals("/uploads/videos/$ready/master.m3u8", uploads[0].url)
        assertEquals("m3u8", uploads[0].fileExtension)
        assertEquals(720, uploads[0].width)
        assertFalse(cooked.contains(ready))
        assertTrue("a video still transcoding stays as markup", cooked.contains(pending))
    }

    @Test
    fun chatVideoFilesBecomeTiles() {
        val (cooked, uploads) = Legacy.chatImages(
            "<p><video class=\"file-video\" src=\"/uploads/files/27/27bb.mp4\" controls preload=\"metadata\" playsinline></video></p>" +
                "<p><img src=\"/uploads/files/7c/7cab.mov\" alt=\"\"></p>",
        )
        assertEquals(listOf("/uploads/files/27/27bb.mp4", "/uploads/files/7c/7cab.mov"), uploads.map { it.url })
        assertEquals(listOf("mp4", "mov"), uploads.map { it.fileExtension })
        assertEquals("", cooked)
    }

    @Test
    fun `card media fills the card with its own sizes and the playable upload`() {
        val json = """
            {"id": 9, "title": "t", "card_media": {
              "images": [
                {"url": "https://www.nodeloc.com/c/1.jpg", "original_url": "https://www.nodeloc.com/o/1.jpg", "w": 1600, "h": 900},
                {"url": "https://www.nodeloc.com/c/2.jpg"}
              ],
              "video": {"provider": "upload", "url": "https://v.nodeloc.com/a.m3u8", "poster": "https://v.nodeloc.com/a.jpg", "w": 720, "h": 1280}
            }}
        """.trimIndent()
        val row = Legacy.topicListItem(NodelocApi.json.decodeFromString<ApiTopicSummary>(json), null)
        val cards = requireNotNull(row.cardImages)
        assertEquals(2, cards.size)
        assertEquals(1600, cards[0].width)
        assertEquals("https://www.nodeloc.com/o/1.jpg", cards[0].fullUrl)
        assertEquals("https://v.nodeloc.com/a.m3u8", row.topicVideoUrl)
    }

    @Test
    fun `a repost row carries the topic it quotes, clip and pictures included`() {
        val json = """
            {"id": 31, "title": "看看这个", "card_media": null, "repost": {
              "id": 12, "state": "ok", "title": "原帖的标题", "node_slug": "ai", "node_name": "AI", "author": "alice",
              "created_at": "2026-12-21T10:00:00+08:00", "image_url": "https://www.nodeloc.com/c/1.jpg",
              "card_media": {
                "images": [{"url": "https://www.nodeloc.com/c/1.jpg", "original_url": "https://www.nodeloc.com/o/1.jpg", "w": 1280, "h": 720}],
                "video": {"provider": "upload", "id": "30c7", "url": "https://v.nodeloc.com/30c7/master.m3u8", "poster": "https://v.nodeloc.com/30c7.jpg", "w": 1280, "h": 720}
              },
              "excerpt": "原帖正文的开头", "vote_score": 3, "reply_count": 5
            }}
        """.trimIndent()
        val row = Legacy.topicListItem(NodelocApi.json.decodeFromString<ApiTopicSummary>(json), null)
        val origin = requireNotNull(row.repost)
        assertTrue(origin.available)
        assertEquals(12, origin.id)
        assertEquals("原帖的标题", origin.title)
        assertEquals("ai", origin.nodeSlug)
        assertEquals("alice", origin.author)
        assertEquals("原帖正文的开头", origin.excerpt)
        assertEquals("https://v.nodeloc.com/30c7/master.m3u8", origin.videoUrl)
        assertEquals(1280, requireNotNull(origin.cardImages).single().width)
        assertEquals(3, origin.voteScore)
        assertEquals(5, origin.replyCount)
        // The row's own media stays its own; the mapper for the screen decides what is drawn.
        assertNull(row.topicVideoUrl)
        // An ordinary row has none.
        assertNull(Legacy.topicListItem(NodelocApi.json.decodeFromString<ApiTopicSummary>("""{"id": 32, "repost": null}"""), null).repost)
    }

    @Test
    fun `a quoted clip that only has a poster shows the poster, and an older card its one picture`() {
        val poster = Legacy.repost(
            NodelocApi.json.decodeFromString<ApiRepost>(
                """{"id": 1, "state": "ok", "title": "t", "card_media": {"video": {"provider": "upload", "poster": "https://v/p.jpg", "w": 720, "h": 1280}}}""",
            ),
        )
        assertNull("still transcoding: nothing to play", poster.videoUrl)
        assertEquals("https://v/p.jpg", requireNotNull(poster.cardImages).single().url)
        val old = Legacy.repost(
            NodelocApi.json.decodeFromString<ApiRepost>("""{"id": 2, "state": "ok", "title": "t", "image_url": "https://s/thumb.jpg"}"""),
        )
        assertEquals("https://s/thumb.jpg", requireNotNull(old.cardImages).single().url)
    }

    @Test
    fun `an original the reader may not see keeps its id and the reason and nothing else`() {
        fun map(json: String) = Legacy.repost(NodelocApi.json.decodeFromString<ApiRepost>(json))
        for (state in listOf("private", "deleted", "removed")) {
            val gone = map("""{"id": 12, "state": "$state", "unavailable": true, "vote_score": 0, "reply_count": 0}""")
            assertFalse(gone.available)
            assertEquals(state, gone.state)
            assertNull(gone.title)
        }
        // Even if a title came along, it is not carried.
        val leaky = map("""{"id": 12, "state": "private", "unavailable": true, "title": "秘密", "author": "bob", "node_slug": "secret"}""")
        assertNull(leaky.title)
        assertNull(leaky.author)
        assertNull(leaky.nodeSlug)
        // A state from a newer server is drawn as gone, not as a card with holes in it.
        val unknown = map("""{"id": 12, "state": "archived", "title": "t"}""")
        assertFalse(unknown.available)
        assertEquals("deleted", unknown.state)
        assertNull(unknown.title)
    }

    @Test
    fun `a gated original keeps its title and byline and shows no media or text`() {
        val gated = Legacy.repost(
            NodelocApi.json.decodeFromString<ApiRepost>(
                """
                {"id": 12, "state": "gated", "title": "有门槛的帖子", "node_slug": "vip", "author": "carol",
                 "image_url": "https://s/x.jpg", "excerpt": "不该露出来", "card_media": {"images": [{"url": "https://s/x.jpg"}]},
                 "vote_score": 9, "reply_count": 2}
                """.trimIndent(),
            ),
        )
        assertTrue(gated.available)
        assertEquals("gated", gated.state)
        assertEquals("有门槛的帖子", gated.title)
        assertEquals("carol", gated.author)
        assertNull(gated.cardImages)
        assertNull(gated.videoUrl)
        assertNull(gated.excerpt)
    }

    @Test
    fun `a repost's topic page carries the topic it quotes`() {
        val page = NodelocApi.json.decodeFromString(ApiTopicPage.serializer(), """
            {"topic": {"id": 31, "title": "看看这个", "node_slug": "brasil",
                       "repost": {"id": 12, "state": "ok", "title": "原帖的标题", "node_slug": "ai", "author": "alice",
                                  "card_media": {"video": {"provider": "upload", "url": "https://v/a.m3u8"}}, "vote_score": 1, "reply_count": 0}},
             "posts": [{"id": 900, "post_number": 1, "author": "bob", "html": ""}]}
        """.trimIndent())
        val topic = Legacy.topicResponse(page, nodeId = null, viewer = Legacy.Viewer(null, false))
        assertEquals(12, topic.repost?.id)
        assertEquals("https://v/a.m3u8", topic.repost?.videoUrl)
        val plain = NodelocApi.json.decodeFromString(ApiTopicPage.serializer(), """{"topic": {"id": 12, "title": "原帖的标题"}, "posts": []}""")
        assertNull(Legacy.topicResponse(plain, nodeId = null, viewer = Legacy.Viewer(null, false)).repost)
    }

    @Test
    fun `a topic page says whether this reader may reply`() {
        fun page(permissions: String) = NodelocApi.json.decodeFromString(
            ApiTopicPage.serializer(),
            """{"topic": {"id": 5, "title": "t"}, "posts": []$permissions}""",
        )
        val viewer = Legacy.Viewer(null, false)
        assertEquals(true, Legacy.topicResponse(page(""", "permissions": {"reply": true}"""), null, viewer).canReply)
        // A node that only lets members reply, read by someone outside it.
        assertEquals(false, Legacy.topicResponse(page(""", "permissions": {"reply": false}"""), null, viewer).canReply)
    }

    @Test
    fun `a chat picture leaves no text behind and a caption stays`() {
        val (bare, pictures) = Legacy.chatImages("""<p><a class="lightbox" href="https://s/a.png"><img src="https://s/a.png" width="40" height="30"></a></p>""")
        assertEquals("", bare)
        assertEquals(listOf("https://s/a.png"), pictures.map { it.url })
        val (caption, _) = Legacy.chatImages("""<p>看这个</p><p><img src="https://s/b.png"></p>""")
        assertEquals("<p>看这个</p>", caption)
    }

    @Test
    fun `a youtube card shows its poster cropped to 16 by 9 and plays nothing`() {
        val json = """
            {"id": 10, "title": "t", "card_media": {"video": {"provider": "youtube", "url": "https://youtu.be/x", "poster": "https://i.ytimg.com/x.jpg"}}}
        """.trimIndent()
        val row = Legacy.topicListItem(NodelocApi.json.decodeFromString<ApiTopicSummary>(json), null)
        assertNull(row.topicVideoUrl)
        val poster = requireNotNull(row.cardImages).single()
        assertEquals("https://i.ytimg.com/x.jpg", poster.url)
        assertEquals(1600, poster.width)
        assertEquals(900, poster.height)
    }
    @Test
    fun `a list row's special post is carried through, an unknown kind is dropped`() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; namingStrategy = kotlinx.serialization.json.JsonNamingStrategy.SnakeCase }
        fun row(special: String) = json.decodeFromString(ApiTopicSummary.serializer(), """{"id":1,"title":"t","special":$special}""")

        val poll = Legacy.topicListItem(row("""{"kind":"poll","voters":1204,"multiple":false,"leading":{"option":"本地优先","percent":46}}"""), null).special
        assertNotNull(poll)
        assertEquals("poll", poll!!.kind)
        assertEquals("本地优先", poll.leadingOption)
        assertEquals(46, poll.leadingPercent)
        assertFalse(poll.ended)

        val sold = Legacy.topicListItem(row("""{"kind":"trade","trade_kind":"sell","price_cents":128000,"status":"sold"}"""), null).special!!
        assertTrue(sold.sold)
        assertTrue(sold.ended)
        assertTrue(sold.selling)

        val envelope = Legacy.topicListItem(row("""{"kind":"red_envelope","total":500,"count":50,"claimed":32,"condition":"reply"}"""), null).special!!
        assertTrue(envelope.needsReply)

        assertNull(Legacy.topicListItem(row("""{"kind":"auction"}"""), null).special)
        assertNull(Legacy.topicListItem(json.decodeFromString(ApiTopicSummary.serializer(), """{"id":2,"title":"t"}"""), null).special)
    }

    @Test
    fun `a translated topic keeps the original as its body and the translation beside it`() {
        val page = NodelocApi.json.decodeFromString(ApiTopicPage.serializer(), """
            {"topic":{"id":7,"title":"Pretty awkward!","title_translated":true,"original_title":"很尴尬的事！"},
             "posts":[
               {"id":1,"post_number":1,"html":"<p>The day before</p>","original_html":"<p>前天</p>",
                "translated":true,"source_locale":"zh-CN","source_name":"简体中文"},
               {"id":2,"post_number":2,"html":"<p>It is fine</p>","source_locale":"en","source_name":"English"}
             ]}
        """.trimIndent())
        val topic = Legacy.topicResponse(page, nodeId = null, viewer = Legacy.Viewer(null, false))
        assertEquals("很尴尬的事！", topic.title)
        assertEquals("Pretty awkward!", topic.fancyTitle)
        assertEquals(true, topic.fancyTitleLocalized)
        val (first, second) = topic.postStream.posts
        assertEquals("<p>前天</p>", first.cooked)
        assertEquals("<p>The day before</p>", first.translatedCooked)
        assertEquals("简体中文", first.sourceName)
        // Already in the reader's language: no translation, the language still named.
        assertEquals("<p>It is fine</p>", second.cooked)
        assertNull(second.translatedCooked)
        assertEquals("en", second.sourceLocale)
    }

    @Test
    fun `a post's nickname becomes its name, and an empty or missing one none`() {
        val page = NodelocApi.json.decodeFromString(ApiTopicPage.serializer(), """
            {"topic":{"id":7,"title":"t"},
             "posts":[
               {"id":1,"post_number":1,"author":"boss","author_name":"站长老张","html":"<p>a</p>"},
               {"id":2,"post_number":2,"author":"bob","author_name":"","html":"<p>b</p>"},
               {"id":3,"post_number":3,"author":"carol","html":"<p>c</p>"}
             ]}
        """.trimIndent())
        val (boss, bob, carol) = Legacy.topicResponse(page, nodeId = null, viewer = Legacy.Viewer(null, false)).postStream.posts
        assertEquals("站长老张", boss.name)
        assertNull(bob.name)
        // An older server sends no author_name at all.
        assertNull(carol.name)
    }

    @Test
    fun `a node room rides with the channels, counting only mentions while quiet`() {
        val overview = NodelocApi.json.decodeFromString(ApiChatOverview.serializer(), """
            {"channels":[],"groups":[],"directs":[],"directs_next":null,"unread_count":7,
             "nodes":[
               {"id":41,"slug":"dev","name":"开发","color":"3b82f6","logo_url":null,"member_count":120,"private":false,
                "mode":"on","level":"quiet","member":true,"manager":false,"owner":false,
                "has_new":true,"unread_count":0,"mention_count":2,
                "excerpt":"hello","last_sender":"bob","last_message_at":"2026-12-20T08:00:00Z"},
               {"id":42,"slug":"vip","name":"VIP","color":"111111","logo_url":"/uploads/logo.png","member_count":9,"private":true,
                "mode":"managers","level":"notify","member":true,"manager":true,"owner":true,
                "deny":"new_member","deny_until":"2026-12-20T08:10:00Z",
                "has_new":true,"unread_count":5,"mention_count":1,"excerpt":""}
             ]}
        """.trimIndent())
        val (quiet, loud) = overview.nodes.map(Legacy::nodeRoom)

        assertEquals(41, quiet.id)
        assertEquals("开发", quiet.title)
        assertFalse("a node room is a place, not a conversation between people", quiet.isDirectMessage)
        assertEquals("dev", quiet.node?.slug)
        assertTrue(quiet.node!!.quiet)
        assertTrue(quiet.node!!.hasNew)
        // Quiet: the badge counts what @s the reader and nothing else.
        assertEquals(2, quiet.currentUserMembership?.unreadCount)
        assertNull("no reason to keep a member from posting", quiet.node!!.deny)
        assertEquals("bob", quiet.lastMessage?.user?.username)

        assertFalse(loud.node!!.quiet)
        assertEquals(5, loud.currentUserMembership?.unreadCount)
        assertEquals("new_member", loud.node!!.deny)
        assertEquals("2026-12-20T08:10:00Z", loud.node!!.denyUntil)
        assertTrue(loud.node!!.private && loud.node!!.owner && loud.node!!.manager)
        assertEquals("/uploads/logo.png", loud.node!!.logoUrl)
    }

    @Test
    fun `a node says whether it has a group chat`() {
        val nodes = NodelocApi.json.decodeFromString(ApiNodeList.serializer(), """
            {"nodes":[{"id":1,"slug":"a","name":"A","chat_mode":"on"},
                      {"id":2,"slug":"b","name":"B","chat_mode":"off"},
                      {"id":3,"slug":"c","name":"C"}]}
        """.trimIndent()).nodes.map { Legacy.category(it) }
        assertEquals(listOf("on", "off", null), nodes.map { it.chatMode })
    }
}
