package de.minipc.appopsshizuku.ui

import de.minipc.appopsshizuku.appops.DesignSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ModeLabelsTest {

    @Test
    fun everyOfferedModeHasReadableLabel() {
        for (m in listOf("allow", "deny", "ignore", "default", "reset", "foreground", "in-use")) {
            assertNotNull(m, ModeLabels.labelRes(m))
        }
        assertNull(ModeLabels.labelRes("something-new"))
    }

    @Test
    fun toneMatchesPageStatistics() {
        assertEquals(ModeLabels.Tone.BLOCKED, ModeLabels.tone("deny"))
        assertEquals(ModeLabels.Tone.BLOCKED, ModeLabels.tone("ignore"))
        assertEquals(ModeLabels.Tone.ALLOWED, ModeLabels.tone("allow"))
        assertEquals(ModeLabels.Tone.NEUTRAL, ModeLabels.tone("default"))
        assertEquals(ModeLabels.Tone.NEUTRAL, ModeLabels.tone(null))
    }

    @Test
    fun unknownThemeKeyFallsBackToSystem() {
        assertEquals(DesignSettings.ThemeMode.SYSTEM, DesignSettings.ThemeMode.fromKey(null))
        assertEquals(DesignSettings.ThemeMode.SYSTEM, DesignSettings.ThemeMode.fromKey("bogus"))
        assertEquals(DesignSettings.ThemeMode.DARK, DesignSettings.ThemeMode.fromKey("DARK"))
    }
}
