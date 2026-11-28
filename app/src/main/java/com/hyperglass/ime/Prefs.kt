package com.hyperglass.ime

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager

object PrefKeys {
    const val THEME = "theme"
    const val SOUND = "sound"
    const val VIBRATE = "vibrate"
    const val SUGGESTIONS = "suggestions"
    const val AUTO_CAP = "auto_cap"
    const val ONE_HAND = "one_hand"
    const val KEY_HEIGHT = "key_height"
    const val LANDSCAPE_HEIGHT = "landscape_height"
    const val NUMBER_ROW = "number_row"
    const val KEY_PREVIEW = "key_preview"
    const val LANGUAGE = "language"
    const val CLIPBOARD = "clipboard"
    const val LEARNED = "learned_words"
    const val CLIPS = "clip_history"
}

fun Context.glassPrefs(): SharedPreferences = PreferenceManager.getDefaultSharedPreferences(this)
