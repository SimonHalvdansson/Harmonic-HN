package com.simon.harmonichackernews.network

import okio.ByteString.Companion.encodeUtf8
import okio.HashingSink
import okio.blackholeSink
import okio.buffer
import okio.use

/** Hash the same UTF-8 bytes as the raw cache, without retaining a second copy of a thread. */
object StableHash {
    private const val CHUNK_SIZE = 8192
    // Okio writes '?' for unpaired surrogates. Some Kotlin targets use a different replacement.
    private val canUseOkioUtf8 = "\uD800".encodeToByteArray().contentEquals(byteArrayOf('?'.code.toByte()))

    fun sha256Hex(value: String): String {
        if (value.length <= CHUNK_SIZE && canUseOkioUtf8) return value.encodeUtf8().sha256().hex()

        val digest = HashingSink.sha256(blackholeSink())
        digest.buffer().use { sink ->
            var start = 0
            while (start < value.length) {
                var end = start + minOf(CHUNK_SIZE, value.length - start)
                // Never split a supplementary code point across two UTF-8 writes.
                if (end < value.length && value[end - 1].isHighSurrogate()) end--
                if (canUseOkioUtf8) sink.writeUtf8(value, start, end)
                else sink.write(value.encodeToByteArray(start, end))
                start = end
            }
        }
        return digest.hash.hex()
    }
}
