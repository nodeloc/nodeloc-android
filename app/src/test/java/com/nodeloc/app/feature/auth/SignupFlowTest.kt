package com.nodeloc.app.feature.auth

import com.nodeloc.app.core.network.ApiInterest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignupFlowTest {

    private fun interests(count: Int) = (1..count).map { ApiInterest(it.toLong(), "t$it") }

    @Test
    fun `a refused field sends the form back to the step that shows it`() {
        assertEquals(RegisterStep.Email, SignupFlow.stepFor("email"))
        assertEquals(RegisterStep.Code, SignupFlow.stepFor("email_code"))
        for (field in listOf("username", "name", "password", "invite_code", "reason")) {
            assertEquals(field, RegisterStep.Profile, SignupFlow.stepFor(field))
        }
        // Several at once: the earliest, so the user fixes them in order.
        assertEquals(RegisterStep.Code, SignupFlow.stepFor(listOf("password", "email_code")))
        // Nothing any step shows: stay put and say it in general.
        assertNull(SignupFlow.stepFor(listOf("interests")))
        assertNull(SignupFlow.stepFor(emptyList()))
    }

    @Test
    fun `suggestions for a taken name are the website's three, kept legal`() {
        assertEquals(listOf("alice_dev", "alice2026", "its_alice"), SignupFlow.suggestions("alice", 2026))
        // A trailing separator is not carried into "name__dev".
        assertEquals(listOf("bob_dev", "bob2026", "its_bob"), SignupFlow.suggestions("bob_", 2026))
        // Cut to the 20 the server allows; one that then ends on a separator is dropped.
        val long = SignupFlow.suggestions("abcdefghijklmnopqrst", 2026)
        assertTrue(long.all { it.length <= 20 })
        assertFalse(long.any { it.endsWith("_") })
        assertTrue(SignupFlow.suggestions("___", 2026).isEmpty())
    }

    @Test
    fun `a batch is twelve and shuffling walks through all of them`() {
        val all = interests(22)
        assertEquals(2, SignupFlow.batchCount(all.size))
        assertEquals((1L..12L).toList(), SignupFlow.visible(all, emptyList(), 0).map { it.id })
        assertEquals((13L..22L).toList(), SignupFlow.visible(all, emptyList(), 1).map { it.id })
        // Past the last batch it starts over.
        assertEquals((1L..12L).toList(), SignupFlow.visible(all, emptyList(), 2).map { it.id })
        assertEquals(1, SignupFlow.batchCount(12))
        assertEquals(1, SignupFlow.batchCount(0))
        assertTrue(SignupFlow.visible(emptyList(), listOf(1L), 3).isEmpty())
    }

    @Test
    fun `shuffling keeps what was picked on screen, ahead of the new batch`() {
        val all = interests(22)
        val shown = SignupFlow.visible(all, picks = listOf(3L, 15L), batch = 1).map { it.id }
        // 3 was picked in the first batch and is carried; 15 is in this batch and stays in place.
        assertEquals(listOf(3L) + (13L..22L).toList(), shown)
        assertEquals(shown.size, shown.distinct().size)
    }
}
