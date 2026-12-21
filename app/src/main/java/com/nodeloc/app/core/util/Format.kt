package com.nodeloc.app.core.util

import com.nodeloc.app.core.html.PostHtmlParser
import com.nodeloc.app.core.html.breakingLongTokens
import com.nodeloc.app.core.html.plainTextFromHtml
import com.nodeloc.app.core.model.DiscourseCategory
import com.nodeloc.app.core.model.DiscourseUser
import com.nodeloc.app.core.model.ImageVariant
import com.nodeloc.app.core.model.Post
import com.nodeloc.app.core.model.PostMedia
import com.nodeloc.app.core.model.RepostCard
import com.nodeloc.app.core.model.TopicCardImage
import com.nodeloc.app.core.model.TopicListItem
import com.nodeloc.app.core.model.TopicRepost
import com.nodeloc.app.core.model.TopicThumbnail
import com.nodeloc.app.core.model.VoteDirection
import com.nodeloc.app.core.network.DiscourseConfig
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** Date parsing and the compact relative time used all over the UI. */
object DiscourseFormat {

    fun instant(raw: String?): Instant? {
        if (raw.isNullOrEmpty()) return null
        return try {
            Instant.parse(raw)
        } catch (_: DateTimeParseException) {
            runCatching { java.time.OffsetDateTime.parse(raw).toInstant() }.getOrNull()
        }
    }

    /**
     * Month, day and time, spelled the way the current language spells it.
     *
     * ICU decides the field order, the separators and whether the clock has 24
     * hours on it, which is the only way ten languages get this right without
     * ten hand-written patterns behind ten `values-xx` folders. `j` in the
     * skeleton is "the hour cycle this locale actually uses"; Chinese keeps the
     * 14:34 it always had, English gets 2:34 PM.
     *
     * The fallback is not decoration: a skeleton can come back containing a
     * field letter java.time has never heard of, and that throws.
     */
    private fun monthDayTime(): java.time.format.DateTimeFormatter {
        val locale = java.util.Locale.getDefault()
        val skeleton = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMdjmm")
        return runCatching { java.time.format.DateTimeFormatter.ofPattern(skeleton, locale) }
            .getOrElse { java.time.format.DateTimeFormatter.ofPattern("MMM d HH:mm", locale) }
    }

    /**
     * The title to show, translated when the site translated it.
     *
     * Only when it is a translation. `fancy_title` is also the escaped,
     * emoji-shortcoded form of every other title, so preferring it outright
     * would trade a real 📢 for a literal `:loudspeaker:` across the whole feed
     * to gain nothing. The server says which case this is, so take it at its
     * word and leave the rest alone.
     */
    fun displayTitle(fancyTitle: String?, localized: Boolean?, title: String): String {
        if (localized != true) return title
        val translated = fancyTitle?.let { PostHtmlParser.decodeEntities(it) }?.takeIf { it.isNotBlank() }
        return translated ?: title
    }

    /** An absolute moment from the server, for a card that states a deadline. */
    fun dayAndTime(raw: String?): String {
        val instant = runCatching { java.time.Instant.parse(raw) }.getOrNull() ?: return ""
        return java.time.LocalDateTime.ofInstant(instant, java.time.ZoneId.systemDefault())
            .format(monthDayTime())
    }

    /**
     * When a lottery started now would draw, spelled out for the composer.
     *
     * The sheet asks for a number of days because that is the control a thumb
     * can use; this is what the server will actually be told, so the two are
     * never left to be guessed at from each other.
     */
    fun drawMoment(days: Int): String {
        val at = java.time.LocalDateTime.now().plusDays(days.toLong())
        return at.format(monthDayTime())
    }

    /**
     * "5 分钟前", "5m ago", "5 分前" — how long ago, in the app's language.
     *
     * ICU's narrow style, through the default locale: callers are ViewModels
     * and mappers with no Context to ask, and AppLocale keeps the default in
     * step with the language picked in Settings. It was a hand-rolled "5m",
     * which every language but English read as a typo. The formatter is
     * looked up per call (ICU caches it) so a language switch takes effect on
     * the next row mapped, not at the next process start.
     */
    fun relative(raw: String?): String {
        val instant = instant(raw) ?: return ""
        val seconds = ((System.currentTimeMillis() - instant.toEpochMilli()) / 1000).coerceAtLeast(0)
        val formatter = android.icu.text.RelativeDateTimeFormatter.getInstance(
            android.icu.util.ULocale.forLocale(java.util.Locale.getDefault()),
            null,
            android.icu.text.RelativeDateTimeFormatter.Style.NARROW,
            android.icu.text.DisplayContext.CAPITALIZATION_FOR_STANDALONE,
        )
        if (seconds < 60) {
            return formatter.format(
                android.icu.text.RelativeDateTimeFormatter.Direction.PLAIN,
                android.icu.text.RelativeDateTimeFormatter.AbsoluteUnit.NOW,
            )
        }
        val (amount, unit) = when {
            seconds < 3600 -> seconds / 60 to android.icu.text.RelativeDateTimeFormatter.RelativeUnit.MINUTES
            seconds < 86_400 -> seconds / 3600 to android.icu.text.RelativeDateTimeFormatter.RelativeUnit.HOURS
            seconds < 604_800 -> seconds / 86_400 to android.icu.text.RelativeDateTimeFormatter.RelativeUnit.DAYS
            seconds < 2_629_800 -> seconds / 604_800 to android.icu.text.RelativeDateTimeFormatter.RelativeUnit.WEEKS
            seconds < 31_557_600 -> seconds / 2_629_800 to android.icu.text.RelativeDateTimeFormatter.RelativeUnit.MONTHS
            else -> seconds / 31_557_600 to android.icu.text.RelativeDateTimeFormatter.RelativeUnit.YEARS
        }
        return formatter.format(amount.toDouble(), android.icu.text.RelativeDateTimeFormatter.Direction.LAST, unit)
    }

