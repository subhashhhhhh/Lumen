package com.subhashh.lumen.data

/** Web addresses in a caption, so the details sheet can make them tappable (#59). */
object CaptionLinks {

    private val Link = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"]+""")

    /**
     * Each address in [text]: where it is, and the URL to open ("www.…" gets https://). Trailing
     * punctuation that ends the sentence, not the address, is left out.
     */
    fun find(text: String): List<Pair<IntRange, String>> = Link.findAll(text).mapNotNull { match ->
        val shown = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '\'', '"')
        if (shown.substringAfter("://").substringAfter("www.").isEmpty()) return@mapNotNull null
        val range = match.range.first until match.range.first + shown.length
        range to (if (shown.startsWith("www.", ignoreCase = true)) "https://$shown" else shown)
    }.toList()
}
