package io.github.supermonster003.autojs6.plugin.three.adapt.a11y.ui

import android.app.UiModeManager
import io.github.supermonster003.autojs6.plugin.three.adapt.a11y.host.HostAvailability
import io.github.supermonster003.autojs6.plugin.three.adapt.a11y.host.HostSettingsResult
import io.github.supermonster003.autojs6.plugin.three.adapt.a11y.host.HostSettingsSnapshot
import io.github.supermonster003.autojs6.plugin.three.adapt.a11y.settings.AppDarkMode
import io.github.supermonster003.autojs6.plugin.three.adapt.a11y.settings.HostDarkModePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApplicationNightModePolicyTest {
    @Test
    fun aFixedChoiceAndFollowingTheSystemDoNotDependOnAutoJs6() {
        val absent = HostAvailability.entries.filter { it != HostAvailability.AVAILABLE }
        (HostDarkModePolicy.entries.map(::host) + absent.map { HostSettingsResult(it) } + null).forEach { host ->
            assertEquals(UiModeManager.MODE_NIGHT_YES, ApplicationNightModePolicy.mode(AppDarkMode.DARK, host))
            assertEquals(UiModeManager.MODE_NIGHT_NO, ApplicationNightModePolicy.mode(AppDarkMode.LIGHT, host))
            assertEquals(UiModeManager.MODE_NIGHT_AUTO, ApplicationNightModePolicy.mode(AppDarkMode.FOLLOW_SYSTEM, host))
        }
    }

    @Test
    fun followingAutoJs6RecordsItsPolicy() {
        assertEquals(UiModeManager.MODE_NIGHT_YES, follow(host(HostDarkModePolicy.DARK)))
        assertEquals(UiModeManager.MODE_NIGHT_NO, follow(host(HostDarkModePolicy.LIGHT)))
        assertEquals(UiModeManager.MODE_NIGHT_AUTO, follow(host(HostDarkModePolicy.FOLLOW_SYSTEM)))
    }

    @Test
    fun anAutoJs6ThatIsNotReadableForNowKeepsTheRecordedMode() {
        assertNull(follow(null))
        assertNull(follow(HostSettingsResult(HostAvailability.CONTRACT_UNAVAILABLE)))
    }

    @Test
    fun aMissingOrDisabledAutoJs6IsAutomatic() {
        assertEquals(UiModeManager.MODE_NIGHT_AUTO, follow(HostSettingsResult(HostAvailability.NOT_INSTALLED)))
        assertEquals(UiModeManager.MODE_NIGHT_AUTO, follow(HostSettingsResult(HostAvailability.DISABLED)))
    }

    private fun follow(host: HostSettingsResult?) = ApplicationNightModePolicy.mode(AppDarkMode.FOLLOW_AUTOJS6, host)

    /** The active night mode is the opposite of the policy: only the policy may decide. */
    private fun host(policy: HostDarkModePolicy) = HostSettingsResult(
        HostAvailability.AVAILABLE,
        HostSettingsSnapshot(1L, "1", -1, -1, policy, policy != HostDarkModePolicy.DARK, "en", "en"),
    )
}
