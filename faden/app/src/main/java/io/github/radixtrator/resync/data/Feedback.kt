package io.github.radixtrator.resync.data

import java.net.URLEncoder

/** Faden's GitHub page for a new issue. */
const val NEW_ISSUE_URL = "https://github.com/Radixtrator/Faden/issues/new"

/**
 * A link to a new GitHub issue, its body prefilled with Faden's and Android's versions so a bug report says what it
 * ran on. Nothing is sent until the user submits it on GitHub, and they can edit or delete those lines first.
 */
fun feedbackUrl(appVersion: String, androidVersion: String): String {
    val body = """
        |**What happened, or what would you like?**
        |
        |
        |---
        |Faden $appVersion · Android $androidVersion
    """.trimMargin()
    return "$NEW_ISSUE_URL?body=" + URLEncoder.encode(body, "UTF-8").replace("+", "%20")
}
