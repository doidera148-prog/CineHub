package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposeSettingsResultPolicyTest {
    @Test
    fun acceptsSaveWithBoundedPayload() {
        val payload = """{"theme":"dark","telemetryEnabled":false}"""
        assertEquals(
            ComposeSettingsResult("save", payload),
            ComposeSettingsResultPolicy.normalize(true, "save", payload),
        )
    }

    @Test
    fun acceptsAdvancedNavigationWithoutReturningPreferences() {
        assertEquals(
            ComposeSettingsResult("advanced", null),
            ComposeSettingsResultPolicy.normalize(true, "advanced", """{"theme":"light"}"""),
        )
    }

    @Test
    fun acceptsAdvancedSettingsActionsWithoutPayload() {
        listOf("library", "export_diagnostics").forEach { action ->
            assertEquals(
                ComposeSettingsResult(action, null),
                ComposeSettingsResultPolicy.normalize(true, action, null),
            )
        }
    }

    @Test
    fun rejectsUnknownOrMissingActions() {
        assertNull(ComposeSettingsResultPolicy.normalize(true, "delete", "{}"))
        assertNull(ComposeSettingsResultPolicy.normalize(true, null, "{}"))
        assertNull(ComposeSettingsResultPolicy.normalize(true, "", "{}"))
    }

    @Test
    fun rejectsSaveWithoutPayload() {
        assertNull(ComposeSettingsResultPolicy.normalize(true, "save", null))
        assertNull(ComposeSettingsResultPolicy.normalize(true, "save", "  "))
    }

    @Test
    fun rejectsOversizedSavePayload() {
        assertNull(
            ComposeSettingsResultPolicy.normalize(
                true,
                "save",
                "x".repeat(ComposeSettingsResultPolicy.MAX_PAYLOAD_CHARS + 1),
            ),
        )
    }

    @Test
    fun rejectsCancelledActivityResult() {
        assertNull(ComposeSettingsResultPolicy.normalize(false, "save", "{}"))
        assertNull(ComposeSettingsResultPolicy.normalize(false, "advanced", null))
    }
}
