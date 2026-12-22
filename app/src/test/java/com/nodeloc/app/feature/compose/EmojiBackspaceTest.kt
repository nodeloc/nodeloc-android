package com.nodeloc.app.feature.compose

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class EmojiBackspaceTest {
    private fun atEnd(text: String) = TextFieldValue(text, TextRange(text.length))

    @Test
    fun `a shortcode goes whole, with the space the picker put after it`() {
        val picked = insertEmoji(insertEmoji(atEnd("hi"), "tada"), "01-huanying")
        assertEquals("hi :tada: :01-huanying: ", picked.text)
        val once = deleteBackward(picked)
        assertEquals("hi :tada: ", once.text)
        assertEquals("hi ", deleteBackward(once).text)
    }

    @Test
    fun `plain text goes a character at a time`() {
        assertEquals("ab", deleteBackward(atEnd("abc")).text)
        // A time is not a shortcode: nothing closes it.
        assertEquals("at 10:3", deleteBackward(atEnd("at 10:30")).text)
    }

    @Test
    fun `a surrogate pair is one step and a selection goes as a selection`() {
        assertEquals("a", deleteBackward(atEnd("a😀")).text)
        assertEquals("ad", deleteBackward(TextFieldValue("abcd", TextRange(1, 3))).text)
        assertEquals("", deleteBackward(atEnd("")).text)
    }
}
