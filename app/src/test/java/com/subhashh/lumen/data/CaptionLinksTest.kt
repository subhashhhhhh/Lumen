package com.subhashh.lumen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Web addresses in a caption, made tappable (58a5a20, #59). Plain JVM: runs on the build server. */
class CaptionLinksTest {

    /** The text each link covers, and the URL it opens. */
    private fun links(text: String) = CaptionLinks.find(text).map { (range, url) -> text.substring(range.first, range.last + 1) to url }

    @Test
    fun aLinkEndsBeforeTheSentencesFullStop() {
        assertEquals(listOf("https://a.b/c" to "https://a.b/c"), links("Source: https://a.b/c."))
    }

    @Test
    fun wwwOpensOverHttps() {
        assertEquals(listOf("www.example.com" to "https://www.example.com"), links("see www.example.com"))
    }

    @Test
    fun twoLinksInOneCaption() {
        assertEquals(
            listOf("https://a.com" to "https://a.com", "www.b.org/x" to "https://www.b.org/x"),
            links("From https://a.com and www.b.org/x!"),
        )
    }

    @Test
    fun trailingPunctuationIsLeftOut() {
        for (end in listOf(",", ";", ":", "!", "?", ")", "]", ".", "'", "\"", "?!", ").")) {
            assertEquals("ending \"$end\"", listOf("https://a.b/c"), links("x https://a.b/c$end y").map { it.first })
        }
        assertEquals(listOf("https://a.b/c"), links("(see https://a.b/c)").map { it.first })
    }

    @Test
    fun nothingButASchemeIsNoLink() {
        assertTrue(links("http:// and https:// and www. alone").isEmpty())
        assertTrue(links("").isEmpty())
        assertTrue(links("A day at the beach.").isEmpty())
    }

    @Test
    fun onlyWebAddressesBecomeLinks() {
        // Nothing a caption could use to run code or reach the phone's files.
        assertTrue(links("javascript:alert(1) file:///sdcard/x content://media/1 intent://x#Intent;end").isEmpty())
    }

    @Test
    fun aLinkWithItsOwnBracketsKeepsThem() {
        // Wikipedia's addresses end in ")": only an unmatched closing bracket belongs to the sentence.
        assertEquals(
            listOf("https://en.wikipedia.org/wiki/Mercury_(planet)"),
            links("https://en.wikipedia.org/wiki/Mercury_(planet)").map { it.first },
        )
        assertEquals(
            listOf("https://en.wikipedia.org/wiki/Mercury_(planet)"),
            links("(the planet: https://en.wikipedia.org/wiki/Mercury_(planet))").map { it.first },
        )
    }

    @Test
    fun anUppercaseAddressOpensInABrowser() {
        // Android matches a link's scheme case by case: "HTTPS://" reaches no browser. The match
        // ignores case; the URL opened must have a lower-case scheme.
        val found = links("HTTPS://Example.com/Path")
        assertEquals(listOf("HTTPS://Example.com/Path"), found.map { it.first })
        assertTrue("opens ${found.single().second}", found.single().second.startsWith("https://"))
        assertTrue("the path's case is kept", found.single().second.endsWith("/Path"))
        assertTrue(links("WWW.EXAMPLE.COM").single().second.startsWith("https://"))
    }
}
