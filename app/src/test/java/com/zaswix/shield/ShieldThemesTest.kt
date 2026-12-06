package com.zaswix.shield

import com.zaswix.shield.ui.theme.ThemeGroup
import com.zaswix.shield.ui.theme.WarmEspressoTheme
import com.zaswix.shield.ui.theme.allShieldThemes
import com.zaswix.shield.ui.theme.findShieldTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShieldThemesTest {

    @Test
    fun hasAllTwelveUniqueThemesAcrossThreeGroups() {
        assertEquals(12, allShieldThemes.size)
        assertEquals(12, allShieldThemes.map { it.id }.toSet().size)
        assertEquals(6, allShieldThemes.count { it.group == ThemeGroup.DARK })
        assertEquals(3, allShieldThemes.count { it.group == ThemeGroup.GLASS_NEUMORPHIC })
        assertEquals(3, allShieldThemes.count { it.group == ThemeGroup.DAYLIGHT })
    }

    @Test
    fun resolvesKnownAndUnknownThemesSafely() {
        val lightIds = setOf("neumorph-light", "warm-ivory", "crisp-porcelain", "sage-mist")
        for (preset in allShieldThemes) {
            assertEquals(preset.id, findShieldTheme(preset.id).id)
            if (preset.id in lightIds) {
                assertFalse("Expected ${preset.id} to be light", preset.colors.isDark)
            } else {
                assertTrue("Expected ${preset.id} to be dark", preset.colors.isDark)
            }
        }
        assertEquals(WarmEspressoTheme.id, findShieldTheme("non-existent-theme").id)
    }
}
