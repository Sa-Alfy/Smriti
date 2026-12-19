package dev.smriti.app.domain

import java.io.InputStream
import java.security.MessageDigest

/** Streaming SHA-256 helpers. Original bytes are never modified. */
internal object Sha256 {
    private const val BUFFER_SIZE = 64 * 1024
    private val HEX = "0123456789abcdef".toCharArray()

    fun hash(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read > 0) digest.update(buffer, 0, read)
        }
        return toHex(digest.digest())
    }

    fun hash(bytes: ByteArray): String =
        toHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun hash(text: String): String = hash(text.toByteArray(Charsets.UTF_8))

    fun isValid(value: String): Boolean =
        value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }

    /**
     * Deterministic idempotency key from DESIGN.md §8:
     * sha256(asset_sha256 + ":" + kind + ":" + channel_key)
     */
    fun idempotencyKey(assetSha256: String, kind: String, channelKey: String): String {
        require(isValid(assetSha256)) { "assetSha256 must be 64 lowercase hex chars" }
        require(kind.isNotBlank()) { "kind must not be blank" }
        require(channelKey.isNotBlank()) { "channelKey must not be blank" }
        return hash("$assetSha256:$kind:$channelKey")
    }

    private fun toHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        bytes.forEachIndexed { i, b ->
            val v = b.toInt() and 0xff
            out[i * 2] = HEX[v ushr 4]
            out[i * 2 + 1] = HEX[v and 0x0f]
        }
        return String(out)
    }
}
