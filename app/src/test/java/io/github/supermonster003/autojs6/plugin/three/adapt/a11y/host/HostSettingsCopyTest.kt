package io.github.supermonster003.autojs6.plugin.three.adapt.a11y.host

import io.github.supermonster003.autojs6.plugin.three.adapt.a11y.settings.HostDarkModePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HostSettingsCopyTest {
    private val snapshot = HostSettingsSnapshot(
        6641L, "6.8.0", -8_531, -14_575_885, HostDarkModePolicy.DARK, true, "auto", "zh-Hans",
    )

    @Test
    fun aCompleteCopySurvivesTheRoundTrip() {
        HostDarkModePolicy.entries.forEach { policy ->
            val stored = snapshot.copy(darkModePolicy = policy)
            assertEquals(stored, HostSettingsCopy.fromStored(HostSettingsCopy.entries(stored)))
        }
    }

    @Test
    fun aMissingPartIsNoCopy() {
        val entries = HostSettingsCopy.entries(snapshot)
        assertEquals(8, entries.size)
        entries.keys.forEach { key -> assertNull(key, HostSettingsCopy.fromStored(entries - key)) }
        assertNull(HostSettingsCopy.fromStored(emptyMap<String, Any>()))
    }

    @Test
    fun aPartOfAnotherTypeIsNoCopy() {
        val entries = HostSettingsCopy.entries(snapshot)
        entries.keys.forEach { key ->
            assertNull(key, HostSettingsCopy.fromStored(entries + (key to setOf("other"))))
        }
        assertNull(HostSettingsCopy.fromStored(entries + ("darkModePolicy" to "SEPIA")))
    }
}
