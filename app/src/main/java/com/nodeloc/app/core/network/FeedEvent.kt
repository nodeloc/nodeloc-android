package com.nodeloc.app.core.network

/**
 * One thing a reader did with a topic in a list: saw it ([IMPRESSION]) or
 * opened it ([CLICK]). [position] is where the topic stood in the list,
 * counted from zero.
 */
data class FeedEvent(val topicId: Int, val kind: String, val position: Int) {
    companion object {
        const val IMPRESSION = "impression"
        const val CLICK = "click"

        /** The most the server takes in one request. */
        const val MAX_PER_REQUEST = 100
    }
}