    private val dayFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault())
    private val minuteFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

    fun day(raw: String?): String = instant(raw)?.let { dayFormatter.format(it) }.orEmpty()

    fun clock(raw: String?): String = instant(raw)?.let { minuteFormatter.format(it) }.orEmpty()

    /** Plain-text excerpt for list rows; post bodies go through the parser. */
    fun plainText(html: String?): String = plainTextFromHtml(html)

    /**
     * Feed media for a topic. Prefers the responsive `thumbnails` set — it
     * carries the representative image at several widths — and falls back to
     * the single `image_url`.
     */
    /**
     * Every picture in the topic, not just the first.
     *
     * `thumbnails` looks like a gallery and is not — it is one picture at
     * several widths, which is why a row with ten images only ever showed one
     * and the card's pager was unreachable. The gallery is `topic_images`, with
     * `topic_thumbnails` holding a display copy of each, index for index.
     */
    fun mediaItems(topic: TopicListItem): List<PostMedia> {
        // The 2.0 list's own card media, sizes and originals included: no
        // file-name guessing needed.
        topic.cardImages?.takeIf { it.isNotEmpty() }?.let { return cardMedia(it) }
        val first = responsiveMedia(topic.thumbnails)
        val gallery = topic.topicImages.orEmpty()
        if (gallery.size > 1) {
            val display = topic.topicThumbnails.orEmpty()
            return gallery.mapIndexedNotNull { index, original ->
                val full = DiscourseConfig.absoluteUrl(original) ?: return@mapIndexedNotNull null
                // The first one keeps the variants `thumbnails` described, so
                // the card still fetches a size that matches how big it draws.
                if (index == 0 && first != null) return@mapIndexedNotNull first.copy(fullUrl = full)
                val shown = display.getOrNull(index)?.let { DiscourseConfig.absoluteUrl(it) } ?: full
                val (width, height) = dimensions(shown)
                PostMedia(url = shown, width = width, height = height, fullUrl = full)
            }
        }
        first?.let { return listOf(it) }
        val raw = topic.imageUrl ?: return emptyList()
        val url = DiscourseConfig.absoluteUrl(raw) ?: return emptyList()
        val (width, height) = dimensions(raw)
        return listOf(PostMedia(url = url, width = width, height = height))
    }

    /** `card_media` pictures as the card draws them. */
    fun cardMedia(cards: List<TopicCardImage>): List<PostMedia> = cards.mapNotNull { card ->
        val url = DiscourseConfig.absoluteUrl(card.url) ?: return@mapNotNull null
        PostMedia(url = url, width = card.width, height = card.height, fullUrl = DiscourseConfig.absoluteUrl(card.fullUrl))
    }

    private fun responsiveMedia(thumbnails: List<TopicThumbnail>?): PostMedia? {
        if (thumbnails.isNullOrEmpty()) return null
        val variants = thumbnails.mapNotNull { thumb ->
            val width = thumb.width ?: return@mapNotNull null
            val url = DiscourseConfig.absoluteUrl(thumb.url) ?: return@mapNotNull null
            if (width <= 0) null else ImageVariant(width, url)
        }.sortedBy { it.width }
        val largest = variants.lastOrNull() ?: return null
        val original = thumbnails.maxByOrNull { it.width ?: 0 }
        return PostMedia(
            url = largest.url,
            width = original?.width,
            height = original?.height,
            variants = variants,
        )
    }

    private val dimensionPattern = Regex("(\\d+)x(\\d+)")

    /**
     * Pixel size read out of an upload's file name, which is where Discourse
     * puts it — `…_2_576x1024.jpeg`. The only size a caller has for a picture it
     * has not fetched yet, and enough to reserve the right box for it.
     */
    fun dimensionsOf(raw: String?): Pair<Int?, Int?> =
        if (raw.isNullOrBlank()) null to null else dimensions(raw)

    private fun dimensions(raw: String): Pair<Int?, Int?> {
        val match = dimensionPattern.find(raw) ?: return null to null
        return match.groupValues[1].toIntOrNull() to match.groupValues[2].toIntOrNull()
    }

    fun count(value: Int?): String {
        val number = value ?: 0
        return when {
            number >= 10_000 -> "${number / 1000}k"
            number >= 1_000 -> String.format(java.util.Locale.US, "%.1fk", number / 1000f)
            else -> number.toString()
        }
    }
}

