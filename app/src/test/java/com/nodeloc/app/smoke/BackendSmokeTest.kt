package com.nodeloc.app.smoke

import com.nodeloc.app.core.model.VoteDirection
import com.nodeloc.app.core.network.ApiInterestChoices
import com.nodeloc.app.core.network.ApiSuggestedNodes
import com.nodeloc.app.core.network.DiscourseAuth
import com.nodeloc.app.core.network.DiscourseClient
import com.nodeloc.app.core.network.DiscourseError
import com.nodeloc.app.core.network.InMemoryCookieStorage
import com.nodeloc.app.core.network.MessageBusClient
import com.nodeloc.app.core.network.NodelocApi
import com.nodeloc.app.core.network.PersistentCookieJar
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The app's data layer against a real 2.0 backend: what a user does in the first
 * minutes, through the same facade the screens call.
 *
 * Runs only when `NODELOC_SMOKE_URL` names a disposable instance seeded with the
 * demo data (`nodeloc seed`; user alice / nodeloc-demo-2026). It writes: a
 * reply, a vote, a bookmark, a DM. Never point it at a site people use.
 */
class BackendSmokeTest {

    private val base: String? = System.getenv("NODELOC_SMOKE_URL")?.trimEnd('/')
    private val log = StringBuilder()

    private fun step(name: String, detail: Any?) {
        val line = "[smoke] $name: $detail"
        log.appendLine(line)
        println(line)
    }

