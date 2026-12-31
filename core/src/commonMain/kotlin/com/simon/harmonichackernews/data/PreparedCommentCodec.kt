package com.simon.harmonichackernews.data

import com.simon.harmonichackernews.platform.Crc32
import com.simon.harmonichackernews.platform.KotlinCrc32

/** FlatBuffers with a format byte and a CRC-32 checksum of the payload. */
object PreparedCommentCodec {
    private const val ENVELOPE_SIZE = 5
    // Retired IDs 0 and 1 trigger a rebuild from the retained story response.
    private const val FLATBUFFERS_ID: Byte = 2

    fun encode(
        thread: PreparedCommentThread,
        crc32: Crc32 = KotlinCrc32,
    ): ByteArray {
        require(thread.sourceDigest.length == 64) { "Prepared cache requires a source digest" }
        val payload = PreparedCommentFlatBuffer.encode(thread)
        val checksum = crc32.compute(payload, 0)
        return ByteArray(payload.size + ENVELOPE_SIZE).also { result ->
            result[0] = FLATBUFFERS_ID
            repeat(4) { result[it + 1] = (checksum ushr (it * 8)).toByte() }
            payload.copyInto(result, ENVELOPE_SIZE)
        }
    }

    fun decode(bytes: ByteArray, crc32: Crc32 = KotlinCrc32): PreparedCommentThread? = runCatching {
        if (bytes.size < ENVELOPE_SIZE || bytes[0] != FLATBUFFERS_ID) return null
        var checksum = 0
        repeat(4) { checksum = checksum or ((bytes[it + 1].toInt() and 255) shl (it * 8)) }
        if (checksum != crc32.compute(bytes, ENVELOPE_SIZE)) return null
        PreparedCommentFlatBuffer.decode(bytes, ENVELOPE_SIZE).takeIf { it.isCompatible() }
    }.getOrNull()
}
