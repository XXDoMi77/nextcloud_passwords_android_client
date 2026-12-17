package com.dominikdomotor.nextcloudpasswords.passkeys

import com.google.gson.JsonParser
import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebAuthnTest {
    private val creation =
        """
        {"rp":{"id":"example.org","name":"Example"},
         "user":{"id":"dXNlci0x","name":"erin@example.org","displayName":"Erin"},
         "challenge":"Y2hhbGxlbmdl",
         "pubKeyCredParams":[{"type":"public-key","alg":-7},{"type":"public-key","alg":-257}],
         "excludeCredentials":[{"type":"public-key","id":"b2xk"}],
         "authenticatorSelection":{"userVerification":"required","residentKey":"required"}}
        """

    @Test
    fun `a creation request is read`() {
        val options = WebAuthn.parseCreation(creation)!!
        assertEquals("example.org", options.rpId)
        assertEquals("dXNlci0x", options.userHandle)
        assertEquals("erin@example.org", options.userName)
        assertEquals(listOf(-7, -257), options.algorithms)
        assertEquals(listOf("b2xk"), options.excluded)
        assertEquals(WebAuthn.REQUIRED, options.userVerification)
    }

    @Test
    fun `a request without a site id takes the page's host`() {
        val json = """{"rp":{"name":"x"},"user":{"id":"YQ","name":"a"},"challenge":"Yg","pubKeyCredParams":[]}"""
        assertEquals("login.example.org", WebAuthn.parseCreation(json, "login.example.org")!!.rpId)
        assertNull(WebAuthn.parseCreation(json))
        assertEquals("example.org", WebAuthn.parseRequest("""{"challenge":"Yg"}""", "example.org")!!.rpId)
    }

    @Test
    fun `something that is not a request is refused, not thrown on`() {
        assertNull(WebAuthn.parseCreation("not json"))
        assertNull(WebAuthn.parseCreation("""{"rp":{"id":"a"}}"""))
        assertNull(WebAuthn.parseRequest("""{"rpId":"a"}"""))
    }

    @Test
    fun `a sign-in request is read`() {
        val options =
            WebAuthn.parseRequest(
                """{"rpId":"example.org","challenge":"Yw","allowCredentials":[{"type":"public-key","id":"aWQ"}]}"""
            )!!
        assertEquals(listOf("aWQ"), options.allowed)
        assertEquals(WebAuthn.PREFERRED, options.userVerification)
    }

    @Test
    fun `sign-in data is the site's hash, the flags and a zero counter`() {
        val data = WebAuthn.authenticatorData("example.org", userVerified = true)
        assertEquals(37, data.size)
        assertArrayEquals(WebAuthn.sha256("example.org".toByteArray()), data.copyOfRange(0, 32))
        // Present, verified, backup eligible, backed up.
        assertEquals(0x1D, data[32].toInt())
        assertArrayEquals(ByteArray(4), data.copyOfRange(33, 37))
        assertEquals(0x19, WebAuthn.authenticatorData("example.org", userVerified = false)[32].toInt())
    }

    @Test
    fun `creation data carries the id and the key where a site looks for them`() {
        val credential = WebAuthn.newCredential()
        val data = WebAuthn.authenticatorData("example.org", userVerified = true, attested = credential)
        assertEquals(0x5D, data[32].toInt())
        assertArrayEquals(ByteArray(16), data.copyOfRange(37, 53))
        assertEquals(32, (data[53].toInt() shl 8) or data[54].toInt())
        assertArrayEquals(credential.id, data.copyOfRange(55, 87))
        val cose = data.copyOfRange(87, data.size)
        assertEquals(77, cose.size)
        assertArrayEquals(WebAuthn.coseKey(credential.keys.public as ECPublicKey), cose)
        // The coordinates sit after their ten and three byte headers, each 32 bytes whatever the number's size.
        val key = credential.keys.public as ECPublicKey
        assertEquals(key.w.affineX, java.math.BigInteger(1, cose.copyOfRange(10, 42)))
        assertEquals(key.w.affineY, java.math.BigInteger(1, cose.copyOfRange(45, 77)))
    }

    @Test
    fun `coordinates are 32 bytes for every key`() {
        repeat(300) { assertEquals(77, WebAuthn.coseKey(WebAuthn.newCredential().keys.public as ECPublicKey).size) }
    }

    @Test
    fun `the attestation object is a three-entry map ending in the data`() {
        val data = WebAuthn.authenticatorData("example.org", true, WebAuthn.newCredential())
        val wrapped = WebAuthn.attestationObject(data)
        assertEquals(0xA3, wrapped[0].toInt() and 0xFF)
        val text = String(wrapped, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("\u00A3cfmtdnonegattStmt\u00A0hauthData"))
        // 164 bytes of data need the one-byte length form.
        assertEquals(164, data.size)
        assertEquals(0x58, wrapped[28].toInt())
        assertEquals(164, wrapped[29].toInt() and 0xFF)
        assertArrayEquals(data, wrapped.copyOfRange(30, wrapped.size))
    }

    @Test
    fun `a registration answer holds what was made, and its key is the one that signs`() {
        val credential = WebAuthn.newCredential()
        val data = WebAuthn.authenticatorData("example.org", true, credential)
        val client = WebAuthn.clientData(WebAuthn.CREATE, "Y2hhbGxlbmdl", "https://example.org", null)
        val answer = JsonParser.parseString(WebAuthn.registrationResponse(credential, data, client)).asJsonObject
        assertEquals(WebAuthn.encode(credential.id), answer.get("id").asString)
        assertEquals(answer.get("id"), answer.get("rawId"))
        val response = answer.getAsJsonObject("response")
        assertEquals(-7, response.get("publicKeyAlgorithm").asInt)
        assertArrayEquals(data, WebAuthn.decode(response.get("authenticatorData").asString))

        val public =
            KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(WebAuthn.decode(response.get("publicKey").asString)))
        val signInData = WebAuthn.authenticatorData("example.org", true)
        val hash = WebAuthn.sha256(WebAuthn.clientData(WebAuthn.GET, "bmV4dA", "https://example.org", null))
        val signature = WebAuthn.sign(credential.keys.private.encoded, signInData, hash)
        val verifier =
            Signature.getInstance("SHA256withECDSA").apply {
                initVerify(public)
                update(signInData)
                update(hash)
            }
        assertTrue("The signature does not verify with the registered key.", verifier.verify(signature))
    }

    @Test
    fun `client data written for an app names the app`() {
        val json =
            JsonParser.parseString(
                    String(WebAuthn.clientData(WebAuthn.GET, "Yw", "android:apk-key-hash:abc", "org.example.app"))
                )
                .asJsonObject
        assertEquals("webauthn.get", json.get("type").asString)
        assertEquals("Yw", json.get("challenge").asString)
        assertEquals("android:apk-key-hash:abc", json.get("origin").asString)
        assertEquals("org.example.app", json.get("androidPackageName").asString)
    }

    @Test
    fun `a sign-in answer carries the user the passkey belongs to`() {
        val answer =
            JsonParser.parseString(
                    WebAuthn.assertionResponse("aWQ", "dXNlci0x", byteArrayOf(1), byteArrayOf(2), byteArrayOf(3))
                )
                .asJsonObject
        assertEquals("aWQ", answer.get("id").asString)
        assertEquals("dXNlci0x", answer.getAsJsonObject("response").get("userHandle").asString)
        assertEquals("Aw", answer.getAsJsonObject("response").get("signature").asString)
    }

    @Test
    fun `base64url round trips with or without padding`() {
        val bytes = byteArrayOf(-1, -2, -3, 0, 62, 63)
        assertArrayEquals(bytes, WebAuthn.decode(WebAuthn.encode(bytes)))
        assertArrayEquals("a".toByteArray(), WebAuthn.decode("YQ=="))
    }
}
