package com.victorious.cam.testpattern

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide holder of the QA test-pattern settings, shared by the Test Pattern screen, the
 * [TestPatternFeedSource] created by the feed-source factory, and the main screen source list.
 * Settings persist in app-private SharedPreferences (no personal data).
 */
class TestPatternController private constructor(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(TestPatternConfigCodec.PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(
        TestPatternConfigCodec.decode(runCatching { prefs.getString(KEY_CONFIG, null) }.getOrNull())
    )
    val config: StateFlow<TestPatternConfig> = _config.asStateFlow()

    private val _active = MutableStateFlow(false)
    /** True while any test-pattern source is producing frames. */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _status = MutableStateFlow("Idle")
    val status: StateFlow<String> = _status.asStateFlow()

    fun update(config: TestPatternConfig) {
        val c = config.sanitized()
        _config.value = c
        runCatching { prefs.edit().putString(KEY_CONFIG, TestPatternConfigCodec.encode(c)).apply() }
    }

    internal fun setActive(active: Boolean, status: String) {
        _active.value = active
        _status.value = status
    }

    companion object {
        private const val KEY_CONFIG = "config"

        @Volatile
        private var instance: TestPatternController? = null

        fun get(context: Context): TestPatternController =
            instance ?: synchronized(this) {
                instance ?: TestPatternController(context).also { instance = it }
            }
    }
}
