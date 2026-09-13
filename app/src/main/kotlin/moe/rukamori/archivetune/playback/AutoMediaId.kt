/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

/**
 * Encoding for the slash-delimited media ids used by the Android Auto browse tree.
 *
 * Song identifiers are not opaque: local songs are identified by their MediaStore URI, for example
 * `content://media/external/audio/media/12`. Embedding such an identifier verbatim would split it
 * across several path segments and truncate it to `content:` when parsed, which made local songs
 * impossible to resolve. Dynamic identifiers are therefore percent-encoded.
 *
 * Identifiers that need no escaping, such as YouTube video ids, are unchanged, so media ids created
 * by older versions still resolve.
 */
object AutoMediaId {
    private const val UNRESERVED = "-_.!~*'()"
    private val HEX_DIGITS = "0123456789ABCDEF".toCharArray()

    fun encode(value: String): String {
        if (value.none(::requiresEscaping)) return value

        val encoded = StringBuilder(value.length + ESCAPE_HEADROOM)
        value.toByteArray(Charsets.UTF_8).forEach { byte ->
            val character = (byte.toInt() and 0xFF).toChar()
            if (!requiresEscaping(character)) {
                encoded.append(character)
            } else {
                encoded
                    .append('%')
                    .append(HEX_DIGITS[(byte.toInt() and 0xFF) shr 4])
                    .append(HEX_DIGITS[byte.toInt() and 0x0F])
            }
        }
        return encoded.toString()
    }

    fun decode(value: String): String {
        if (!value.contains('%')) return value

        val decoded = java.io.ByteArrayOutputStream(value.length)
        var index = 0
        while (index < value.length) {
            val character = value[index]
            val high = value.getOrNull(index + 1)?.digitToIntOrNull(radix = 16)
            val low = value.getOrNull(index + 2)?.digitToIntOrNull(radix = 16)
            if (character == '%' && high != null && low != null) {
                decoded.write((high shl 4) or low)
                index += 3
            } else {
                decoded.write(character.toString().toByteArray(Charsets.UTF_8))
                index++
            }
        }
        return decoded.toString(Charsets.UTF_8.name())
    }

    fun segments(mediaId: String): List<String> = mediaId.split('/').filter { it.isNotBlank() }

    /** Returns the decoded identifier stored in [index] of a browse path, if present. */
    fun songId(
        mediaId: String,
        index: Int,
    ): String? = segments(mediaId).getOrNull(index)?.let(::decode)

    private fun requiresEscaping(character: Char): Boolean =
        !(character.isLetterOrDigit() && character.code < ASCII_LIMIT) && character !in UNRESERVED

    private const val ASCII_LIMIT = 128
    private const val ESCAPE_HEADROOM = 16
}
