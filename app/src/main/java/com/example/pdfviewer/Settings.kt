package com.example.pdfviewer

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/** How pages are arranged in the reader. All modes scroll continuously. */
enum class ViewMode { SINGLE, TWO_PAGE, TWO_PAGE_COVER }

enum class ThemeMode(val nightMode: Int) {
    SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
    LIGHT(AppCompatDelegate.MODE_NIGHT_NO),
    DARK(AppCompatDelegate.MODE_NIGHT_YES),
}

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var viewMode: ViewMode
        get() = enumOr(prefs.getString(KEY_VIEW_MODE, null), ViewMode.SINGLE)
        set(value) = prefs.edit().putString(KEY_VIEW_MODE, value.name).apply()

    /** Inverts page colors for reading in the dark. */
    var darkPages: Boolean
        get() = prefs.getBoolean(KEY_DARK_PAGES, false)
        set(value) = prefs.edit().putBoolean(KEY_DARK_PAGES, value).apply()

    var theme: ThemeMode
        get() = enumOr(prefs.getString(KEY_THEME, null), ThemeMode.SYSTEM)
        set(value) {
            prefs.edit().putString(KEY_THEME, value.name).apply()
            AppCompatDelegate.setDefaultNightMode(value.nightMode)
        }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    private companion object {
        const val KEY_VIEW_MODE = "view_mode"
        const val KEY_DARK_PAGES = "dark_pages"
        const val KEY_THEME = "theme"
    }
}