    @Test
    fun `sign in, read, write, chat and listen`() = runBlocking {
        assumeTrue("NODELOC_SMOKE_URL not set", !base.isNullOrEmpty())
        val auth = DiscourseAuth()
        val client = DiscourseClient("smoke", auth, PersistentCookieJar(InMemoryCookieStorage()), base!!)

        // Sign in as AuthService does: OkHttp sends no Sec-Fetch-Mode, so the
        // answer carries the bearer token.
        val login = client.api.sendRaw(
            "POST",
            "api/v1/auth/login",
            buildJsonObject {
                put("login", System.getenv("NODELOC_SMOKE_USER") ?: "alice")
                put("password", System.getenv("NODELOC_SMOKE_PASSWORD") ?: "nodeloc-demo-2026")
                put("device", "smoke test")
            },
        )
        val root = NodelocApi.json.parseToJsonElement(login).jsonObject
        val token = (root["token"] as? JsonPrimitive)?.contentOrNull
        assertNotNull("login answered without a token", token)
        auth.token = token
        auth.username = ((root["user"] as JsonObject)["username"] as JsonPrimitive).content
        // The token alone must be enough: no cookies from here on.
        client.cookieJar.clear()
        step("login", "bearer token (${token!!.length} chars), cookies dropped")

        val me = client.currentUser().currentUser
        step("me", "${me.username} id=${me.id} admin=${me.admin} energy=${me.gamificationScore} unread=${me.unreadNotifications}")
        assertEquals(auth.username, me.username)

        val site = client.site()
        step("site", "${site.categories?.size} nodes, ${site.postActionTypes.size} report reasons, providers=${site.authProviders?.map { "${it.name}->${it.providerUrl}" }}")
        assertTrue(site.categories.orEmpty().isNotEmpty())

        val feed = client.topics("latest")
        step("feed", "${feed.topicList.topics.size} topics, more=${feed.topicList.moreTopicsUrl != null}")
        assertTrue(feed.topicList.topics.isNotEmpty())
        val hot = client.topics("hot")
        step("hot", "${hot.topicList.topics.size} topics")

        val ownId = feed.users.orEmpty().firstOrNull { it.username == me.username }?.id
        val target = feed.topicList.topics.first {
            it.categoryId != null && it.pinned != true && it.posters?.firstOrNull()?.userId != ownId
        }
        val nodeTopics = client.nodeTopics("", target.categoryId!!)
        step("node feed", "${nodeTopics.topicList?.topics?.size} topics in node ${target.categoryId}")

        val topic = client.topic(target.id)
        step("topic", "#${topic.id} '${topic.title}' ${topic.postStream.posts.size} posts, node=${topic.categoryId}")
        assertTrue(topic.postStream.posts.isNotEmpty())
        val nested = client.nestedTopic(topic.id, sort = "old")
        step("thread", "${nested.roots?.size} root replies")

        val reply = client.reply(topic.id, "App 2.0 smoke reply ${System.currentTimeMillis()}")
        step("reply", "post ${reply.id} #${reply.postNumber}")
        assertNotNull(reply.id)

        val voteTarget = topic.postStream.posts.first { !it.yours }
        val vote = client.castVote(voteTarget.id, VoteDirection.Up)
        step("vote", "post ${voteTarget.id} score=${vote.voteScore} dir=${vote.voteDirection}")
        assertEquals("up", vote.voteDirection)

        val bookmark = client.bookmark(voteTarget.id)
        val saved = client.bookmarks(me.username).userBookmarkList.bookmarks
        step("bookmark", "added ${bookmark.id}; list has ${saved.size}")
        assertTrue(saved.any { it.postId == voteTarget.id })
        client.removeBookmark(bookmark.id!!)

        val notifications = client.notifications().notifications
        step("notifications", "${notifications.size} (types ${notifications.map { it.notificationType }.distinct()})")
        client.markNotificationsRead()

        // Listen before writing, so the DM's own event can be seen arriving.
        val bus = MessageBusClient(client)
        val connected = CountDownLatch(1)
        val heard = java.util.concurrent.atomic.AtomicReference(CountDownLatch(1))
        val subscription = bus.subscribe(listOf("/notification/${me.id}", "/chat/user-tracking-state/${me.id}")) {
            connected.countDown()
            heard.get().countDown()
        }
        // Connecting fires every channel once (anything may have changed while
        // away); only what arrives after that is the DM's own event.
        assertTrue("the event stream did not connect", connected.await(15, TimeUnit.SECONDS))
        Thread.sleep(500)
        heard.set(CountDownLatch(1))

        val dm = client.openDirectMessageChannel("bob").channel!!
        val sent = client.createChatMessage(dm.id, "App 2.0 smoke DM ${System.currentTimeMillis()}")
        val history = client.chatMessages(dm.id)
        step("dm", "conversation ${dm.id}, sent ${sent.messageId}, history ${history.messages.size}")
        assertTrue(history.messages.any { it.id == sent.messageId })

        val channels = client.chatChannels()
        step("chat", "${channels.publicChannels?.size} channels, ${channels.directMessageChannels?.size} conversations")

        val stream = heard.get().await(15, TimeUnit.SECONDS)
        subscription.cancel()
        step("stream", if (stream) "event received" else "no event within 15s")
        assertTrue("the event stream delivered nothing", stream)

        val search = client.search("小鸡")
        step("search", "${search.topics?.size} topics, ${search.posts?.size} posts, ${search.users?.size} users")

        val profile = client.user("bob")
        step("profile", "bob posts=${profile.user.postCount} avatar=${profile.user.avatarTemplate}")

        val topicsOfBob = client.userActions("bob", filter = 4)
        val repliesOfBob = client.userActions("bob", filter = 5)
        step("activity", "bob: ${topicsOfBob.userActions.size} topics, ${repliesOfBob.userActions.size} posts")
        assertTrue(topicsOfBob.userActions.isNotEmpty() && repliesOfBob.userActions.isNotEmpty())

        val joined = client.nodeDirectory(force = true).filter { it.joined }
        step("my nodes", "${joined.size} joined: ${joined.map { "${it.slug}(${it.notificationLevel})" }}")

        val votable = client.topics("latest").topicList.topics.count { it.opPostId != null }
        step("list voting", "$votable rows carry first_post_id")
        assertTrue(votable > 0)

        val checkin = client.checkinStatus()
        step("checkin", "today=${checkin.checkedInToday} next=${checkin.nextPoints}")

        val update = client.latestRelease(1, "smoke")
        step("update", update.release?.let { "${it.versionName} (${it.versionCode}) mandatory=${it.mandatory}" } ?: "none published")

        // A browser sign-in handed back to the app: what Custom Tabs does, played
        // by a second client with its own cookies, then the app's PKCE exchange.
        val verifier = com.nodeloc.app.core.network.Pkce.verifier()
        val challenge = com.nodeloc.app.core.network.Pkce.challenge(verifier)
        val browserJar = PersistentCookieJar(InMemoryCookieStorage())
        val browser = okhttp3.OkHttpClient.Builder().cookieJar(browserJar).followRedirects(false).build()
        fun visit(path: String, json: String? = null): okhttp3.Response {
            val builder = okhttp3.Request.Builder().url("$base$path")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) Chrome/140")
                .header("Accept", "text/html")
                .header("Sec-Fetch-Mode", if (json == null) "navigate" else "cors")
            if (json != null) builder.post(json.toRequestBody("application/json".toMediaType()))
            return browser.newCall(builder.build()).execute().also { it.close() }
        }
        val start = visit("/login?app=android&redirect_uri=nodeloc%3A%2F%2Fauth&code_challenge=$challenge")
        step("browser /login", "${start.code} -> ${start.header("Location")}")
        visit(start.header("Location")!!)
        val browserLogin = visit("/api/v1/auth/login", """{"login":"bob","password":"nodeloc-demo-2026"}""")
        assertEquals(200, browserLogin.code)
        val back = visit("/app-login")
        val redirect = back.header("Location").orEmpty()
        step("browser /app-login", "${back.code} -> ${redirect.substringBefore("code=")}code=…")
        assertTrue(redirect.startsWith("nodeloc://auth?code="))
        val code = redirect.substringAfter("code=").substringBefore('&')
        val appAuth = DiscourseAuth()
        val appClient = DiscourseClient("smoke2", appAuth, PersistentCookieJar(InMemoryCookieStorage()), base!!)
        val exchanged = NodelocApi.json.parseToJsonElement(
            appClient.api.sendRaw(
                "POST",
                "api/v1/auth/app/exchange",
                buildJsonObject {
                    put("code", java.net.URLDecoder.decode(code, "UTF-8"))
                    put("code_verifier", verifier)
                    put("device", "smoke test")
                },
            ),
        ).jsonObject
        appAuth.token = (exchanged["token"] as JsonPrimitive).content
        appClient.cookieJar.clear()
        val bob = appClient.currentUser().currentUser
        step("exchange", "signed in as ${bob.username} with the exchanged token")
        assertEquals("bob", bob.username)

