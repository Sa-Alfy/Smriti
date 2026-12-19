package dev.smriti.app.domain

/**
 * Phase 1 plaintext caption manifest (DESIGN.md §5).
 *
 * Serialized as one compact JSON object so it stays machine-parseable and
 * readable in the official Telegram app. No JSON library is pulled in for
 * this flat, fixed schema; [parse] rejects anything outside it.
 */
internal data class CaptionManifest(
    val version: Int = CURRENT_VERSION,
    val id: String,
    val sha256: String,
    val bytes: Long,
    val name: String,
    val mime: String,
    val takenAt: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val kind: String,
    val pairRef: String? = null,
) {
    init {
        require(version == CURRENT_VERSION) { "unsupported manifest version: $version" }
        require(id.isNotBlank()) { "id must not be blank" }
        require(Sha256.isValid(sha256)) { "sha256 must be 64 lowercase hex chars" }
        require(bytes >= 0) { "bytes must be >= 0" }
        require(name.isNotBlank()) { "name must not be blank" }
        require(mime.isNotBlank()) { "mime must not be blank" }
        require(kind == KIND_ORIGINAL || kind == KIND_DISPLAY) { "kind must be original|display" }
        require(width == null || width > 0) { "width must be > 0" }
        require(height == null || height > 0) { "height must be > 0" }
    }

    fun format(): String = buildString {
        append('{')
        field("v", version.toString(), raw = true)
        field("id", id)
        field("sha256", sha256)
        field("bytes", bytes.toString(), raw = true)
        field("name", name)
        field("mime", mime)
        takenAt?.let { field("taken_at", it) }
        width?.let { field("w", it.toString(), raw = true) }
        height?.let { field("h", it.toString(), raw = true) }
        field("kind", kind)
        pairRef?.let { field("pair_ref", it) }
        append('}')
    }

    private fun StringBuilder.field(key: String, value: String, raw: Boolean = false) {
        if (length > 1) append(',')
        append('"').append(key).append("\":")
        if (raw) append(value) else append('"').append(escape(value)).append('"')
    }

    companion object {
        const val CURRENT_VERSION = 1
        const val KIND_ORIGINAL = "original"
        const val KIND_DISPLAY = "display"

        private fun escape(value: String): String = buildString {
            for (c in value) when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
        }

        /** Parses a manifest produced by [format]. Throws on malformed input. */
        fun parse(text: String): CaptionManifest {
            val fields = FlatJsonParser(text.trim()).parseObject()
            fun str(key: String): String? = fields[key] as? String
            fun num(key: String): Long? = fields[key] as? Long
            return CaptionManifest(
                version = num("v")?.toInt() ?: error("missing v"),
                id = str("id") ?: error("missing id"),
                sha256 = str("sha256") ?: error("missing sha256"),
                bytes = num("bytes") ?: error("missing bytes"),
                name = str("name") ?: error("missing name"),
                mime = str("mime") ?: error("missing mime"),
                takenAt = str("taken_at"),
                width = num("w")?.toInt(),
                height = num("h")?.toInt(),
                kind = str("kind") ?: error("missing kind"),
                pairRef = str("pair_ref"),
            )
        }
    }
}

/** Minimal parser for a flat JSON object of string/integer/null values. */
private class FlatJsonParser(private val text: String) {
    private var pos = 0

    fun parseObject(): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        expect('{')
        skipWs()
        if (peek() == '}') {
            pos++
            return finish(out)
        }
        while (true) {
            val key = parseString()
            expect(':')
            out[key] = parseValue()
            skipWs()
            when (next()) {
                ',' -> continue
                '}' -> return finish(out)
                else -> error("expected , or } at $pos")
            }
        }
    }

    private fun finish(out: Map<String, Any?>): Map<String, Any?> {
        skipWs()
        require(pos == text.length) { "trailing characters at $pos" }
        return out
    }

    private fun parseValue(): Any? {
        skipWs()
        return when {
            peek() == '"' -> parseString()
            text.startsWith("null", pos) -> {
                pos += 4
                null
            }
            else -> parseNumber()
        }
    }

    private fun parseNumber(): Long {
        val start = pos
        if (peek() == '-') pos++
        while (pos < text.length && text[pos].isDigit()) pos++
        require(pos > start) { "expected value at $pos" }
        return text.substring(start, pos).toLong()
    }

    private fun parseString(): String {
        skipWs()
        expect('"')
        val out = StringBuilder()
        while (pos < text.length) {
            when (val c = text[pos++]) {
                '"' -> return out.toString()
                '\\' -> {
                    require(pos < text.length) { "dangling escape" }
                    when (val e = text[pos++]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'u' -> {
                            require(pos + 4 <= text.length) { "bad unicode escape" }
                            out.append(text.substring(pos, pos + 4).toInt(16).toChar())
                            pos += 4
                        }
                        else -> error("bad escape: \\$e")
                    }
                }
                else -> out.append(c)
            }
        }
        error("unterminated string")
    }

    private fun peek(): Char {
        require(pos < text.length) { "unexpected end of input" }
        return text[pos]
    }

    private fun next(): Char {
        skipWs()
        require(pos < text.length) { "unexpected end of input" }
        return text[pos++]
    }

    private fun expect(c: Char) {
        skipWs()
        require(pos < text.length && text[pos] == c) { "expected $c at $pos" }
        pos++
    }

    private fun skipWs() {
        while (pos < text.length && text[pos].isWhitespace()) pos++
    }
}
