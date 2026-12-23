/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import java.text.Normalizer
import java.util.Locale

private val BracketedSegment = Regex("""[(\[【「]([^)\]】」]*)[)\]】」]""")
private val PipedSuffix = Regex("""\s+[|｜]\s+(.*)$""")
private val VideoMarker =
    Regex(
        """\b(official|video|audio|lyrics?|visuali[sz]er|mv|m/v|4k|hd|hq|remaster(ed)?)\b""",
        RegexOption.IGNORE_CASE,
    )
private val GuestMarker = Regex("""^\s*(feat\.?|ft\.?|featuring|with)\s""", RegexOption.IGNORE_CASE)
private val SingleQuotes = Regex("""[‘’‛′]""")
private val DoubleQuotes = Regex("""[“”„″]""")
private val Whitespace = Regex("""\s+""")

internal val TitleArtistSeparator = Regex("""\s[-–—]\s""")

/** This title without additions such as "(Official Music Video)". */
internal fun String.withoutVideoMarkers(): String =
    replace(BracketedSegment) { match ->
        if (VideoMarker.containsMatchIn(match.groupValues[1])) " " else match.value
    }.replace(PipedSuffix) { match ->
        if (VideoMarker.containsMatchIn(match.groupValues[1])) "" else match.value
    }.replace(Whitespace, " ")
        .trim()

/** This title without additions such as "(feat. Someone)". */
internal fun String.withoutGuests(): String =
    replace(BracketedSegment) { match ->
        if (GuestMarker.containsMatchIn(match.groupValues[1])) " " else match.value
    }.replace(Whitespace, " ")
        .trim()

internal fun String.comparable(): String =
    Normalizer
        .normalize(this, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT)
        .replace(SingleQuotes, "'")
        .replace(DoubleQuotes, "\"")
        .replace(Whitespace, " ")
        .trim()

internal fun String.comparableTitle(): String = withoutVideoMarkers().comparable()
