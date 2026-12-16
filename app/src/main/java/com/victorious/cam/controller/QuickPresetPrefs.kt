package com.victorious.cam.controller

import android.content.Context

/** Quick presets in app-private SharedPreferences (same persistence style as the disclosure and scrcpy flags). */
class QuickPresetPrefs(context: Context) : QuickPresetStorage {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): QuickPresetBook = QuickPresetCodec.decode(prefs.getString(KEY_BOOK, null))

    override fun save(book: QuickPresetBook) {
        prefs.edit().putString(KEY_BOOK, QuickPresetCodec.encode(book)).apply()
    }

    companion object {
        const val PREFS_NAME = "victorcam_quick_presets"
        const val KEY_BOOK = "book"
    }
}
