package com.nodeloc.app.feature.auth

import com.nodeloc.app.core.network.ApiInterest

/**
 * The guided signup's steps, in order. 兴趣 exists only when the server has
 * 兴趣标签 to offer; without them the form ends at 资料.
 */
enum class RegisterStep { Email, Code, Profile, Interests }

/** The rules of the guided signup that can be stated without a screen. */
internal object SignupFlow {
    /** How many 兴趣标签 one batch shows; 换一批 deals the next. */
    const val BATCH = 12

    /** The server's username rule, used only to keep suggestions legal — it still has the last word. */
    private val USERNAME = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{1,18}[A-Za-z0-9]$")

    /**
     * The step a server complaint belongs to, so the user is taken back to the
     * field it is about; null for a field no step shows.
     */
    fun stepFor(field: String): RegisterStep? = when (field) {
        "email", "agree" -> RegisterStep.Email
        "email_code" -> RegisterStep.Code
        "username", "name", "password", "invite_code", "reason" -> RegisterStep.Profile
        else -> null
    }

    /** The earliest step any of [fields] belongs to. */
    fun stepFor(fields: Collection<String>): RegisterStep? =
        fields.mapNotNull(::stepFor).minByOrNull { it.ordinal }

    /** Names to try when [name] is taken — the same three the website offers. */
    fun suggestions(name: String, year: Int): List<String> {
        val stem = name.trim().trimEnd { !it.isLetterOrDigit() || it.code > 127 }
        if (stem.isEmpty()) return emptyList()
        return listOf("${stem}_dev", "$stem$year", "its_$stem")
            .map { it.take(20) }
            .filter(USERNAME::matches)
            .distinct()
    }

    fun batchCount(total: Int): Int = maxOf(1, (total + BATCH - 1) / BATCH)

    /**
     * The picks, in the order they were made. The 兴趣 step shows them in a
     * row of their own above the batch, so what is picked is never mixed in
     * with what is on offer, and 换一批 never takes a pick off the screen.
     */
    fun chosen(all: List<ApiInterest>, picks: List<Long>): List<ApiInterest> {
        val byId = all.associateBy { it.id }
        return picks.mapNotNull(byId::get)
    }

    /**
     * What is on offer under the picks: the current batch without anything
     * picked. [returned] are picks just taken back; they lead the batch so a
     * tag unpicked from an earlier batch does not have to be hunted for.
     * The server deals the list already mixed (hot and cold tags, a new
     * order on every load), so walking it batch by batch never repeats.
     */
    fun offered(all: List<ApiInterest>, picks: List<Long>, batch: Int, returned: List<Long> = emptyList()): List<ApiInterest> {
        if (all.isEmpty()) return emptyList()
        val at = batch.mod(batchCount(all.size)) * BATCH
        val current = all.subList(at, minOf(at + BATCH, all.size))
        val byId = all.associateBy { it.id }
        val picked = picks.toSet()
        return (returned.mapNotNull(byId::get) + current).distinctBy { it.id }.filter { it.id !in picked }
    }
}
