package com.subhashh.lumen.ui.editor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Redact's "Numbers and Emails" (0f0fe01): which characters of a line get covered. Plain JVM. */
class RedactFoundTest {
    private fun covered(text: String) = RedactFound.sensitiveSpans(text).map { text.substring(it) }

    @Test
    fun phoneNumbersCardsAndCodesAreFoundWhole() {
        assertEquals(listOf("+1 (415) 555-2671"), covered("Call me on +1 (415) 555-2671 tonight"))
        assertEquals(listOf("+91 98480 22338"), covered("Ph: +91 98480 22338"))
        assertEquals(listOf("4111 1111 1111 1111"), covered("Card 4111 1111 1111 1111 exp"))
        assertEquals(listOf("4111-1111-1111-1111"), covered("4111-1111-1111-1111"))
        assertEquals(listOf("482913"), covered("Your OTP is 482913. Don't share it"))
        assertEquals(listOf("1234 5678 9012"), covered("Aadhaar 1234 5678 9012"))
    }

    @Test
    fun emailsAreFoundWholeIncludingDotsAndPlus() {
        assertEquals(listOf("john.doe+news@mail.example.co.uk"), covered("from john.doe+news@mail.example.co.uk:"))
        assertEquals(listOf("a@b.io", "9876543210"), covered("a@b.io or 9876543210"))
    }

    @Test
    fun shortNumbersStayUncovered() {
        assertTrue(covered("Total 12,499 at 10:45 on 3 Dec").isEmpty())
        assertTrue(covered("Room 42, floor 7").isEmpty())
        assertTrue(covered("no digits here").isEmpty())
    }

    @Test
    fun spansNeverOverlapAndComeInOrder() {
        val text = "x 123456 a@b.com 222-333-4444 z"
        val spans = RedactFound.sensitiveSpans(text)
        for (i in 1 until spans.size) assertTrue("$spans", spans[i].first > spans[i - 1].last)
        // An email with digits in it is one span, not an email plus a number inside it.
        assertEquals(listOf("user1234567@site.org"), covered("mail user1234567@site.org"))
    }

    @Test
    fun alongCutsTheLineBetweenTwoPlacesOnItsOwnSlant() {
        // A line slanted down 10 px over 100, 20 high: top-left, top-right, bottom-right, bottom-left.
        val corners = floatArrayOf(0f, 0f, 100f, 10f, 100f, 30f, 0f, 20f)
        val part = RedactFound.along(corners, 0.25f, 0.5f)
        assertArrayEquals(floatArrayOf(25f, 2.5f, 50f, 5f, 50f, 25f, 25f, 22.5f), part, 1e-4f)
        assertArrayEquals(corners, RedactFound.along(corners, 0f, 1f), 1e-4f)
    }

    @Test
    fun upiIdsAreFoundWholeButMentionsAreNot() {
        assertEquals(listOf("sam.k@okaxis"), covered("Pay sam.k@okaxis now"))
        assertEquals(listOf("9876543210@ybl"), covered("UPI: 9876543210@ybl"))
        assertTrue(covered("thanks @sam, see you").isEmpty())
    }

    @Test
    fun oneLetterDomainsAreEmailsToo() {
        // x.com, t.co, q.com: real mail domains.
        assertEquals(listOf("elon@x.com"), covered("mail elon@x.com"))
        assertEquals(listOf("me@t.co"), covered("me@t.co"))
    }
}
