package com.nodeloc.app.feature.compose

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class EmojiFieldTest {
    private val urls = mapOf("tada" to "https://x/tada.png", "01-huanying" to "https://x/h.png")

    @Test
    fun `a known code is one cell and an unknown one stays as typed`() {
        val shown = EmojiCodeTransformation(urls).filter(AnnotatedString("a :tada: :nope: b"))
        assertEquals("a   :nope: b", shown.text.text)
    }

    @Test
    fun `the caret cannot land inside a code`() {
        val text = "a :tada: b"
        val mapping = EmojiCodeTransformation(urls).filter(AnnotatedString(text)).offsetMapping
        // Before it, anywhere in it, after it.
        assertEquals(2, mapping.originalToTransformed(2))
        assertEquals(3, mapping.originalToTransformed(5))
        assertEquals(3, mapping.originalToTransformed(8))
        assertEquals(5, mapping.originalToTransformed(text.length))
        // And back: the two sides of the cell are the two ends of the code.
        assertEquals(2, mapping.transformedToOriginal(2))
        assertEquals(8, mapping.transformedToOriginal(3))
        assertEquals(text.length, mapping.transformedToOriginal(5))
    }

    @Test
    fun `two codes keep their offsets straight`() {
        val text = ":tada: :01-huanying: x"
        val spots = emojiSpots(text, urls)
        assertEquals(listOf(0, 2), shownCellOffsets(spots))
        val mapping = EmojiCodeTransformation(urls).filter(AnnotatedString(text)).offsetMapping
        assertEquals(text.length, mapping.transformedToOriginal(5))
        assertEquals(5, mapping.originalToTransformed(text.length))
    }

    @Test
    fun `the keyboard's delete takes the whole code`() {
        val old = TextFieldValue("hi :tada:", TextRange(9))
        val typed = TextFieldValue("hi :tada", TextRange(8))
        val result = emojiAwareEdit(old, typed, urls)
        assertEquals("hi ", result.text)
        assertEquals(TextRange(3), result.selection)
    }

    @Test
    fun `ordinary edits pass through`() {
        val old = TextFieldValue("at 10:30:", TextRange(9))
        val typed = TextFieldValue("at 10:30", TextRange(8))
        assertEquals(typed, emojiAwareEdit(old, typed, urls))
        val grown = TextFieldValue("hi :tada: x", TextRange(11))
        assertEquals(grown, emojiAwareEdit(TextFieldValue("hi :tada: ", TextRange(10)), grown, urls))
    }
}
