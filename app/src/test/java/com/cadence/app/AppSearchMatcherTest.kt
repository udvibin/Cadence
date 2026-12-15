package com.cadence.app

import com.cadence.app.domain.AppSearchMatcher
import com.cadence.app.domain.InstalledAppInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AppSearchMatcherTest {

    @Test
    fun ranksExactThenPrefixThenWordPrefixBeforeContains() {
        val apps = listOf(
            InstalledAppInfo("com.sec.android.easyMover", "Smart Switch"),
            InstalledAppInfo("com.dropbox.android", "Dropbox"),
            InstalledAppInfo("com.pixel.app", "Pixel Studio"),
            InstalledAppInfo("in.swiggy.android", "Swiggy"),
            InstalledAppInfo("com.twitter.android", "X"),
            InstalledAppInfo("com.whatsapp", "WhatsApp")
        )

        // Query "x" MUST put exact match "X" first and exclude unrelated package-only substrings
        val xResults = AppSearchMatcher.filterAndRank(apps, "x")
        assertEquals("X", xResults.first().label)
        assertEquals(listOf("X", "Dropbox", "Pixel Studio"), xResults.map { it.label })

        // Query "swi" MUST rank Swiggy (#1 prefix) strictly ahead of Smart Switch (word-prefix)
        val swiResults = AppSearchMatcher.filterAndRank(apps, "swi")
        assertEquals(listOf("Swiggy", "Smart Switch"), swiResults.map { it.label })

        // Unrelated apps excluded
        assertFalse(swiResults.any { it.label == "WhatsApp" })
    }
}
