package com.nodeloc.app.feature.chat

import com.nodeloc.app.core.model.ChatMessage
import com.nodeloc.app.core.model.ChatUser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which messages share a name and a face.
 *
 * Wrong in one direction a room reads as a wall of labelled boxes; wrong in
 * the other, one person's name sits over what somebody else said.
 */
class ChatRunsTest {
    private fun message(id: Int, by: String?, at: String?) =
        ChatMessage(id = id, createdAt = at, user = by?.let { ChatUser(id = 1, username = it) })

    @Test
    fun `quick messages from one person are one run`() {
        assertTrue(
            chatSameRun(
                message(1, "ada", "2026-12-22T10:00:00Z"),
                message(2, "ada", "2026-12-22T10:01:30Z"),
            ),
        )
    }

    @Test
    fun `another person starts a new run`() {
        assertFalse(
            chatSameRun(
                message(1, "ada", "2026-12-22T10:00:00Z"),
                message(2, "bob", "2026-12-22T10:00:05Z"),
            ),
        )
    }

    @Test
    fun `coming back after a while starts a new run`() {
        assertFalse(
            chatSameRun(
                message(1, "ada", "2026-12-22T10:00:00Z"),
                message(2, "ada", "2026-12-22T10:20:00Z"),
            ),
        )
    }

    @Test
    fun `a message with no author or no time stands alone`() {
        assertFalse(chatSameRun(message(1, null, "2026-12-22T10:00:00Z"), message(2, null, "2026-12-22T10:00:01Z")))
        assertFalse(chatSameRun(message(1, "ada", null), message(2, "ada", "2026-12-22T10:00:01Z")))
        assertFalse(chatSameRun(null, message(2, "ada", "2026-12-22T10:00:01Z")))
        assertFalse(chatSameRun(message(1, "ada", "2026-12-22T10:00:00Z"), null))
    }
}
