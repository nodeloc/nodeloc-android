package com.nodeloc.app.feature.compose

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Round-tripping markdown through the block editor. Kind is inferred on the way
 * in and has to survive the way out: a clip that comes back as a still image
 * loses its `|video` marker, and with it the player in the rendered post.
 */
class ComposerBlockTest {

    @Test
    fun `video markdown keeps its kind`() {
        val blocks = "![clip.mp4|video](upload://abc.mp4)".toComposerBlocks()
        val media = blocks.filterIsInstance<ComposerBlock.Media>().single()
        assertEquals(ComposerBlock.MediaKind.Video, media.kind)
        assertEquals("clip.mp4", media.name)
        assertEquals("![clip.mp4|video](upload://abc.mp4)", blocks.toMarkdown())
    }

    @Test
    fun `a gif is neither a picture nor a clip`() {
        val blocks = "![party](https://media.example.com/party.gif?x=1)".toComposerBlocks()
        assertEquals(
            ComposerBlock.MediaKind.Gif,
            blocks.filterIsInstance<ComposerBlock.Media>().single().kind,
        )
    }

    @Test
    fun `everything else is a picture`() {
        val blocks = "![shot](upload://abc.png)".toComposerBlocks()
        assertEquals(
            ComposerBlock.MediaKind.Image,
            blocks.filterIsInstance<ComposerBlock.Media>().single().kind,
        )
    }

    @Test
    fun `the kind of a post is the kind of its first upload`() {
        val blocks = listOf(
            ComposerBlock.Text("look"),
            ComposerBlock.Media("upload://a.gif", "", "a", ComposerBlock.MediaKind.Gif),
        )
        assertEquals(ComposerBlock.MediaKind.Gif, blocks.mediaKind())
        assertEquals(null, listOf<ComposerBlock>(ComposerBlock.Text("look")).mediaKind())
    }

    @Test
    fun `a pending upload contributes nothing to raw`() {
        val blocks = listOf(
            ComposerBlock.Text("wait"),
            ComposerBlock.Media("", "", "x", pendingPreview = "/tmp/x.jpg"),
        )
        assertEquals("wait", blocks.toMarkdown())
    }

    // ---------------------------------------------------------- poll names

    /** Discourse rejects a post with two unnamed polls, so the second needs one. */
    @Test
    fun `the first poll needs no name and the second does`() {
        assertEquals("", nextPollName(emptyList()))
        assertEquals(" name=poll1", nextPollName(listOf("[poll type=regular]\n* a\n[/poll]")))
    }

    /**
     * The bug this exists for: naming by *count* reused an index still in the
     * post after a deletion, and a duplicate name is rejected exactly as an
     * unnamed duplicate is.
     */
    @Test
    fun `a name still in the post is never reused`() {
        val remaining = listOf(
            "[poll type=regular]\n* a\n[/poll]",
            "[poll type=regular name=poll2]\n* c\n[/poll]",
        )
        assertEquals(" name=poll1", nextPollName(remaining))

        val afterThat = remaining + "[poll type=regular name=poll1]\n* d\n[/poll]"
        assertEquals(" name=poll3", nextPollName(afterThat))
    }

    @Test
    fun `markup that is not a poll is ignored`() {
        assertEquals("", nextPollName(listOf("[wrap=discourse-lottery]\n[/wrap]")))
    }

    @Test
    fun `a default poll writes only what an older server knows`() {
        assertEquals(
            "[poll type=regular]\n* a\n* b\n[/poll]",
            pollMarkup(listOf("a", " ", "b"), PollSettings(closeInDays = null), ""),
        )
    }

    @Test
    fun `a new poll closes in three days, as on the site`() {
        val now = java.time.Instant.parse("2026-12-07T08:30:15Z")
        assertEquals(
            "[poll type=regular close=2026-12-10T08:30:15Z]\n* a\n* b\n[/poll]",
            pollMarkup(listOf("a", "b"), PollSettings(), "", now),
        )
    }

    @Test
    fun `result visibility and a chosen end time`() {
        val now = java.time.Instant.parse("2026-12-07T08:30:15Z")
        val at = java.time.Instant.parse("2026-12-24T20:00:00.500Z")
        assertEquals(
            "[poll type=regular results=on_close close=2026-12-24T20:00:00Z]\n* a\n* b\n[/poll]",
            pollMarkup(listOf("a", "b"), PollSettings(closeInDays = 30, closeAt = at, results = "on_close"), "", now),
        )
        assertEquals(
            "[poll type=regular results=on_vote close=2027-01-06T08:30:15Z]\n* a\n* b\n[/poll]",
            pollMarkup(listOf("a", "b"), PollSettings(closeInDays = 30, results = "on_vote"), "", now),
        )
    }

    @Test
    fun `poll settings become attributes`() {
        val now = java.time.Instant.parse("2026-12-07T08:30:15.250Z")
        val settings = PollSettings(multiple = true, maxChoices = 2, closeInDays = 3, isPublic = true, allowChangeVote = false)
        assertEquals(
            "[poll type=multiple min=1 max=2 close=2026-12-10T08:30:15Z public=true change=false name=poll2]\n* a\n* b\n* c\n[/poll]",
            pollMarkup(listOf("a", "b", "c"), settings, " name=poll2", now),
        )
    }

    @Test
    fun `a poll's days count from posting, not from when it was added`() {
        val added = java.time.Instant.parse("2026-12-01T09:00:00Z")
        val posted = java.time.Instant.parse("2026-12-07T08:30:15.900Z")
        val markup = pollMarkup(listOf("a", "b"), PollSettings(results = "on_vote", isPublic = true), " name=poll1", added)
        val blocks = listOf(
            ComposerBlock.Text("intro"),
            ComposerBlock.Markup(markup, 0, closeInDays = 3),
        )
        assertEquals(
            "intro\n\n[poll type=regular results=on_vote close=2026-12-10T08:30:15Z public=true name=poll1]\n* a\n* b\n[/poll]",
            blocks.withPollClosesFrom(posted).toMarkdown(),
        )
    }

    @Test
    fun `a chosen end time, or a poll with no day count, is left alone`() {
        val posted = java.time.Instant.parse("2026-12-07T08:30:15Z")
        val chosen = "[poll type=regular close=2026-12-24T20:00:00Z]\n* a\n* b\n[/poll]"
        val open = "[poll type=regular]\n* a\n* b\n[/poll]"
        val blocks = listOf(ComposerBlock.Markup(chosen, 0), ComposerBlock.Markup(open, 0, closeInDays = 3))
        assertEquals("$chosen\n\n$open", blocks.withPollClosesFrom(posted).toMarkdown())
    }

    @Test
    fun `a saved draft keeps the poll's day count`() {
        val block = ComposerBlock.Markup("[poll type=regular close=2026-12-10T08:30:15Z]\n* a\n* b\n[/poll]", 0, closeInDays = 7)
        val draft = ComposerDraft.decode(ComposerDraft.encode(ComposerDraft.of("t", 1, listOf(block))))!!
        assertEquals(7, (draft.toBlocks().single() as ComposerBlock.Markup).closeInDays)
    }

    @Test
    fun `a cap that covers every option is no cap`() {
        val markup = pollMarkup(listOf("a", "b"), PollSettings(multiple = true, maxChoices = 2, closeInDays = null), "")
        assertEquals("[poll type=multiple]\n* a\n* b\n[/poll]", markup)
    }
}
