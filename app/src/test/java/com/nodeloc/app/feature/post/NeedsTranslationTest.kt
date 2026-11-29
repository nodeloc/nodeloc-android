package com.nodeloc.app.feature.post

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeedsTranslationTest {

    private val chinese = "前天打扫卫生的时候干热了，把外套脱了，结果冷感冒了"
    private val english = "Probably the strongest, most cost-effective AI subscription right now"

    @Test
    fun `chinese post is offered to an english or japanese reader, not a chinese one`() {
        assertTrue(needsTranslation(chinese, "en"))
        assertTrue(needsTranslation(chinese, "ru"))
        assertFalse(needsTranslation(chinese, "zh-CN"))
        assertFalse(needsTranslation(chinese, "zh-TW"))
    }

    @Test
    fun `english post is offered to a chinese reader, not to another latin-script reader`() {
        assertTrue(needsTranslation(english, "zh-CN"))
        assertFalse(needsTranslation(english, "en"))
        // Same script: cannot tell English from Vietnamese, so no button.
        assertFalse(needsTranslation(english, "vi"))
    }

    @Test
    fun `kana makes it japanese even among kanji`() {
        val japanese = "今日は東京で雨が降っています。傘を持って行きましょう"
        assertTrue(needsTranslation(japanese, "zh-CN"))
        assertFalse(needsTranslation(japanese, "ja"))
    }

    @Test
    fun `a few latin words inside chinese do not make it english, and too little text offers nothing`() {
        assertFalse(needsTranslation("新手买 VPS，先看这篇避坑总结", "zh-CN"))
        assertFalse(needsTranslation("OK", "zh-CN"))
        assertFalse(needsTranslation("好", "en"))
        // Short replies are still replies.
        assertTrue(needsTranslation("我也是", "en"))
    }
}
