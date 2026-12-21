package com.victorious.cam.devicepass

/** Outcome of an individual on-device self-test check. */
enum class CheckStatus {
    PASS,
    WARN,
    FAIL,
    SKIP
}

/** Subsystem grouping for self-test checks. */
enum class CheckCategory {
    CAMERA,
    CODECS,
    PIPELINE,
    STORAGE,
    PERMISSIONS,
    SAFETY_AND_ROOT,
    NETWORK
}

/** Single self-test execution result. */
data class SelfTestResult(
    val id: String,
    val title: String,
    val category: CheckCategory,
    val status: CheckStatus,
    val summary: String,
    val details: String = "",
    val durationMs: Long = 0L
)

/** A single runnable probe. */
interface SelfTestCheck {
    val id: String
    val title: String
    val category: CheckCategory

    suspend fun run(): SelfTestResult
}

/** Aggregated verdict across a completed self-test run. */
enum class OverallVerdict {
    READY,
    READY_WITH_WARNINGS,
    ATTENTION_REQUIRED,
    EMPTY
}

/** Aggregated statistics for a completed suite run. */
data class SelfTestSummary(
    val results: List<SelfTestResult>,
    val totalDurationMs: Long
) {
    val passCount: Int get() = results.count { it.status == CheckStatus.PASS }
    val warnCount: Int get() = results.count { it.status == CheckStatus.WARN }
    val failCount: Int get() = results.count { it.status == CheckStatus.FAIL }
    val skipCount: Int get() = results.count { it.status == CheckStatus.SKIP }
    val totalCount: Int get() = results.size

    /** Percentage of non-skipped checks that passed (0..100). */
    val passRatePercent: Int
        get() {
            val evaluated = totalCount - skipCount
            if (evaluated <= 0) return 0
            return ((passCount * 100.0) / evaluated).toInt().coerceIn(0, 100)
        }

    val verdict: OverallVerdict
        get() = when {
            results.isEmpty() -> OverallVerdict.EMPTY
            failCount > 0 -> OverallVerdict.ATTENTION_REQUIRED
            warnCount > 0 -> OverallVerdict.READY_WITH_WARNINGS
            else -> OverallVerdict.READY
        }
}

/** State machine for [SelfTestRunner]. */
sealed interface SelfTestRunState {
    data object Idle : SelfTestRunState

    data class Running(
        val completed: List<SelfTestResult>,
        val currentCheckTitle: String,
        val totalChecks: Int
    ) : SelfTestRunState

    data class Completed(
        val summary: SelfTestSummary
    ) : SelfTestRunState
}
