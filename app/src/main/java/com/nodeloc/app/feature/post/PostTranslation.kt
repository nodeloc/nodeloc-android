package com.nodeloc.app.feature.post

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.nodeloc.app.R
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.html.PostContent

/**
 * A post translated on request (`POST /api/v1/posts/{id}/translation`, the
 * web's 翻译 under a post): the translated body, the title when it is the
 * opening post, and whether the reader has gone back to the original.
 *
 * Asked for per post, not fetched with the topic: `GET /api/v1/topics/{id}`
 * returns the original only, though the site keeps translations and the web's
 * topic page shows them. The endpoint hands back a stored translation at once
 * and translates on the spot otherwise, at 30 an hour per reader — so the
 * reader asks for each post as it comes into view (ReaderViewModel.autoTranslate),
 * not for the whole thread, and the button stays for whatever that misses.
 */
data class PostTranslation(
    val sourceName: String,
    val content: PostContent,
    val title: String?,
    val showingOriginal: Boolean = false,
)

/** Which writing system a text is mostly in — enough to tell a reader's language from a post's. */
private enum class Script { Han, Kana, Hangul, Cyrillic, Arabic, Thai, Latin }

/**
 * Whether a post is worth offering 翻译 on, for a reader of [readerCode]
 * (a server language code: `zh-CN`, `en`, `ja`…).
 *
 * By script alone, like the server's own `translate.GuessLocale`: Chinese
 * text for an English reader, English for a Chinese one. Two languages in the
 * same script (English and Vietnamese, say) cannot be told apart this way, so
 * no button there — a button that answers "already in your language" is worse
 * than none. Too little text to judge offers nothing either.
 */
internal fun needsTranslation(text: String, readerCode: String): Boolean {
    val counts = IntArray(Script.entries.size)
    for (ch in text) {
        val script = when (Character.UnicodeScript.of(ch.code)) {
            Character.UnicodeScript.HAN -> Script.Han
            Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> Script.Kana
            Character.UnicodeScript.HANGUL -> Script.Hangul
            Character.UnicodeScript.CYRILLIC -> Script.Cyrillic
            Character.UnicodeScript.ARABIC -> Script.Arabic
            Character.UnicodeScript.THAI -> Script.Thai
            Character.UnicodeScript.LATIN -> Script.Latin
            else -> null
        } ?: continue
        counts[script.ordinal]++
    }
    // Kana anywhere makes it Japanese, whatever share the kanji have.
    val kana = counts[Script.Kana.ordinal]
    val dominant = when {
        kana >= 2 -> Script.Kana
        else -> Script.entries.maxBy { counts[it.ordinal] }
    }
    // Letters count for less than ideographs: "VPS" in a Chinese post is three.
    val enough = when (dominant) {
        Script.Latin, Script.Cyrillic, Script.Arabic, Script.Thai -> counts[dominant.ordinal] >= 20
        // Two ideographs already say something (我也是, 同意): replies are often that short.
        else -> counts[dominant.ordinal] + kana >= 2
    }
    if (!enough) return false
    val reader = when (readerCode.substringBefore('-')) {
        "zh" -> Script.Han
        "ja" -> Script.Kana
        "ko" -> Script.Hangul
        "ru", "uk" -> Script.Cyrillic
        "ar", "fa" -> Script.Arabic
        "th" -> Script.Thai
        else -> Script.Latin
    }
    return dominant != reader
}

/**
 * Whether to offer 翻译, or translate unasked: by what the server says the
 * post was written in when it says (`source_locale`), by its script when it
 * does not — posts it never looked at, and servers older than 2026-11-29.
 */
internal fun offersTranslation(text: String, sourceLocale: String?, readerCode: String): Boolean {
    val source = sourceLocale?.takeIf { it.isNotBlank() } ?: return needsTranslation(text, readerCode)
    return !source.equals(readerCode, ignoreCase = true)
}

/**
 * The line under a post: 翻译, 翻译中…, or 译自 简体中文 · 查看原文 and back.
 * Shown when [translation] exists or [content] looks like another language.
 */
@Composable
internal fun TranslateLine(
    content: PostContent,
    translation: PostTranslation?,
    translating: Boolean,
    readerCode: String,
    onTranslate: () -> Unit,
    modifier: Modifier = Modifier,
    /** What the server says the post was written in; null when it does not say. */
    sourceLocale: String? = null,
) {
    val offered = translation != null ||
        remember(content, sourceLocale, readerCode) { offersTranslation(content.excerpt(400), sourceLocale, readerCode) }
    if (!offered) return
    val label = when {
        translating -> stringResource(R.string.post_translating)
        translation == null -> stringResource(R.string.post_translate)
        translation.showingOriginal -> stringResource(R.string.post_show_translation)
        else -> stringResource(R.string.post_translated_from, translation.sourceName) +
            " · " + stringResource(R.string.post_show_original)
    }
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = !translating, onClick = onTranslate)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Lucide.Languages, null, tint = Nocturne.accent, modifier = Modifier.size(15.dp))
        Text(label, style = Type.body(13, FontWeight.Medium), color = Nocturne.accent)
    }
}
