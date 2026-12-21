package com.victorious.cam.devicepass

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SelfTestRunnerTest {

    private fun fakeCheck(
        id: String,
        status: CheckStatus,
        title: String = id,
        summary: String = "ok",
        throwable: Throwable? = null
    ): SelfTestCheck = object : SelfTestCheck {
        override val id = id
        override val title = title
        override val category = CheckCategory.PIPELINE

        override suspend fun run(): SelfTestResult {
            if (throwable != null) throw throwable
            return SelfTestResult(
                id = id,
                title = title,
                category = category,
                status = status,
                summary = summary
            )
        }
    }

    @Test
    fun allPassProducesReadyVerdictAnd100PercentRate() = runTest {
        var now = 1000L
        val runner = SelfTestRunner(
            checks = listOf(
                fakeCheck("a", CheckStatus.PASS),
                fakeCheck("b", CheckStatus.PASS),
                fakeCheck("c", CheckStatus.SKIP)
            ),
            dispatcher = UnconfinedTestDispatcher(testScheduler),
            clockMs = { now += 10L; now }
        )
        assertTrue(runner.state.value is SelfTestRunState.Idle)

        val summary = runner.runAll()

        assertEquals(OverallVerdict.READY, summary.verdict)
        assertEquals(2, summary.passCount)
        assertEquals(0, summary.warnCount)
        assertEquals(0, summary.failCount)
        assertEquals(1, summary.skipCount)
        assertEquals(3, summary.totalCount)
        assertEquals(100, summary.passRatePercent)
        assertTrue(summary.totalDurationMs > 0L)
        assertTrue(runner.state.value is SelfTestRunState.Completed)

        runner.reset()
        assertTrue(runner.state.value is SelfTestRunState.Idle)
    }

    @Test
    fun warningsProduceReadyWithWarningsVerdict() = runTest {
        val runner = SelfTestRunner(
            checks = listOf(
                fakeCheck("a", CheckStatus.PASS),
                fakeCheck("b", CheckStatus.WARN)
            ),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        val summary = runner.runAll()
        assertEquals(OverallVerdict.READY_WITH_WARNINGS, summary.verdict)
        assertEquals(1, summary.passCount)
        assertEquals(1, summary.warnCount)
        assertEquals(50, summary.passRatePercent)
    }

    @Test
    fun throwingCheckBecomesFailWithoutAbortingSuite() = runTest {
        val runner = SelfTestRunner(
            checks = listOf(
                fakeCheck("first", CheckStatus.PASS),
                fakeCheck("boom", CheckStatus.PASS, throwable = IllegalStateException("camera busy")),
                fakeCheck("third", CheckStatus.PASS)
            ),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        val summary = runner.runAll()

        assertEquals(OverallVerdict.ATTENTION_REQUIRED, summary.verdict)
        assertEquals(3, summary.totalCount)
        assertEquals(2, summary.passCount)
        assertEquals(1, summary.failCount)
        val failed = summary.results[1]
        assertEquals("boom", failed.id)
        assertEquals(CheckStatus.FAIL, failed.status)
        assertTrue(failed.summary.contains("IllegalStateException"))
        assertTrue(failed.details.contains("camera busy"))
    }

    @Test
    fun emptySuiteProducesEmptyVerdictAndZeroRate() = runTest {
        val runner = SelfTestRunner(
            checks = emptyList(),
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        val summary = runner.runAll()
        assertEquals(OverallVerdict.EMPTY, summary.verdict)
        assertEquals(0, summary.passRatePercent)
        assertEquals(0, summary.totalCount)
    }
}
