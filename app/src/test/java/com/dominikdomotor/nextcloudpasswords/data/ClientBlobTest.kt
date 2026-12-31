package com.dominikdomotor.nextcloudpasswords.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientBlobTest {
    /** Long and varied enough to need several pieces once compressed. */
    private val json =
        """{"words":["größe","passwort"],"numbers":[${(1..600).joinToString(",") { (it * 7919L * it % 100_003).toString() }}]}"""

    /** Stands in for the account's key: not secret, but what comes out is not what went in. */
    private val seal = ClientBlob.Seal("key-1") { bytes -> ByteArray(bytes.size) { (bytes[it].toInt() xor 0x5a).toByte() } }
    private val open = { keyId: String, bytes: ByteArray -> if (keyId == "key-1") seal.seal(bytes) else null }

    @Test
    fun `a document survives the trip, in pieces that fit the store`() {
        val packed = ClientBlob.pack(json)
        assertTrue(packed.pieces.size > 2)
        val stored = packed.named("client.npac.test")
        assertTrue(stored.all { (name, value) -> name.length <= 48 && value.length <= 128 })
        assertEquals(packed.header, ClientBlob.Header.parse(stored["client.npac.test"]))
        assertEquals(json, ClientBlob.unpack(packed.header, packed.pieces))
    }

    @Test
    fun `a sealed document names its key and is only read with it`() {
        val packed = ClientBlob.pack(json, seal)
        assertEquals("key-1", ClientBlob.Header.parse(packed.header.toString())?.keyId)
        assertNotEquals(ClientBlob.pack(json).pieces, packed.pieces)
        assertEquals(json, ClientBlob.unpack(packed.header, packed.pieces, open))
        assertNull(ClientBlob.unpack(packed.header, packed.pieces))
        assertNull(ClientBlob.unpack(packed.header.copy(keyId = "other"), packed.pieces, open))
    }

    @Test
    fun `pieces that do not belong to the header are not read`() {
        val packed = ClientBlob.pack(json)
        assertNull(ClientBlob.unpack(packed.header, packed.pieces.dropLast(1) + null))
        assertNull(ClientBlob.unpack(packed.header, packed.pieces.reversed()))
        assertNull(ClientBlob.unpack(packed.header, ClientBlob.pack("$json ").pieces))
    }

    @Test
    fun `a header of another version is not a header`() {
        assertNull(ClientBlob.Header.parse("9:1:abc"))
        assertNull(ClientBlob.Header.parse("1:8"))
        assertNull(ClientBlob.Header.parse(null))
        assertEquals(ClientBlob.Header(3, "abc"), ClientBlob.Header.parse("1:3:abc"))
    }
}
