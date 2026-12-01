package com.subhashh.lumen.data

/** Web addresses in a caption, so the details sheet can make them tappable (#59). */
object CaptionLinks {

    private val Link = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"]+""")

    /**
     * Each address in [text]: where it is, and the URL to open ("www.…" gets https://, and the
     * scheme goes out in lower case, as Android matches it). Trailing punctuation that ends the
     * sentence, not the address, is left out; a closing bracket stays when it closes one of the
     * address's own ("…/Mercury_(planet)").
     */
    fun find(text: String): List<Pair<IntRange, String>> = Link.findAll(text).mapNotNull { match ->
        var shown = match.value
        while (shown.isNotEmpty()) {
            val last = shown.last()
            val drop = when (last) {
                '.', ',', ';', ':', '!', '?', '\'', '"' -> true
                ')' -> shown.count { it == ')' } > shown.count { it == '(' }
                ']' -> shown.count { it == ']' } > shown.count { it == '[' }
                else -> false
            }
            if (!drop) break
            shown = shown.dropLast(1)
        }
        val www = shown.startsWith("www.", ignoreCase = true)
        val rest = if (www) shown.substring(4) else shown.substringAfter("://", "")
        if (rest.isEmpty()) return@mapNotNull null
        val url = if (www) "https://$shown" else shown.substringBefore("://").lowercase() + "://" + rest
        (match.range.first until match.range.first + shown.length) to url
    }.toList()
}
