package io.github.radixtrator.resync.data

import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Your multireddits' names by the "a+b+c" feed each opens as, so a feed's title (and its tab, drawer row, shortcut)
 * reads "News" rather than its communities joined with +. Saved, so the right name shows straight after a restart.
 */
class MultiNames(private val prefs: SharedPreferences) {
    fun load(): Map<String, String> = runCatching {
        val json = JSONObject(prefs.getString(KEY, null) ?: return emptyMap())
        json.keys().asSequence().associateWith { json.getString(it) }
    }.getOrDefault(emptyMap())

    /** Replaces what's saved with [multis], and returns the new map. */
    fun save(multis: List<Multi>): Map<String, String> {
        val map = byFeed(multis)
        prefs.edit().putString(KEY, JSONObject(map).toString()).apply()
        return map
    }

    companion object {
        private const val KEY = "multi_names.v1"

        /** Lowercase "a+b+c" to the multi's name; empty multis open no feed, so they're left out. */
        fun byFeed(multis: List<Multi>): Map<String, String> =
            multis.filter { it.subreddits.isNotEmpty() }.associate { it.feedName.lowercase() to it.name }
    }
}
