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
        assertEquals((1L..12L).toList(), SignupFlow.offered(all, emptyList(), 0).map { it.id })
        assertEquals((13L..22L).toList(), SignupFlow.offered(all, emptyList(), 1).map { it.id })
        // Past the last batch it starts over.
        assertEquals((1L..12L).toList(), SignupFlow.offered(all, emptyList(), 2).map { it.id })
        assertEquals(1, SignupFlow.batchCount(12))
        assertEquals(1, SignupFlow.batchCount(0))
        assertTrue(SignupFlow.offered(emptyList(), listOf(1L), 3).isEmpty())
    }

    @Test
    fun `what is picked is shown on its own, in the order picked, and never among the offers`() {
        val all = interests(22)
        val picks = listOf(15L, 3L)
        assertEquals(picks, SignupFlow.chosen(all, picks).map { it.id })
        // 15 is in this batch and leaves it; 3 was picked in the first batch and is not carried into this one.
        val offered = SignupFlow.offered(all, picks, batch = 1).map { it.id }
        assertEquals((13L..22L).toList() - 15L, offered)
        // An id the list no longer has is dropped, not shown blank.
        assertEquals(listOf(3L), SignupFlow.chosen(all, listOf(99L, 3L)).map { it.id })
    }

    @Test
    fun `a pick taken back leads the batch on offer, whichever batch it came from`() {
        val all = interests(22)
        // 3 was picked from the first batch and unpicked while the second is showing.
        val offered = SignupFlow.offered(all, picks = listOf(15L), batch = 1, returned = listOf(3L)).map { it.id }
        assertEquals(listOf(3L) + ((13L..22L).toList() - 15L), offered)
        // Taken back within its own batch it is not listed twice.
        val same = SignupFlow.offered(all, picks = emptyList(), batch = 1, returned = listOf(14L)).map { it.id }
        assertEquals(listOf(14L, 13L) + (15L..22L).toList(), same)
    }
}
