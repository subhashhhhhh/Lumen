package com.subhashh.lumen

import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.IllegalFormatException
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every translated string must format without throwing, as Android does when it fills in a
 * number or name. Weblate's Russian once had "%1$.d МБ" and "%1$,.d": a precision on %d, which
 * throws IllegalFormatPrecisionException, so onboarding and Collections would have crashed in
 * Russian. Matching placeholder names doesn't catch that; formatting does. Also refused: "%1$S"
 * where English has "%1$s" (it shouts the caption in capitals). Plain JVM: runs on the build server.
 */
class TranslationFormatTest {

    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private val spec = Regex("""%(\d+)\$([-#+ 0,(]*)(\d*)(\.\d+)?([a-zA-Z])""")

    /** name → (quantity or "" → text) for one strings.xml. */
    private fun load(file: File): Map<String, Map<String, String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val out = LinkedHashMap<String, Map<String, String>>()
        val root = doc.documentElement
        val nodes = root.childNodes
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as? Element ?: continue
            val name = e.getAttribute("name")
            when (e.tagName) {
                "string" -> out[name] = mapOf("" to e.textContent)
                "plurals" -> {
                    val items = e.getElementsByTagName("item")
                    out[name] = (0 until items.length).associate { k ->
                        val item = items.item(k) as Element
                        item.getAttribute("quantity") to item.textContent
                    }
                }
            }
        }
        return out
    }

    private val english by lazy { load(File(res, "values/strings.xml")) }

    private val translations by lazy {
        res.listFiles()!!.filter { it.name.startsWith("values-") && File(it, "strings.xml").isFile }
            .associate { it.name.removePrefix("values-") to load(File(it, "strings.xml")) }
    }

    /** A sample value per conversion, so a string formats as it would in the app. */
    private fun sample(conversion: Char): Any = when (conversion.lowercaseChar()) {
        'd', 'x', 'o' -> 12345
        'f', 'e', 'g', 'a' -> 1.5
        'c' -> 'x'
        'b' -> true
        else -> "Sample"
    }

    /** Arguments for [englishText]'s placeholders, by position. */
    private fun args(englishText: String): Array<Any> {
        val byIndex = spec.findAll(englishText).associate { it.groupValues[1].toInt() to sample(it.groupValues[5][0]) }
        val count = byIndex.keys.maxOrNull() ?: 0
        return Array(count) { i -> byIndex[i + 1] ?: "Sample" }
    }

    @Test
    fun everyTranslationFormatsWithoutThrowing() {
        val problems = ArrayList<String>()
        for ((lang, strings) in translations) {
            val locale = Locale.forLanguageTag(lang.replace("-r", "-"))
            for ((name, forms) in strings) {
                val en = english[name] ?: continue
                val englishText = en[""] ?: en["other"] ?: continue
                if (!spec.containsMatchIn(englishText)) continue // not a format string
                val arguments = args(englishText)
                for ((quantity, text) in forms) {
                    try {
                        String.format(locale, text, *arguments)
                    } catch (e: IllegalFormatException) {
                        problems += "$lang/$name${if (quantity.isEmpty()) "" else "[$quantity]"}: \"$text\" → ${e.javaClass.simpleName}"
                    }
                }
            }
        }
        assertTrue("translations that would crash when filled in:\n  " + problems.joinToString("\n  "), problems.isEmpty())
    }

    @Test
    fun noTranslationChangesAPlaceholdersCase() {
        // %S, %X, %B… print in capitals: a translation must keep English's case.
        val problems = ArrayList<String>()
        for ((lang, strings) in translations) {
            for ((name, forms) in strings) {
                val en = english[name] ?: continue
                val englishText = en[""] ?: en["other"] ?: continue
                val englishCase = spec.findAll(englishText).associate { it.groupValues[1] to it.groupValues[5] }
                for ((quantity, text) in forms) {
                    for (m in spec.findAll(text)) {
                        val want = englishCase[m.groupValues[1]] ?: continue
                        if (m.groupValues[5] != want && m.groupValues[5].equals(want, ignoreCase = true)) {
                            problems += "$lang/$name${if (quantity.isEmpty()) "" else "[$quantity]"}: %${m.groupValues[1]}\$${m.groupValues[5]} where English has %${m.groupValues[1]}\$$want"
                        }
                    }
                }
            }
        }
        assertTrue("placeholders whose case changed:\n  " + problems.joinToString("\n  "), problems.isEmpty())
    }

    @Test
    fun theCheckCatchesTheBugsItWasWrittenFor() {
        // Guards the test itself: the exact strings Weblate once delivered must be refused.
        for (bad in listOf("%1\$.d МБ", "%1\$,.d элемент")) {
            var threw = false
            try { String.format(Locale.forLanguageTag("ru"), bad, 12345) } catch (e: IllegalFormatException) { threw = true }
            assertTrue("\"$bad\" formatted without complaint", threw)
        }
    }
}
