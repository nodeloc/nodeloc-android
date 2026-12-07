package com.nodeloc.app.core.network

import com.nodeloc.app.core.model.PostedVia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 发帖设备: the payload must match the server and iOS byte for byte (docs/app-attestation.md). */
class PostDeviceTest {

    /** The shared vector: the server's internal/attest/device_test.go and iOS's PostDeviceTests use it too. */
    @Test
    fun payloadVector() {
        val body = PostDevice.sha256Hex("你好，nodeloc")
        assertEquals("3fdaaf6cef77186b08c5e55f671add3e2b3915dda5b018e721f42f995b7d54ee", body)
        val payload = PostDevice.payload("android", "Pixel 8", "Android 15", "2.3.0", 42, body, "Y2hhbGxlbmdl")
        assertEquals("nodeloc-post-device:v1\nandroid\nPixel 8\nAndroid 15\n2.3.0\n42\n$body\nY2hhbGxlbmdl", payload)
        assertEquals("fd40d93dcd20baa2ba3fc4a20fe7c5c9062101249cf70d88e2160c9d53ab2a95", PostDevice.sha256Hex(payload))
    }

    @Test
    fun modelNames() {
        assertEquals("Pixel 8", PostDevice.modelName("Google", "Pixel 8"))
        assertEquals("OnePlus 12", PostDevice.modelName("OnePlus", "OnePlus 12"))
        assertEquals("Samsung SM-S9280", PostDevice.modelName("samsung", "SM-S9280"))
        assertEquals("Xiaomi 23127PN0CC", PostDevice.modelName("Xiaomi", "23127PN0CC"))
        assertEquals("Android", PostDevice.modelName("", ""))
    }

    @Test
    fun postedViaIsRead() {
        val post = NodelocApi.json.decodeFromString<ApiPost>(
            """{"id":1,"post_number":2,"author":"alice","posted_via":{"platform":"android","device_model":"Pixel 8","os_version":"Android 15","app_version":"2.3.0"}}""",
        )
        assertEquals(PostedVia("android", "Pixel 8", "Android 15", "2.3.0"), post.postedVia)
        assertNull(NodelocApi.json.decodeFromString<ApiPost>("""{"id":1,"post_number":2,"author":"alice"}""").postedVia)
    }
}
