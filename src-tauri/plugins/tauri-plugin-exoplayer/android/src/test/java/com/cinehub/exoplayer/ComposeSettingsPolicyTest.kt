package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposeSettingsPolicyTest {
    @Test
    fun preservesSupportedPreferences() {
        assertEquals(
            ComposeSettingsState("dark", "en", false, true),
            ComposeSettingsPolicy.normalize("dark", "en", false, true),
        )
    }

    @Test
    fun acceptsEverySupportedTheme() {
        listOf("system", "dark", "light").forEach { theme ->
            assertEquals(theme, ComposeSettingsPolicy.normalize(theme, "pt", true, false).theme)
        }
    }

    @Test
    fun rejectsUnknownThemeAndUsesSafeDefault() {
        assertEquals("system", ComposeSettingsPolicy.normalize("custom", "pt", true, false).theme)
        assertEquals("system", ComposeSettingsPolicy.normalize(null, "pt", true, false).theme)
    }

    @Test
    fun rejectsUnknownSubtitleLanguageAndUsesPortuguese() {
        assertEquals("pt", ComposeSettingsPolicy.normalize("dark", "es", true, false).subtitleLanguage)
        assertEquals("pt", ComposeSettingsPolicy.normalize("dark", null, true, false).subtitleLanguage)
        assertEquals("off", ComposeSettingsPolicy.normalize("dark", "off", true, false).subtitleLanguage)
    }

    @Test
    fun preservesExplicitBooleanFalseValues() {
        val state = ComposeSettingsPolicy.normalize("light", "off", false, false)
        assertEquals(false, state.skipSegments)
        assertEquals(false, state.telemetryEnabled)
    }

    @Test
    fun usesConservativeBooleanDefaultsWhenValuesAreMissing() {
        assertEquals(
            ComposeSettingsState("system", "pt", true, false),
            ComposeSettingsPolicy.normalize(null, null, null, null),
        )
    }
}
