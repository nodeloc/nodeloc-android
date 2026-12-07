package com.nodeloc.app.core.network

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Log
import androidx.core.content.edit
import com.nodeloc.app.BuildConfig
import com.nodeloc.app.core.util.rethrowIfCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * Proves to the server that a check-in came from this app, signed with our
 * release key, on a real device — the condition for the app check-in bonus.
 *
 * The bearer token and the User-Agent prove nothing: both can be lifted into a
 * script. What cannot be lifted is a key generated inside the device's secure
 * hardware, whose certificate chain (rooted at Google) records the package name
 * and signing certificate of the app that asked for it. The key is registered
 * once per account; each check-in then signs a fresh server challenge with it.
 * Key attestation needs no Google Play services, which the github build and
 * many phones in China do not have; Play Integrity would.
 *
 * Every failure here degrades to a plain check-in. The protocol is in
 * docs/app-attestation.md.
 */
class AppAttestation(private val api: NodelocApi, context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Set on the first 404 from the challenge endpoint, for this process. The
     * server rejects unknown body fields, so until it answers challenges a
     * check-in must go out bare.
     */
    @Volatile private var serverLacksIt = false

    /**
     * The server answered 400 to a `post` challenge: it predates posted-device
     * proofs. Not asked again in this process, so every post skips the round trip.
     */
    @Volatile private var postPurposeUnknown = false

    /** `POST /api/v1/checkin`, carrying the proof when one could be made. */
    suspend fun checkin(): ApiCheckinResult {
        val proof = checkinProof()
        val result = api.send<ApiCheckinResult>(
            "POST",
            "api/v1/checkin",
            proof?.let { buildJsonObject { put("attestation", it) } },
        )
        onVerdict(result.attestation)
        return result
    }

    /** `{"key_id","challenge","signature"}` for the check-in body, or null to check in without it. */
    private suspend fun checkinProof(): JsonObject? {
        if (serverLacksIt) return null
        val user = api.auth.username?.lowercase() ?: return null
        val alias = alias(user)
        if (System.currentTimeMillis() < prefs.getLong(refusedKey(alias), 0L)) return null
        return try {
            val keyId = registeredKey(alias)
            val challenge = challenge(PURPOSE_CHECKIN)
            val signature = withContext(Dispatchers.IO) { sign(alias, message(PURPOSE_CHECKIN, challenge)) }
            buildJsonObject {
                put("key_id", keyId)
                put("challenge", challenge)
                put("signature", signature)
            }
        } catch (error: Throwable) {
            error.rethrowIfCancellation()
            if (error is DiscourseError.BadResponse && error.code == 404) serverLacksIt = true
            if (BuildConfig.DEBUG) Log.w(TAG, "check-in proof unavailable: $error")
            null
        }
    }

    /**
     * `client_device` for a post whose body, exactly as sent, is [raw]: this
     * device signed with the check-in key (registered first if this account
     * has none yet) over a fresh `post` challenge, or null to post without it.
     * A server that predates the field refuses the `post` purpose, so a post
     * only ever carries it to one that reads it.
     *
     * The post waits on this, and the server posts without a proof just the
     * same, so it is capped at [POST_PROOF_TIMEOUT_MS]: a slow network or a
     * first key registration costs the badge, never the reply.
     */
    suspend fun clientDevice(raw: String): JsonObject? {
        if (serverLacksIt || postPurposeUnknown) return null
        val user = api.auth.username?.lowercase() ?: return null
        val alias = alias(user)
        if (System.currentTimeMillis() < prefs.getLong(refusedKey(alias), 0L)) return null
        return withTimeoutOrNull(POST_PROOF_TIMEOUT_MS) { postProof(raw, alias) }
    }

    private suspend fun postProof(raw: String, alias: String): JsonObject? =
        try {
            // First, so an older server is found out in one round trip rather
            // than after a key has been made and registered for nothing.
            val challenge = try {
                challenge(PURPOSE_POST)
            } catch (error: DiscourseError.BadResponse) {
                if (error.code == 400) postPurposeUnknown = true
                throw error
            }
            val userId = userId(alias)
            val keyId = registeredKey(alias)
            val device = PostDevice.current()
            val payload = PostDevice.payload(
                PLATFORM, device.model, device.os, device.appVersion, userId, PostDevice.sha256Hex(raw), challenge,
            )
            val signature = withContext(Dispatchers.IO) { sign(alias, payload) }
            buildJsonObject {
                put("platform", PLATFORM)
                put("app_version", device.appVersion)
                put("device_model", device.model)
                put("os_version", device.os)
                put("key_id", keyId)
                put("challenge", challenge)
                put("attestation", signature)
            }
        } catch (error: Throwable) {
            error.rethrowIfCancellation()
            if (error is DiscourseError.BadResponse && error.code == 404) serverLacksIt = true
            if (BuildConfig.DEBUG) Log.w(TAG, "post device unavailable: $error")
            null
        }

    /**
     * The account's numeric id, which the payload carries so a signature
     * cannot be replayed under another account. The session only keeps the
     * username, so it is asked for once and kept beside the key.
     */
    private suspend fun userId(alias: String): Long {
        prefs.getLong(userIdKey(alias), 0L).takeIf { it > 0 }?.let { return it }
        val id = api.get<ApiUserEnvelope>("api/v1/me").user.id.toLong()
        if (id <= 0) throw DiscourseError.Decoding(IllegalStateException("no user id"))
        prefs.edit { putLong(userIdKey(alias), id) }
        return id
    }

    /**
     * The server no longer knows the key (revoked, or its record was reset):
     * drop it, and the next check-in registers a new one.
     */
    private fun onVerdict(verdict: ApiAttestationVerdict?) {
        if (verdict?.status != VERDICT_KEY_UNKNOWN) return
        val user = api.auth.username?.lowercase() ?: return
        forget(alias(user))
    }

    /** The key id already registered for [alias], registering one first when there is none. */
    private suspend fun registeredKey(alias: String): String {
        val keyStore = keyStore()
        prefs.getString(alias, null)?.let { if (keyStore.containsAlias(alias)) return it }
        if (System.currentTimeMillis() < prefs.getLong(retryKey(alias), 0L)) {
            throw IllegalStateException("key registration backing off")
        }

        // The attestation challenge is sealed into the certificate when the key
        // is made, so a key can be registered only once, to the account whose
        // challenge it carries: hence one key per account.
        val challenge = challenge(PURPOSE_REGISTER)
        val keyId = withContext(Dispatchers.IO) {
            if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
            generate(alias, decodeUrl(challenge))
            sha256Url(keyStore.getCertificate(alias).publicKey.encoded)
        }
        try {
            val chain = withContext(Dispatchers.IO) { keyStore.getCertificateChain(alias).map { encode(it.encoded) } }
            val hint = deviceHint()
            val signature = withContext(Dispatchers.IO) {
                sign(alias, message(PURPOSE_REGISTER, challenge, keyId, hint))
            }
            api.sendRaw(
                "POST",
                "api/v1/app-attest/keys",
                buildJsonObject {
                    put("platform", PLATFORM)
                    put("key_id", keyId)
                    put("challenge", challenge)
                    put("certificate_chain", buildJsonArray { chain.forEach { add(JsonPrimitive(it)) } })
                    put("device_hint", hint)
                    put("signature", signature)
                },
            )
        } catch (error: Throwable) {
            // An unregistered key is useless, and keeping it would skip
            // registration next time.
            forget(alias)
            // A refused device (a chain not rooted at Google, software-only
            // keystore) is refused again tomorrow; making a key and asking
            // every day would only spend the server's registration limit.
            if (error is DiscourseError.BadResponse && error.fault?.type in DEVICE_REFUSED) {
                prefs.edit { putLong(refusedKey(alias), System.currentTimeMillis() + REFUSED_BACKOFF_MS) }
            } else {
                // Anything else (offline, rate-limited, the post's time cap)
                // may pass, but not on the very next post: since posts register
                // too, retrying at once would make a key and spend the server's
                // registration limit on every reply.
                prefs.edit { putLong(retryKey(alias), System.currentTimeMillis() + RETRY_BACKOFF_MS) }
            }
            throw error
        }
        prefs.edit { putString(alias, keyId) }
        return keyId
    }

    private suspend fun challenge(purpose: String): String =
        api.decode<ApiAttestChallenge>(
            api.sendRaw("POST", "api/v1/app-attest/challenge", buildJsonObject { put("purpose", purpose) }),
        ).challenge.ifEmpty { throw DiscourseError.Decoding(IllegalStateException("empty challenge")) }

    private fun generate(alias: String, challenge: ByteArray) {
        fun spec(strongBox: Boolean) = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setAttestationChallenge(challenge)
            .apply { if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setIsStrongBoxBacked(true) }
            .build()

        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE)
        // StrongBox, a separate secure chip, is attested at a higher security
        // level than the TEE; where the chip is absent or refuses, the TEE.
        val strongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        if (strongBox) {
            try {
                generator.initialize(spec(strongBox = true))
                generator.generateKeyPair()
                return
            } catch (_: StrongBoxUnavailableException) {
                // Fall through to the TEE.
            }
        }
        generator.initialize(spec(strongBox = false))
        generator.generateKeyPair()
    }

    private fun sign(alias: String, message: String): String {
        val key = keyStore().getKey(alias, null) as? PrivateKey ?: throw IllegalStateException("no key")
        return Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(message.toByteArray(Charsets.UTF_8))
            encode(sign())
        }
    }

    /**
     * ANDROID_ID, hashed. Since Android 8 it is scoped to our signing key and
     * survives a reinstall or cleared data, which a keystore key does not; the
     * server uses it to tie a fresh key back to a device it has seen before.
     */
    @SuppressLint("HardwareIds")
    private fun deviceHint(): String {
        val id = Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        return sha256Url(id.toByteArray(Charsets.UTF_8))
    }

    private fun forget(alias: String) {
        prefs.edit { remove(alias) }
        runCatching { keyStore().deleteEntry(alias) }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    companion object {
        private const val TAG = "AppAttestation"
        private const val PREFS = "app_attest"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val PLATFORM = "android"
        const val PURPOSE_REGISTER = "register"
        const val PURPOSE_CHECKIN = "checkin"
        const val PURPOSE_POST = "post"
        private const val VERDICT_KEY_UNKNOWN = "key_unknown"
        private val DEVICE_REFUSED = setOf("invalid_attestation", "attestation_untrusted")
        private const val REFUSED_BACKOFF_MS = 7L * 24 * 60 * 60 * 1000
        private const val RETRY_BACKOFF_MS = 60L * 60 * 1000
        private const val POST_PROOF_TIMEOUT_MS = 8_000L

        private fun refusedKey(alias: String) = "$alias.refusedUntil"

        private fun retryKey(alias: String) = "$alias.registerRetryAt"

        private fun userIdKey(alias: String) = "$alias.userId"

        /** The usernames stay out of the keystore's alias list. */
        fun alias(user: String): String = "nodeloc.attest." + sha256Url(user.toByteArray(Charsets.UTF_8)).take(22)

        /**
         * What gets signed. The purpose keeps a check-in signature from being
         * replayed as a registration and back; the server rebuilds the same
         * string, so its exact form is part of the protocol.
         */
        fun message(purpose: String, challenge: String, vararg extra: String): String =
            (listOf("nodeloc-attest", "v1", purpose, challenge) + extra).joinToString(":")

        fun sha256Url(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))

        private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

        private fun decodeUrl(text: String): ByteArray = Base64.getUrlDecoder().decode(text)
    }
}

@Serializable
data class ApiAttestChallenge(val challenge: String = "", val expiresAt: String? = null)

/** How the server judged the proof sent with a check-in; absent when none was sent. */
@Serializable
data class ApiAttestationVerdict(val status: String? = null)
