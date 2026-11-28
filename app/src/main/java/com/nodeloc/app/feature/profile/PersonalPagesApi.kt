package com.nodeloc.app.feature.profile

import com.nodeloc.app.core.network.NodelocApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// ------------------------------------------------------------------ 浏览记录

/** One row of `GET /api/v1/history` (mobile-api.md 浏览记录). Absent fields are absent, not null. */
@Serializable
data class ApiHistoryItem(
    val id: Long = 0,
    /** `topic` or `node`. */
    val kind: String = "topic",
    val viewedAt: String? = null,
    /** `today`, `yesterday`, `week`, `month`, or `YYYY-MM`. */
    val group: String = "",
    /** `ok`; `deleted` (no title); `gone` (no longer visible: a topic keeps only its id, a node nothing). */
    val state: String = "ok",
    val topicId: Int? = null,
    val topicTitle: String? = null,
    val author: String? = null,
    val replyCount: Int? = null,
    val highestPostNumber: Int? = null,
    /** 0 before any read heartbeat: then only "共 N 楼". */
    val readPostNumber: Int? = null,
    val finished: Boolean = false,
    val newReplies: Int = 0,
    val nodeSlug: String? = null,
    val nodeName: String? = null,
    val nodeColor: String? = null,
    val topicsViewed: Int = 0,
)

@Serializable
data class ApiHistoryGroup(val key: String = "", val since: String = "", val until: String = "", val count: Int = 0)

@Serializable
data class ApiHistoryResume(
    val topicId: Int = 0,
    val title: String = "",
    val readPostNumber: Int = 0,
    val highestPostNumber: Int = 0,
    val newReplies: Int = 0,
)

@Serializable
data class ApiHistoryPage(
    val items: List<ApiHistoryItem> = emptyList(),
    val groups: List<ApiHistoryGroup> = emptyList(),
    val total: Int = 0,
    val shown: Int = 0,
    val paused: Boolean = false,
    val retentionDays: Int? = null,
    /** First page only: 接着看. */
    val resume: ApiHistoryResume? = null,
    val nextCursor: String? = null,
)

@Serializable
data class ApiHistoryRemoved(val removed: Int = 0, val undo: String? = null)

class HistoryApi(private val api: NodelocApi) {

    /** [kind] is `all`, `topic` or `node`. Groups follow the device's zone (`X-Time-Zone` is optional; Beijing without it). */
    suspend fun page(kind: String, query: String?, cursor: String?): ApiHistoryPage =
        api.get(
            "api/v1/history",
            buildList {
                add("kind" to kind)
                add("limit" to "30")
                query?.takeIf { it.isNotBlank() }?.let { add("q" to it.trim()) }
                cursor?.let { add("cursor" to it) }
            },
        )

    /** Soft-deleted; the answer's `undo` restores them for `undo_seconds`. */
    suspend fun remove(ids: List<Long>): ApiHistoryRemoved =
        api.send(
            "POST",
            "api/v1/history/remove",
            buildJsonObject { put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }) },
        )

    /** One whole group, as the current filter sees it. */
    suspend fun removeGroup(group: ApiHistoryGroup, kind: String, query: String): ApiHistoryRemoved =
        api.send(
            "POST",
            "api/v1/history/remove",
            buildJsonObject {
                put("since", group.since)
                put("until", group.until)
                put("kind", kind)
                put("q", query)
            },
        )

    suspend fun restore(undo: String) {
        api.sendRaw("POST", "api/v1/history/restore", buildJsonObject { put("undo", undo) })
    }

    suspend fun clear() {
        api.sendRaw("POST", "api/v1/history/clear")
    }

    /** Personal setting; while paused nothing new is recorded, nothing old is touched. */
    suspend fun setPaused(paused: Boolean) {
        api.sendRaw("PUT", "api/v1/me/settings", buildJsonObject { put("history_paused", paused) })
    }
}

// ------------------------------------------------------------------ 我的交易

@Serializable
data class ApiTradeOrder(
    val id: Int = 0,
    val topicId: Int? = null,
    val title: String = "",
    /** `seller` or `buyer`: the reader's side of this order. */
    val role: String? = null,
    val buyer: String? = null,
    val seller: String? = null,
    val quantity: Int? = null,
    val unitPriceCents: Long? = null,
    /** The goods; [totalCents] adds a buyer-paid fee (2026-11-28). */
    val amountCents: Long? = null,
    val totalCents: Long? = null,
    val status: String = "",
    /** Waiting on the reader. */
    val todo: Boolean = false,
    val createdAt: String? = null,
)

@Serializable
data class ApiTradeSummary(val todoTotal: Int? = null, val pendingPayoutCents: Long? = null)

@Serializable
data class ApiTradeOrders(
    val orders: List<ApiTradeOrder> = emptyList(),
    val summary: ApiTradeSummary? = null,
    /** Orders waiting on the reader, per tab (`bought`, `sold`, `disputes`). */
    val counts: Map<String, Int> = emptyMap(),
)

class TradeOrdersApi(private val api: NodelocApi) {
    /** [tab] is `bought`, `sold` or `disputes`; [status] empty for all. */
    suspend fun orders(tab: String, status: String): ApiTradeOrders =
        api.get(
            "api/v1/trade-orders",
            buildList {
                add("tab" to tab)
                if (status.isNotEmpty()) add("status" to status)
            },
        )
}

/** ¥12.34 from 1234 cents; whole yuan drop the decimals. */
fun yuan(cents: Long): String =
    if (cents % 100 == 0L) "¥${cents / 100}" else "¥%d.%02d".format(cents / 100, cents % 100)

// ------------------------------------------------------------------ 新人指引

@Serializable
data class ApiOnboardingStep(
    val key: String = "",
    /** `account`, `community`, `participate`. */
    val group: String? = null,
    val title: String? = null,
    val need: Int? = null,
    val count: Int? = null,
    val done: Boolean = false,
    val energy: Int? = null,
    /** A site path that does the step. */
    val href: String? = null,
)

@Serializable
data class ApiOnboarding(
    val steps: List<ApiOnboardingStep> = emptyList(),
    val done: Int? = null,
    val total: Int? = null,
    val energy: Int? = null,
    val waitDays: Int? = null,
)

class OnboardingApi(private val api: NodelocApi) {
    suspend fun guide(): ApiOnboarding = api.get("api/v1/me/onboarding")
}
