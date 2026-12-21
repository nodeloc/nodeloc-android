package com.nodeloc.app.core.util

import com.nodeloc.app.core.model.TopicCardImage
import com.nodeloc.app.core.model.TopicListItem
import com.nodeloc.app.core.model.TopicRepost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A repost copies nothing: what its card shows is the topic it quotes. These
 * pin what reaches the screen — the original's pictures and clip rather than
 * the row's own, and nothing at all of an original the reader may not see.
 */
class FeedMapperRepostTest {

    private val origin = TopicRepost(
        id = 12,
        title = "原帖的标题",
        nodeSlug = "ai",
        author = "alice",
        excerpt = "<p>原帖正文的开头</p>",
        cardImages = listOf(TopicCardImage(url = "https://s/c/1.jpg", fullUrl = "https://s/o/1.jpg", width = 1280, height = 720)),
        videoUrl = "https://v.nodeloc.com/a/master.m3u8",
        voteScore = 3,
        replyCount = 5,
    )

    @Test
    fun `the card shows the original's media, not the repost's own`() {
        val row = FeedMapper.post(
            TopicListItem(
                id = 31,
                title = "看看这个",
                imageUrl = "https://s/own.jpg",
                topicVideoUrl = "https://v.nodeloc.com/own.m3u8",
                repost = origin,
            ),
            emptyMap(),
        )
        assertEquals(emptyList<Any>(), row.media)
        assertNull(row.videoUrl)
        val card = requireNotNull(row.repost)
        assertTrue(card.available)
        assertEquals(12, card.id)
        assertEquals("n/ai", card.node)
        assertEquals("u/alice", card.author)
        assertEquals("原帖的标题", card.title)
        assertEquals("原帖正文的开头", card.excerpt)
        assertEquals("https://v.nodeloc.com/a/master.m3u8", card.videoUrl)
        assertEquals("https://s/o/1.jpg", card.media.single().fullSizeUrl)
        assertEquals(1280, card.media.single().width)
        assertEquals(3, card.score)
        assertEquals(5, card.comments)
    }

    @Test
    fun `an adult original keeps its title and folds everything else`() {
        val card = FeedMapper.repost(origin.copy(adult = true))
        assertTrue(card.adult)
        assertEquals("原帖的标题", card.title)
        assertEquals(emptyList<Any>(), card.media)
        assertNull(card.videoUrl)
        assertEquals("", card.excerpt)
    }

    @Test
    fun `a gated original is flagged so the card says why there is nothing under the title`() {
        val card = FeedMapper.repost(TopicRepost(id = 12, state = TopicRepost.STATE_GATED, title = "有门槛", nodeSlug = "vip", author = "carol"))
        assertTrue(card.available)
        assertTrue(card.gated)
        assertEquals("有门槛", card.title)
    }

    @Test
    fun `an original that is gone carries only why`() {
        for (state in listOf(TopicRepost.STATE_PRIVATE, TopicRepost.STATE_REMOVED, TopicRepost.STATE_DELETED)) {
            // Even handed a title, the card for one that is gone has none to draw.
            val card = FeedMapper.repost(TopicRepost(id = 12, state = state, title = "不该出现", author = "bob", nodeSlug = "secret"))
            assertFalse(card.available)
            assertEquals(state, card.state)
            assertEquals("", card.title)
            assertEquals("", card.author)
            assertEquals("", card.node)
        }
    }

    @Test
    fun `an ordinary row has no quoted topic and keeps its own media`() {
        val row = FeedMapper.post(TopicListItem(id = 4, imageUrl = "https://s/own.jpg"), emptyMap())
        assertNull(row.repost)
        assertEquals(1, row.media.size)
    }
}
