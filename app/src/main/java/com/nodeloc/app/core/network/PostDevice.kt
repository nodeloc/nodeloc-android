package com.nodeloc.app.core.network

import android.os.Build
import com.nodeloc.app.BuildConfig
import java.security.MessageDigest
import java.util.Locale

/**
 * 发帖设备: what a topic or reply sent from this app says about the device,
 * signed by the check-in key (see [AppAttestation.clientDevice]) so the server
 * can show it — a phone icon by the post's time, on the web and in the apps —
 * without taking the client's word for it.
 *
 * The payload is protocol, shared byte for byte with the server
 * (internal/attest/device.go) and iOS (PostDevice.swift): docs/app-attestation.md.
 */
object PostDevice {
    const val PAYLOAD_PREFIX = "nodeloc-post-device:v1"

    data class Info(val model: String, val os: String, val appVersion: String)

    fun current(): Info = Info(
        model = modelName(Build.MANUFACTURER.orEmpty(), Build.MODEL.orEmpty()),
        os = "Android ${Build.VERSION.RELEASE}",
        appVersion = BuildConfig.VERSION_NAME,
    )

    /**
     * Eight lines joined by "\n", no trailing newline. What gets signed is its
     * SHA-256 (SHA256withECDSA over these bytes); [bodySha256] is the lowercase
     * hex SHA-256 of the `raw` actually sent.
     */
    fun payload(
        platform: String,
        model: String,
        os: String,
        appVersion: String,
        userId: Long,
        bodySha256: String,
        challenge: String,
    ): String = listOf(PAYLOAD_PREFIX, platform, model, os, appVersion, userId.toString(), bodySha256, challenge)
        .joinToString("\n")

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /**
     * A name people recognise. Pixels already say so in `MODEL` ("Pixel 8"),
     * and so do makers that repeat themselves ("OnePlus …"); otherwise the bare
     * code ("SM-S9280", "23127PN0CC") reads better behind its maker's name.
     */
    fun modelName(manufacturer: String, model: String): String {
        val maker = manufacturer.trim()
        val name = model.trim()
        if (name.isEmpty()) return maker.ifEmpty { "Android" }
        if (maker.isEmpty() || maker.equals("Google", ignoreCase = true)) return name
        if (name.startsWith(maker, ignoreCase = true)) return name
        return maker.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() } + " " + name
    }
}
