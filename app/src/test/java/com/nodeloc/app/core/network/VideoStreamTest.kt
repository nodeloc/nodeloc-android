package com.nodeloc.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The swipe queue reads only the topic ids out of the video stream; every
 * other field of the list item, and the `video` object, must be skipped.
 */
class VideoStreamTest {

    @Test
    fun `a stream page decodes to its topics in order`() {
        val page = NodelocApi.json.decodeFromString<ApiVideoList>(
            """
            {"videos":[
              {"id":121810,"title":"竖着拍的","node_slug":"music","author":"evan","reply_count":2,"vote_score":5,
               "first_post_id":1103900,"viewer_vote":0,"card_media":{"images":[],"video":{"provider":"upload"}},
               "video":{"provider":"upload","id":"aa","url":"https://x/video/aa/master.m3u8","hls_url":"https://x/video/aa/master.m3u8",
                        "poster_url":null,"width":720,"height":1280,"duration":31}},
              {"id":121738,"title":"第二个"}
            ],"next_cursor":null}
            """.trimIndent(),
        )
        assertEquals(listOf(121810, 121738), page.videos.map { it.id })
        assertEquals("竖着拍的", page.videos.first().title)
    }

    @Test
    fun `what the session has shown goes to the server oldest first`() {
        assertEquals(emptyList<Pair<String, String>>(), DiscourseClient.videoSeenQuery(emptyList()))
        assertEquals(listOf("seen" to "7,3,9"), DiscourseClient.videoSeenQuery(listOf(7, 3, 9)))
        // The server reads the end of a long list, so that is the part sent.
        val long = DiscourseClient.videoSeenQuery((1..100).toList()).single().second.split(",")
        assertEquals(60, long.size)
        assertEquals("41", long.first())
        assertEquals("100", long.last())
    }

    @Test
    fun `an empty answer is an empty stream`() {
        assertEquals(0, NodelocApi.json.decodeFromString<ApiVideoList>("""{"videos":[]}""").videos.size)
    }
}
