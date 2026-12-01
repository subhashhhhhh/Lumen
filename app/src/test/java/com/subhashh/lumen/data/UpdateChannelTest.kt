package com.subhashh.lumen.data

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * The update channel (b2d62d6). A wrong ordering offers a downgrade, or never offers the
 * release; so every version in a real-looking history must be newer than everything before it and
 * older than everything after it, whichever pair is asked.
 */
@RunWith(RobolectricTestRunner::class)
class UpdateChannelTest {

    private val history = listOf(
        "0.5.0", "0.5.1",
        "0.6.0-alpha1", "0.6.0-alpha2",
        "0.6.0-beta1", "0.6.0-beta2", "0.6.0-beta9", "0.6.0-beta10",
        "0.6.0-rc1", "0.6.0-rc2",
        "0.6.0",
        "0.6.1-beta1", "0.6.1",
        "0.10.0",
        "1.0.0-rc1", "1.0.0", "1.0.1", "1.10.0",
    )

    @Test
    fun aReleaseHistoryIsInOrderWhicheverPairIsAsked() {
        for (i in history.indices) for (j in history.indices) {
            val (a, b) = history[i] to history[j]
            assertEquals("isNewer($a, $b)", i > j, Updater.isNewer(a, b))
        }
    }

    @Test
    fun nothingIsNewerThanItself() {
        for (v in history) assertFalse(v, Updater.isNewer(v, v))
    }

    @Test
    fun theWayATagIsWrittenDoesntChangeItsPlace() {
        // A dot, a capital, a build suffix on the installed name: same release.
        assertTrue(Updater.isNewer("0.6.0-beta.2", "0.6.0-beta1"))
        assertFalse(Updater.isNewer("0.6.0-Beta1", "0.6.0-beta1"))
        assertFalse(Updater.isNewer("0.6.0-beta1", "0.6.0-Beta1"))
        assertFalse("the same beta offered to a build of it", Updater.isNewer("0.6.0-beta1", "0.6.0-beta1-debug"))
        assertTrue(Updater.isNewer("0.6.0", "0.6.0-beta1-debug"))
    }

    @Test
    fun aBetaUserGoingBackToStableIsntOfferedADowngrade() {
        // On 0.6.0-beta1 and switching to Stable, whose latest is 0.5.1: nothing to offer.
        assertFalse(Updater.isNewer("0.5.1", "0.6.0-beta1"))
        // Until 0.6.0 itself is out.
        assertTrue(Updater.isNewer("0.6.0", "0.6.0-beta1"))
    }

    // ---- Which channel a build follows ----

    private val context: Context = RuntimeEnvironment.getApplication()

    @Test
    fun aChoiceInSettingsWins() {
        val prefs = LumenPrefs(context)
        prefs.betaUpdates = true
        assertTrue(Updater.followsBetas(context))
        prefs.betaUpdates = false
        assertFalse(Updater.followsBetas(context))
    }

    @Test
    fun withoutAChoiceABetaBuildFollowsBetasAndAReleaseDoesnt() {
        context.getSharedPreferences("lumen", Context.MODE_PRIVATE).edit().clear().commit()
        val installed = Updater.installedVersion(context)
        assertEquals("installed \"$installed\"", '-' in installed, Updater.followsBetas(context))
    }
}
