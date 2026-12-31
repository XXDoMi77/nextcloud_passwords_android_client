package com.dominikdomotor.nextcloudpasswords.data

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Something this app keeps for itself on the server, cut to fit the place it is kept in.
 *
 * The Passwords app has a store for client settings that holds short strings by name, 128 characters a value. A
 * document goes in as its JSON, compressed, cut into numbered pieces, beside a header that says how many pieces
 * there are and carries a checksum of them, so pieces of a copy another device is in the middle of writing are
 * not taken for a document.
 *
 * That store is not end-to-end encrypted. A document that must not be readable there is sealed with the
 * account's key before it is cut up, and its header names the key.
 */
object ClientBlob {
    private const val VERSION = "1"

    /** Under the store's 128 for a value, with room to spare. */
    private const val PIECE = 120

    /** What the header of a stored document says about it. [keyId] is empty for one that is not sealed. */
    data class Header(val count: Int, val checksum: String, val keyId: String = "") {
        val sealed: Boolean
            get() = keyId.isNotEmpty()

        override fun toString(): String = listOf(VERSION, count.toString(), checksum, keyId).joinToString(":").trimEnd(':')

        /** The names the pieces are stored under, beside the header at [prefix]. */
        fun pieceNames(prefix: String): List<String> = (0 until count).map { "$prefix.$it" }

        companion object {
            /** Null for a header of a version to come, or one that is not a header at all. */
            fun parse(text: String?): Header? {
                val parts = text?.split(":") ?: return null
                val count = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it >= 0 }
                val checksum = parts.getOrNull(2)
                if (parts.first() != VERSION || count == null || checksum == null) return null
                return Header(count, checksum, parts.getOrNull(3).orEmpty())
            }
        }
    }

    /** Seals with the key named [keyId]. */
    class Seal(val keyId: String, val seal: (ByteArray) -> ByteArray)

    data class Packed(val header: Header, val pieces: List<String>) {
        /** Everything to store, by name. */
        fun named(prefix: String): Map<String, String> =
            mapOf(prefix to header.toString()) + header.pieceNames(prefix).zip(pieces)
    }

    fun pack(json: String, seal: Seal? = null): Packed {
        val compressed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(json.toByteArray()) } }
        val bytes = compressed.toByteArray().let { seal?.seal?.invoke(it) ?: it }
        val pieces = Base64.getEncoder().encodeToString(bytes).chunked(PIECE)
        return Packed(Header(pieces.size, checksum(pieces), seal?.keyId.orEmpty()), pieces)
    }

    /**
     * The JSON back out of [pieces], or null when it cannot be had: pieces missing or not matching the header,
     * which is a document another device is in the middle of writing, or a seal that [open] cannot undo.
     */
    fun unpack(header: Header, pieces: List<String?>, open: ((keyId: String, ByteArray) -> ByteArray?)? = null): String? {
        val whole = pieces.map { it ?: return null }
        if (whole.size != header.count || checksum(whole) != header.checksum) return null
        return runCatching {
                val stored = Base64.getDecoder().decode(whole.joinToString(""))
                val compressed = if (header.sealed) open?.invoke(header.keyId, stored) ?: return null else stored
                GZIPInputStream(compressed.inputStream()).use { it.readBytes().decodeToString() }
            }
            .getOrNull()
    }

    private fun checksum(pieces: List<String>): String =
        CRC32().also { crc -> pieces.forEach { crc.update(it.toByteArray()) } }.value.toString(HEX)

    private const val HEX = 16
}
