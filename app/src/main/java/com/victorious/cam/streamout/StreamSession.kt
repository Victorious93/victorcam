package com.victorious.cam.streamout

/** What the stream-out UI and notification show. */
sealed class StreamOutState {
    data object Idle : StreamOutState()
    data class Connecting(val displayUrl: String, val attempt: Int) : StreamOutState()
    data class Live(val displayUrl: String, val sinceMs: Long, val bitrateKbps: Long = 0) : StreamOutState()
    data class Reconnecting(val displayUrl: String, val attempt: Int, val delayMs: Long, val reason: String) : StreamOutState()
    data class Failed(val reason: String) : StreamOutState()

    val isActive: Boolean get() = this is Connecting || this is Live || this is Reconnecting
}

/** Encoder and network events fed into [StreamSession]. */
sealed class StreamEvent {
    data class Start(val displayUrl: String, val autoReconnect: Boolean) : StreamEvent()
    data object Connected : StreamEvent()
    data class ConnectionFailed(val reason: String) : StreamEvent()
    data object Disconnected : StreamEvent()
    data object AuthError : StreamEvent()
    data class Bitrate(val bps: Long) : StreamEvent()
    data object RetryDue : StreamEvent()
    data object Stop : StreamEvent()
}

/** Side effects the Android controller must carry out after a transition. */
sealed class StreamEffect {
    data object None : StreamEffect()
    data object Connect : StreamEffect()
    data class ScheduleRetry(val delayMs: Long) : StreamEffect()
    /** Stop the encoder and network client (the session is over). */
    data object Teardown : StreamEffect()
}

/** Exponential back-off: 1 s, 2 s, 4 s ... capped at 30 s, up to [maxAttempts] retries. */
data class ReconnectPolicy(
    val maxAttempts: Int = 10,
    val baseDelayMs: Long = 1_000L,
    val maxDelayMs: Long = 30_000L
) {
    /** Delay before retry number [attempt] (1-based), or null when it is time to give up. */
    fun delayFor(attempt: Int): Long? {
        if (attempt < 1 || attempt > maxAttempts) return null
        val shift = (attempt - 1).coerceAtMost(20)
        return (baseDelayMs shl shift).coerceAtMost(maxDelayMs)
    }
}

/**
 * The stream-out state machine. Pure (clock injected), so every transition is JVM-tested;
 * StreamOutController turns the returned effects into encoder calls.
 */
class StreamSession(
    private val nowMs: () -> Long,
    private val policy: ReconnectPolicy = ReconnectPolicy()
) {
    var state: StreamOutState = StreamOutState.Idle
        private set

    private var displayUrl = ""
    private var autoReconnect = true
    private var retries = 0

    fun on(event: StreamEvent): StreamEffect {
        val current = state
        return when (event) {
            is StreamEvent.Start -> {
                if (current.isActive) return StreamEffect.None
                displayUrl = event.displayUrl
                autoReconnect = event.autoReconnect
                retries = 0
                state = StreamOutState.Connecting(displayUrl, attempt = 0)
                StreamEffect.Connect
            }
            StreamEvent.Connected -> {
                if (current !is StreamOutState.Connecting) return StreamEffect.None
                retries = 0
                state = StreamOutState.Live(displayUrl, sinceMs = nowMs())
                StreamEffect.None
            }
            is StreamEvent.Bitrate -> {
                if (current is StreamOutState.Live) state = current.copy(bitrateKbps = event.bps / 1000)
                StreamEffect.None
            }
            is StreamEvent.ConnectionFailed -> lost(current, event.reason.ifBlank { "Connection failed" })
            StreamEvent.Disconnected -> lost(current, "Disconnected")
            StreamEvent.AuthError -> {
                if (!current.isActive) return StreamEffect.None
                state = StreamOutState.Failed("The server rejected the credentials or stream key")
                StreamEffect.Teardown
            }
            StreamEvent.RetryDue -> {
                if (current !is StreamOutState.Reconnecting) return StreamEffect.None
                state = StreamOutState.Connecting(displayUrl, attempt = current.attempt)
                StreamEffect.Connect
            }
            StreamEvent.Stop -> {
                val wasActive = current.isActive
                state = StreamOutState.Idle
                if (wasActive) StreamEffect.Teardown else StreamEffect.None
            }
        }
    }

    private fun lost(current: StreamOutState, reason: String): StreamEffect {
        if (current !is StreamOutState.Connecting && current !is StreamOutState.Live) return StreamEffect.None
        if (!autoReconnect) {
            state = StreamOutState.Failed(reason)
            return StreamEffect.Teardown
        }
        val attempt = retries + 1
        val delay = policy.delayFor(attempt)
        if (delay == null) {
            state = StreamOutState.Failed("$reason (gave up after $retries retries)")
            return StreamEffect.Teardown
        }
        retries = attempt
        state = StreamOutState.Reconnecting(displayUrl, attempt, delay, reason)
        return StreamEffect.ScheduleRetry(delay)
    }
}