/** Shared topic → [Post] mapping, used by the home feed and node topic lists. */
object FeedMapper {
    /**
     * `posts_count` comes back as 0 on some rows of `top.json` — including
     * topics with thousands of posts — so `highest_post_number` stands in.
     * It is the weaker of the two where both are real, counting post numbers
     * that deleted posts have vacated, which is why it is only the fallback.
     */
    private fun topicPostCount(topic: TopicListItem): Int =
        topic.postsCount?.takeIf { it > 0 } ?: topic.highestPostNumber?.takeIf { it > 0 } ?: 1

    fun post(
        topic: TopicListItem,
        usersById: Map<Int, DiscourseUser>,
        category: DiscourseCategory? = null,
    ): Post {
        val author = topic.posters?.firstNotNullOfOrNull { poster -> poster.userId?.let { usersById[it] } }
        // A repost's own first post holds only what the reposter wrote; the
        // picture on its card is the original's, carried on [Post.repost].
        val media = if (topic.repost != null) emptyList() else DiscourseFormat.mediaItems(topic)
        val letter = (author?.username ?: category?.name ?: "N").take(1).uppercase()
        // Brand new, or read progress trailing the latest post.
        val hasUnreadPosts = topic.lastReadPostNumber != null &&
            topic.lastReadPostNumber < (topic.highestPostNumber ?: 0)
        return Post(
            id = topic.id,
            node = category?.let { "n/${it.slug}" } ?: "n/nodeloc",
            avatarLetter = letter,
            variant = topic.id % 2,
            time = DiscourseFormat.relative(topic.bumpedAt ?: topic.lastPostedAt ?: topic.createdAt),
            // A bare URL in a title has no wrap opportunity and would otherwise
            // widen the whole row.
            title = DiscourseFormat.displayTitle(
                topic.fancyTitle,
                topic.fancyTitleLocalized,
                topic.title,
            ),
            excerpt = DiscourseFormat.plainText(topic.excerpt),
            // Both counts are the ones the topic itself shows once opened.
            //
            // `like_count` is every like in the thread, so a row promised 67
            // and the post it opened onto showed 26. `reply_count` is the
            // other way about — it counts only posts answering another post,
            // which on that same topic was 5 against 32 actual replies.
            baseVotes = topic.opLikeCount ?: topic.likeCount ?: 0,
            comments = (topicPostCount(topic) - 1).coerceAtLeast(0),
            hasImage = media.isNotEmpty(),
            pinned = topic.pinned == true,
            featured = topic.featured == true,
            isUnread = topic.unseen == true || hasUnreadPosts,
            imageUrl = media.firstOrNull()?.url,
            avatarUrl = DiscourseConfig.avatarUrl(author?.avatarTemplate, 80),
            authorUsername = author?.username,
            authorName = author?.name,
            media = media,
            tags = topic.tags.orEmpty().mapNotNull { it.name },
            videoUrl = if (topic.repost != null) null else DiscourseConfig.absoluteUrl(topic.topicVideoUrl),
            categoryId = topic.categoryId,
            // Only where discourse-vote serialized a score: that is the
            // plugin's own signal that voting applies to this row, and the app
            // cannot read the site setting behind it. A row also needs
            // `opPostId` to be votable at all — the ballot goes on that post.
            voteScore = topic.opVoteScore,
            voteDirection = VoteDirection.from(topic.opVoteDirection),
            opPostId = topic.opPostId,
            canVoteDown = topic.opCanVoteDown,
            special = topic.special,
            repost = topic.repost?.let(::repost),
        )
    }

    /**
     * The quoted topic of a repost, for the row and for the reader.
     *
     * An adult original keeps its title and byline and loses the rest, here
     * rather than at each place that draws it: the card says it is folded and
     * the original is one tap away, where the reader's own setting applies.
     */
    fun repost(origin: TopicRepost): RepostCard {
        if (!origin.available) return RepostCard(id = origin.id, state = origin.state)
        val folded = origin.adult
        val media = if (folded) emptyList() else DiscourseFormat.cardMedia(origin.cardImages.orEmpty())
        return RepostCard(
            id = origin.id,
            state = origin.state,
            title = origin.title.orEmpty(),
            node = origin.nodeSlug?.takeIf { it.isNotBlank() }?.let { "n/$it" }.orEmpty(),
            author = origin.author?.takeIf { it.isNotBlank() }?.let { "u/$it" }.orEmpty(),
            time = DiscourseFormat.relative(origin.createdAt),
            excerpt = if (folded) "" else DiscourseFormat.plainText(origin.excerpt),
            media = media,
            videoUrl = if (folded) null else DiscourseConfig.absoluteUrl(origin.videoUrl),
            score = origin.voteScore,
            comments = origin.replyCount,
            adult = origin.adult,
        )
    }
}
