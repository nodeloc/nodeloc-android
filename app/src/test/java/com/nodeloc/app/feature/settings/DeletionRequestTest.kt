package com.nodeloc.app.feature.settings

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class DeletionRequestTest {

    @Test
    fun `the reason goes along when one was written`() {
        val body = deletionRequestBody("hunter2", "  不常用了  ")
        assertEquals(setOf("password", "reason"), body.keys)
        assertEquals(JsonPrimitive("hunter2"), body["password"])
        assertEquals(JsonPrimitive("不常用了"), body["reason"])
    }

    /**
     * Absent rather than empty: the server decodes strictly, and one from
     * before the cooling-off period answers 400 to a field it does not know —
     * which would turn "no reason given" into "cannot ask at all".
     */
    @Test
    fun `no reason sends only the identity check`() {
        assertEquals(setOf("password"), deletionRequestBody("hunter2", "").keys)
        assertEquals(setOf("password"), deletionRequestBody("hunter2", "   \n").keys)
    }
}
