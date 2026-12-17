package com.dominikdomotor.nextcloudpasswords.passkeys

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/**
 * The part of WebAuthn an authenticator does: making a key for a site, and signing the site's challenge with it.
 *
 * Nothing here touches Android, so every byte of it can be checked in a plain unit test. That matters more than
 * usual: a site says nothing about what was wrong with a response it rejects.
 *
 * Only ES256 is offered. Every site has to accept it, and one algorithm is one thing to get right.
 */
object WebAuthn {
    const val ES256 = -7
    const val CREDENTIAL_ID_BYTES = 32

    /** What a site asks for when it wants a new passkey. */
    data class CreationOptions(
        val rpId: String,
        val rpName: String,
        val userHandle: String,
        val userName: String,
        val userDisplayName: String,
        val challenge: String,
        val algorithms: List<Int>,
        val excluded: List<String>,
        val userVerification: String,
    )

    /** What a site asks for when it wants a sign-in with an existing passkey. */
    data class RequestOptions(
        val rpId: String,
        val challenge: String,
        val allowed: List<String>,
        val userVerification: String,
    )

    /** A new key pair and the id the site will know it by. */
    class NewCredential(val id: ByteArray, val keys: KeyPair)

    /** @param fallbackRpId the host of the calling page, which is the site's id when the request names none */
    fun parseCreation(json: String, fallbackRpId: String? = null): CreationOptions? = runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        val rp = root.getAsJsonObject("rp")
        val user = root.getAsJsonObject("user")
        CreationOptions(
            rpId = rp.string("id") ?: fallbackRpId ?: return null,
            rpName = rp.string("name").orEmpty(),
            userHandle = user.string("id") ?: return null,
            userName = user.string("name").orEmpty(),
            userDisplayName = user.string("displayName").orEmpty(),
            challenge = root.string("challenge") ?: return null,
            algorithms =
                root.array("pubKeyCredParams").mapNotNull { it.asJsonObject.get("alg")?.asInt },
            excluded = root.array("excludeCredentials").mapNotNull { it.asJsonObject.string("id") },
            userVerification =
                root.getAsJsonObject("authenticatorSelection")?.string("userVerification") ?: PREFERRED,
        )
    }.getOrNull()

    fun parseRequest(json: String, fallbackRpId: String? = null): RequestOptions? = runCatching {
        val root = JsonParser.parseString(json).asJsonObject
        RequestOptions(
            rpId = root.string("rpId") ?: fallbackRpId ?: return null,
            challenge = root.string("challenge") ?: return null,
            allowed = root.array("allowCredentials").mapNotNull { it.asJsonObject.string("id") },
            userVerification = root.string("userVerification") ?: PREFERRED,
        )
    }.getOrNull()

    fun newCredential(random: SecureRandom = SecureRandom()): NewCredential {
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }
        return NewCredential(ByteArray(CREDENTIAL_ID_BYTES).also(random::nextBytes), keys.generateKeyPair())
    }

    /**
     * The authenticator data: which site, what was checked, and for a new passkey the key itself.
     *
     * The two backup flags are set from the first day. A passkey kept in a password manager is one that can be
     * copied to another device, and a site is allowed to refuse a passkey whose "can be backed up" flag changes
     * later, so it cannot start out as device-bound and become synced.
     *
     * The counter stays at zero, which is what tells a site not to expect one: a counter cannot be kept in step
     * across devices.
     */
    fun authenticatorData(rpId: String, userVerified: Boolean, attested: NewCredential? = null): ByteArray {
        var flags = FLAG_USER_PRESENT or FLAG_BACKUP_ELIGIBLE or FLAG_BACKED_UP
        if (userVerified) flags = flags or FLAG_USER_VERIFIED
        if (attested != null) flags = flags or FLAG_ATTESTED_CREDENTIAL
        return ByteArrayOutputStream()
            .apply {
                write(sha256(rpId.toByteArray()))
                write(flags)
                write(ByteArray(COUNTER_BYTES))
                if (attested != null) {
                    write(ByteArray(AAGUID_BYTES))
                    write(ByteBuffer.allocate(2).putShort(attested.id.size.toShort()).array())
                    write(attested.id)
                    write(coseKey(attested.keys.public as ECPublicKey))
                }
            }
            .toByteArray()
    }

    /** The public key the way WebAuthn wants it: a COSE map of key type, algorithm, curve and the two coordinates. */
    fun coseKey(key: ECPublicKey): ByteArray =
        ByteArrayOutputStream()
            .apply {
                write(byteArrayOf(0xA5.toByte(), 0x01, 0x02, 0x03, 0x26, 0x20, 0x01, 0x21, 0x58, 0x20))
                write(coordinate(key.w.affineX))
                write(byteArrayOf(0x22, 0x58, 0x20))
                write(coordinate(key.w.affineY))
            }
            .toByteArray()

    /** The authenticator data wrapped with an empty attestation: this authenticator vouches for nothing but itself. */
    fun attestationObject(authenticatorData: ByteArray): ByteArray =
        ByteArrayOutputStream()
            .apply {
                write(0xA3)
                write(cborText("fmt"))
                write(cborText("none"))
                write(cborText("attStmt"))
                write(0xA0)
                write(cborText("authData"))
                write(cborBytesHeader(authenticatorData.size))
                write(authenticatorData)
            }
            .toByteArray()

    /**
     * What the client says it did, for a caller that leaves saying it to the authenticator.
     *
     * A browser writes this itself and hands over only its hash. An app does not, and then the origin written
     * here is the app's signing certificate, which the site has to know for the sign-in to be accepted.
     */
    fun clientData(type: String, challenge: String, origin: String, packageName: String?): ByteArray =
        JsonObject()
            .apply {
                addProperty("type", type)
                addProperty("challenge", challenge)
                addProperty("origin", origin)
                addProperty("crossOrigin", false)
                if (packageName != null) addProperty("androidPackageName", packageName)
            }
            .toString()
            .toByteArray()

    fun registrationResponse(
        credential: NewCredential,
        authenticatorData: ByteArray,
        clientDataJson: ByteArray,
    ): String =
        JsonObject()
            .apply {
                addProperty("id", encode(credential.id))
                addProperty("rawId", encode(credential.id))
                addProperty("type", "public-key")
                addProperty("authenticatorAttachment", "platform")
                add(
                    "response",
                    JsonObject().apply {
                        addProperty("clientDataJSON", encode(clientDataJson))
                        addProperty("attestationObject", encode(attestationObject(authenticatorData)))
                        addProperty("authenticatorData", encode(authenticatorData))
                        addProperty("publicKeyAlgorithm", ES256)
                        addProperty("publicKey", encode(credential.keys.public.encoded))
                        add("transports", JsonArray().apply { add("internal") })
                    },
                )
                add(
                    "clientExtensionResults",
                    JsonObject().apply { add("credProps", JsonObject().apply { addProperty("rk", true) }) },
                )
            }
            .toString()

    fun assertionResponse(
        credentialId: String,
        userHandle: String,
        authenticatorData: ByteArray,
        clientDataJson: ByteArray,
        signature: ByteArray,
    ): String =
        JsonObject()
            .apply {
                addProperty("id", credentialId)
                addProperty("rawId", credentialId)
                addProperty("type", "public-key")
                addProperty("authenticatorAttachment", "platform")
                add(
                    "response",
                    JsonObject().apply {
                        addProperty("clientDataJSON", encode(clientDataJson))
                        addProperty("authenticatorData", encode(authenticatorData))
                        addProperty("signature", encode(signature))
                        addProperty("userHandle", userHandle)
                    },
                )
                add("clientExtensionResults", JsonObject())
            }
            .toString()

    /** Signs what a site checks a sign-in by: the authenticator data followed by the hash of the client data. */
    fun sign(privateKeyPkcs8: ByteArray, authenticatorData: ByteArray, clientDataHash: ByteArray): ByteArray {
        val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(privateKeyPkcs8))
        return Signature.getInstance("SHA256withECDSA")
            .apply {
                initSign(key)
                update(authenticatorData)
                update(clientDataHash)
            }
            .sign()
    }

    fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun decode(text: String): ByteArray = Base64.getUrlDecoder().decode(text.trimEnd('='))

    /** A coordinate as exactly 32 bytes: a BigInteger gives 33 with a sign byte, or fewer when it starts with zeros. */
    private fun coordinate(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        return ByteArray(COORDINATE_BYTES).also { out ->
            val length = minOf(raw.size, COORDINATE_BYTES)
            System.arraycopy(raw, raw.size - length, out, COORDINATE_BYTES - length, length)
        }
    }

    private fun cborText(text: String): ByteArray = byteArrayOf((0x60 + text.length).toByte()) + text.toByteArray()

    private fun cborBytesHeader(length: Int): ByteArray =
        when {
            length < 24 -> byteArrayOf((0x40 + length).toByte())
            length < 256 -> byteArrayOf(0x58, length.toByte())
            else -> byteArrayOf(0x59, (length shr 8).toByte(), length.toByte())
        }

    private fun JsonObject.string(name: String): String? = get(name)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.array(name: String): JsonArray = getAsJsonArray(name) ?: JsonArray()

    const val CREATE = "webauthn.create"
    const val GET = "webauthn.get"
    const val REQUIRED = "required"
    const val PREFERRED = "preferred"

    const val FLAG_USER_PRESENT = 0x01
    const val FLAG_USER_VERIFIED = 0x04
    const val FLAG_BACKUP_ELIGIBLE = 0x08
    const val FLAG_BACKED_UP = 0x10
    const val FLAG_ATTESTED_CREDENTIAL = 0x40

    private const val COUNTER_BYTES = 4
    private const val AAGUID_BYTES = 16
    private const val COORDINATE_BYTES = 32
}
