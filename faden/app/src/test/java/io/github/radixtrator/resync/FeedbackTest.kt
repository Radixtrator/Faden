package io.github.radixtrator.resync

import io.github.radixtrator.resync.data.NEW_ISSUE_URL
import io.github.radixtrator.resync.data.feedbackUrl
import java.net.URLDecoder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackTest {
    @Test
    fun `feedback opens a new GitHub issue with the versions filled in`() {
        val url = feedbackUrl("1.2.3", "15")
        assertTrue(url.startsWith("$NEW_ISSUE_URL?body="))
        assertFalse(url.contains(' ') || url.contains('\n') || url.contains('+'))
        val body = URLDecoder.decode(url.substringAfter("?body="), "UTF-8")
        assertTrue(body.endsWith("Faden 1.2.3 · Android 15"))
    }
}
