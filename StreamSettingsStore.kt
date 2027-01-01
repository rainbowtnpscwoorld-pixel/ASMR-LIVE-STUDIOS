
package com.asmr.livestudio

import android.content.Context

/**
 * Saves and restores YouTube live stream settings.
 * Uses private SharedPreferences storage.
 */
class StreamSettingsStore(context: Context) {

    private val preferences = context.getSharedPreferences(
        "asmr_live_stream_settings",
        Context.MODE_PRIVATE
    )

    data class Settings(
        val title: String = "",
        val description: String = "",
        val privacy: String = "public",
        val madeForKids: Boolean = false
    )

    fun save(settings: Settings): Boolean {
        return preferences.edit()
            .putString(KEY_TITLE, settings.title)
            .putString(KEY_DESCRIPTION, settings.description)
            .putString(KEY_PRIVACY, settings.privacy)
            .putBoolean(KEY_MADE_FOR_KIDS, settings.madeForKids)
            .commit()
    }

    fun load(): Settings {
        return Settings(
            title = preferences.getString(KEY_TITLE, "") ?: "",
            description = preferences.getString(KEY_DESCRIPTION, "") ?: "",
            privacy = preferences.getString(KEY_PRIVACY, "public")
                ?: "public",
            madeForKids = preferences.getBoolean(
                KEY_MADE_FOR_KIDS,
                false
            )
        )
    }

    fun clear() {
        preferences.edit().clear().apply()
    }

    companion object {
        private const val KEY_TITLE = "stream_title"
        private const val KEY_DESCRIPTION = "stream_description"
        private const val KEY_PRIVACY = "stream_privacy"
        private const val KEY_MADE_FOR_KIDS = "stream_made_for_kids"
    }
}
