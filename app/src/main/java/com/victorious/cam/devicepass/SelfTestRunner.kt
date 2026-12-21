package com.victorious.cam.devicepass

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Deterministic, sequential runner for [SelfTestCheck] probes.
 * Never lets an individual probe exception crash the suite; unexpected errors become [CheckStatus.FAIL].
 */
class SelfTestRunner(
    private val checks: List<SelfTestCheck>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _state = MutableStateFlow<SelfTestRunState>(SelfTestRunState.Idle)
    val state: StateFlow<SelfTestRunState> = _state.asStateFlow()

    suspend fun runAll(): SelfTestSummary {
        val suiteStart = clockMs()
        val completed = mutableListOf<SelfTestResult>()

        for (check in checks) {
            _state.value = SelfTestRunState.Running(
                completed = completed.toList(),
                currentCheckTitle = check.title,
                totalChecks = checks.size
            )
            val checkStart = clockMs()
            val result = try {
                val raw = withContext(dispatcher) { check.run() }
                val elapsed = (clockMs() - checkStart).coerceAtLeast(0L)
                if (raw.durationMs > 0L) raw else raw.copy(durationMs = elapsed)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val elapsed = (clockMs() - checkStart).coerceAtLeast(0L)
                SelfTestResult(
                    id = check.id,
                    title = check.title,
                    category = check.category,
                    status = CheckStatus.FAIL,
                    summary = "Probe threw ${t::class.simpleName ?: "Exception"}",
                    details = t.message?.take(200) ?: "No error detail",
                    durationMs = elapsed
                )
            }
            completed += result
        }

        val totalElapsed = (clockMs() - suiteStart).coerceAtLeast(0L)
        val summary = SelfTestSummary(
            results = completed.toList(),
            totalDurationMs = totalElapsed
        )
        _state.value = SelfTestRunState.Completed(summary)
        return summary
    }

    fun reset() {
        _state.value = SelfTestRunState.Idle
    }
}