        // Sign-out: the session dies on the server, not just on the phone.
        client.api.sendRaw("POST", "api/v1/auth/logout")
        val after = runCatching { client.api.getRaw("api/v1/me") }.exceptionOrNull()
        step("logout", "me afterwards -> ${(after as? com.nodeloc.app.core.network.DiscourseError.BadResponse)?.code}")
        assertEquals(401, (after as? com.nodeloc.app.core.network.DiscourseError.BadResponse)?.code)
    }

    /** A client signed in as [user], by bearer token alone, as the app is. */
    private suspend fun signedIn(user: String): DiscourseClient {
        val auth = DiscourseAuth()
        val client = DiscourseClient("smoke-$user", auth, PersistentCookieJar(InMemoryCookieStorage()), base!!)
        val login = client.api.sendRaw(
            "POST",
            "api/v1/auth/login",
            buildJsonObject {
                put("login", user)
                put("password", System.getenv("NODELOC_SMOKE_PASSWORD") ?: "nodeloc-demo-2026")
                put("device", "smoke test")
            },
        )
        val root = NodelocApi.json.parseToJsonElement(login).jsonObject
        auth.token = (root["token"] as JsonPrimitive).content
        auth.username = ((root["user"] as JsonObject)["username"] as JsonPrimitive).content
        client.cookieJar.clear()
        return client
    }

    /**
     * A node's group chat, end to end: found from the node, read and written
     * through the channel calls, listed with the other conversations, set to
     * each level, and a message in it reported.
     *
     * Needs two demo members of one node whose chat is on (alice and bob both
     * join the first such node here).
     */
    @Test
    fun `a node's group chat opens, lists, changes level and takes a report`() = runBlocking {
        assumeTrue("NODELOC_SMOKE_URL not set", !base.isNullOrEmpty())
        val alice = signedIn("alice")
        val bob = signedIn("bob")

        // One she is already in, if there is one: a member of under ten
        // minutes may not post yet, and the posting half would be skipped.
        val node = alice.nodeDirectory(force = true)
            .filter { it.chatMode == "on" && it.parentId != null }
            .sortedByDescending { it.joined }
            .first()
        step("node", "${node.slug} chat=${node.chatMode} joined=${node.joined}")
        if (!node.joined) alice.joinNode(node.id)
        if (!bob.nodeDirectory(force = true).first { it.id == node.id }.joined) bob.joinNode(node.id)

        val room = alice.nodeChat(node.slug)
        step("room", "conversation ${room.id} level=${room.node?.level} deny=${room.node?.deny} members=${room.node?.memberCount}")
        assertEquals(node.slug, room.node?.slug)
        assertTrue("a member is told she is one", room.node?.member == true)

        // A member of ten minutes or less may read but not post: the server
        // says so in `deny`, and refuses the send.
        if (room.node?.deny == null) {
            val sent = alice.createChatMessage(room.id, "App smoke, node chat ${System.currentTimeMillis()}")
            val history = alice.chatMessages(room.id)
            step("post", "sent ${sent.messageId}, history ${history.messages.size}")
            assertTrue(history.messages.any { it.id == sent.messageId })

            val listed = alice.chatChannels().publicChannels.orEmpty().firstOrNull { it.id == room.id }
            step("list", "room listed=${listed != null} level=${listed?.node?.level} unread=${listed?.currentUserMembership?.unreadCount}")
            assertNotNull("a room somebody has spoken in is in the list", listed)
            assertEquals(node.slug, listed!!.node?.slug)

            // bob's copy of the room carries the message; reporting it is his to do, not hers.
            val bobRoom = bob.nodeChat(node.slug)
            bob.flagChatMessage(bobRoom.id, sent.messageId!!, 1)
            step("report", "bob reported message ${sent.messageId}")
        } else {
            step("post", "skipped: ${room.node?.deny} until ${room.node?.denyUntil}")
        }

        alice.setNodeChatLevel(node.slug, "notify")
        assertEquals("notify", alice.nodeChat(node.slug).node?.level)
        alice.setNodeChatLevel(node.slug, "off")
        assertTrue(
            "a hidden room leaves the list",
            alice.chatChannels().publicChannels.orEmpty().none { it.id == room.id },
        )
        // Hidden, not gone: it still opens from the node.
        assertEquals("off", alice.chatChannel(room.id).channel?.node?.level)
        alice.setNodeChatLevel(node.slug, "quiet")
        step("levels", "notify, off and back to quiet")

        // The recommended list: one seed for a visit, so page two continues page one.
        val first = alice.topics("best", 0).topicList.topics.map { it.id }
        val second = alice.topics("best", 1).topicList.topics.map { it.id }
        step("recommended", "${first.size} then ${second.size}, overlap ${first.intersect(second.toSet()).size}")
        assertTrue("page two repeats page one", first.intersect(second.toSet()).isEmpty())
    }

    /**
     * What the guided signup reads before there is an account, and what its
     * welcome page reads just after: the 兴趣标签 list, the code check's
     * refusal, the username check's "taken", and the recommended nodes.
     * Registering itself needs the mailed code, which a test cannot read.
     */
    @Test
    fun `the guided signup's endpoints answer in the shapes the form reads`() = runBlocking {
        assumeTrue("NODELOC_SMOKE_URL not set", !base.isNullOrEmpty())
        val guest = DiscourseClient("smoke-guest", DiscourseAuth(), PersistentCookieJar(InMemoryCookieStorage()), base!!)

        val choices = guest.api.get<ApiInterestChoices>("api/v1/interests")
        step("interests", "${choices.interests.size} to pick from, min ${choices.min}, max ${choices.max}")
        assertTrue("min is positive", choices.min > 0)
        assertTrue("every interest has an id and a name", choices.interests.all { it.id > 0 && it.name.isNotBlank() })

        // A code nobody was sent: refused under the field the form shows it at.
        val refused = runCatching {
            guest.api.sendRaw(
                "POST",
                "api/v1/auth/register/email-code/check",
                buildJsonObject {
                    put("email", "nobody@example.com")
                    put("code", "000000")
                },
            )
        }.exceptionOrNull() as? DiscourseError.BadResponse
        step("code check", "${refused?.code} ${refused?.fault?.fields}")
        assertEquals(422, refused?.code)
        assertNotNull("the refusal names the email_code field", refused?.fault?.fields?.get("email_code"))

        val taken = guest.checkUsername("alice")
        step("username", "available=${taken.available} taken=${taken.taken} message=${taken.message}")
        assertEquals(false, taken.available)
        assertTrue("alice exists, so the name is taken rather than malformed", taken.taken)
        assertNotNull(taken.message)
        assertEquals(true, guest.checkUsername("smoke_free_${System.currentTimeMillis() % 100000}").available)

        val alice = signedIn("alice")
        val nodes = alice.api.get<ApiSuggestedNodes>("api/v1/me/interest-nodes", listOf("limit" to "3")).nodes
        step("suggested nodes", nodes.map { it.slug })
        assertTrue("at most the three asked for", nodes.size <= 3)
        assertTrue("each has a slug to join by", nodes.all { it.slug.isNotBlank() })
    }
}
