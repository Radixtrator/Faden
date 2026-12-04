package io.github.radixtrator.resync

import io.github.radixtrator.resync.data.Settings
import io.github.radixtrator.resync.ui.common.NSFW_RETRY_WINDOW_MS
import io.github.radixtrator.resync.ui.common.NSFW_TAP_WINDOW_MS
import io.github.radixtrator.resync.ui.common.nsfwForgotSetting
import io.github.radixtrator.resync.ui.common.nsfwSecondTap
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NsfwTapTest {
    @Test
    fun `only a second tap inside the window opens`() {
        assertFalse(nsfwSecondTap(armedAt = 0L, now = 5_000L))
        assertTrue(nsfwSecondTap(armedAt = 5_000L, now = 5_400L))
        assertTrue(nsfwSecondTap(armedAt = 5_000L, now = 5_000L + NSFW_TAP_WINDOW_MS))
        assertFalse(nsfwSecondTap(armedAt = 5_000L, now = 5_001L + NSFW_TAP_WINDOW_MS))
    }

    @Test
    fun `only a slow retry on the same post explains the setting`() {
        assertFalse(nsfwForgotSetting(armedAt = 0L, now = 5_000L))
        assertFalse(nsfwForgotSetting(armedAt = 5_000L, now = 5_000L + NSFW_TAP_WINDOW_MS))
        assertTrue(nsfwForgotSetting(armedAt = 5_000L, now = 5_001L + NSFW_TAP_WINDOW_MS))
        assertTrue(nsfwForgotSetting(armedAt = 5_000L, now = 5_000L + NSFW_RETRY_WINDOW_MS))
        assertFalse(nsfwForgotSetting(armedAt = 5_000L, now = 5_001L + NSFW_RETRY_WINDOW_MS))
    }

    @Test
    fun `off by default`() = assertFalse(Settings().nsfwDoubleTap)
}
