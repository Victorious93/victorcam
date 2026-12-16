package com.victorious.cam.streamout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamSessionTest {
    private var now = 1_000L
    private fun session(policy: ReconnectPolicy = ReconnectPolicy()) = StreamSession({ now }, policy)

    @Test fun happyPath() {
        val s = session()
        assertEquals(StreamEffect.Connect, s.on(StreamEvent.Start("srt://h:9000", true)))
        assertTrue(s.state is StreamOutState.Connecting)
        now = 5_000L
        assertEquals(StreamEffect.None, s.on(StreamEvent.Connected))
        assertEquals(StreamOutState.Live("srt://h:9000", 5_000L), s.state)
        s.on(StreamEvent.Bitrate(2_500_000))
        assertEquals(2_500L, (s.state as StreamOutState.Live).bitrateKbps)
        assertEquals(StreamEffect.Teardown, s.on(StreamEvent.Stop))
        assertEquals(StreamOutState.Idle, s.state)
    }

    @Test fun startWhileActiveIsIgnored() {
        val s = session()
        s.on(StreamEvent.Start("a", true))
        assertEquals(StreamEffect.None, s.on(StreamEvent.Start("b", true)))
        assertEquals("a", (s.state as StreamOutState.Connecting).displayUrl)
    }

    @Test fun failureSchedulesBackoffThenReconnects() {
        val s = session()
        s.on(StreamEvent.Start("u", true))
        assertEquals(StreamEffect.ScheduleRetry(1_000L), s.on(StreamEvent.ConnectionFailed("refused")))
        val r = s.state as StreamOutState.Reconnecting
        assertEquals(1, r.attempt)
        assertEquals("refused", r.reason)
        assertEquals(StreamEffect.Connect, s.on(StreamEvent.RetryDue))
        assertEquals(StreamEffect.ScheduleRetry(2_000L), s.on(StreamEvent.ConnectionFailed("refused")))
        s.on(StreamEvent.RetryDue)
        assertEquals(StreamEffect.ScheduleRetry(4_000L), s.on(StreamEvent.Disconnected))
    }

    @Test fun successResetsRetryCounter() {
        val s = session()
        s.on(StreamEvent.Start("u", true))
        s.on(StreamEvent.ConnectionFailed("x"))
        s.on(StreamEvent.RetryDue)
        s.on(StreamEvent.Connected)
        assertEquals(StreamEffect.ScheduleRetry(1_000L), s.on(StreamEvent.Disconnected))
    }

    @Test fun givesUpAfterMaxAttempts() {
        val s = session(ReconnectPolicy(maxAttempts = 2))
        s.on(StreamEvent.Start("u", true))
        s.on(StreamEvent.ConnectionFailed("x")); s.on(StreamEvent.RetryDue)
        s.on(StreamEvent.ConnectionFailed("x")); s.on(StreamEvent.RetryDue)
        assertEquals(StreamEffect.Teardown, s.on(StreamEvent.ConnectionFailed("x")))
        val f = s.state as StreamOutState.Failed
        assertTrue(f.reason.contains("gave up after 2 retries"))
    }

    @Test fun noAutoReconnectFailsImmediately() {
        val s = session()
        s.on(StreamEvent.Start("u", false))
        s.on(StreamEvent.Connected)
        assertEquals(StreamEffect.Teardown, s.on(StreamEvent.Disconnected))
        assertEquals(StreamOutState.Failed("Disconnected"), s.state)
    }

    @Test fun authErrorNeverRetries() {
        val s = session()
        s.on(StreamEvent.Start("u", true))
        assertEquals(StreamEffect.Teardown, s.on(StreamEvent.AuthError))
        assertTrue(s.state is StreamOutState.Failed)
    }

    @Test fun lateEventsAfterStopAreIgnored() {
        val s = session()
        s.on(StreamEvent.Start("u", true))
        s.on(StreamEvent.Stop)
        assertEquals(StreamEffect.None, s.on(StreamEvent.Disconnected))
        assertEquals(StreamEffect.None, s.on(StreamEvent.ConnectionFailed("x")))
        assertEquals(StreamEffect.None, s.on(StreamEvent.RetryDue))
        assertEquals(StreamEffect.None, s.on(StreamEvent.Connected))
        assertEquals(StreamEffect.None, s.on(StreamEvent.AuthError))
        assertEquals(StreamOutState.Idle, s.state)
    }

    @Test fun stopWhileReconnectingTearsDown() {
        val s = session()
        s.on(StreamEvent.Start("u", true))
        s.on(StreamEvent.ConnectionFailed("x"))
        assertEquals(StreamEffect.Teardown, s.on(StreamEvent.Stop))
        assertEquals(StreamEffect.None, s.on(StreamEvent.Stop))
    }

    @Test fun canRestartAfterFailure() {
        val s = session()
        s.on(StreamEvent.Start("u", false))
        s.on(StreamEvent.ConnectionFailed("x"))
        assertEquals(StreamEffect.Connect, s.on(StreamEvent.Start("u2", true)))
    }

    @Test fun blankReasonGetsDefault() {
        val s = session()
        s.on(StreamEvent.Start("u", false))
        s.on(StreamEvent.ConnectionFailed(""))
        assertEquals(StreamOutState.Failed("Connection failed"), s.state)
    }

    @Test fun reconnectPolicyBackoff() {
        val p = ReconnectPolicy()
        assertNull(p.delayFor(0))
        assertEquals(1_000L, p.delayFor(1))
        assertEquals(16_000L, p.delayFor(5))
        assertEquals(30_000L, p.delayFor(6))
        assertEquals(30_000L, p.delayFor(10))
        assertNull(p.delayFor(11))
    }
}
