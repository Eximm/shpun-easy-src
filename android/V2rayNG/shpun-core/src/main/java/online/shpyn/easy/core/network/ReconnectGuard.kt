package online.shpyn.easy.core.network

/**
 * Protection against reconnect loops when the network flaps (Wi-Fi <-> mobile, weak signal).
 *
 * 1. Debounce: a network change is acted on only after it stayed the same for [debounceMs].
 * 2. Rate limit: at most [maxInWindow] reconnects per [windowMs]; beyond that each further
 *    reconnect is delayed with exponential backoff (base [backoffBaseMs], capped at [backoffMaxMs]).
 *
 * Pure logic with an injected clock (milliseconds). Not thread-safe: call from one thread/actor.
 */
class ReconnectGuard(
    private val debounceMs: Long = 3_000,
    private val windowMs: Long = 5 * 60_000,
    private val maxInWindow: Int = 4,
    private val backoffBaseMs: Long = 10_000,
    private val backoffMaxMs: Long = 5 * 60_000,
) {
    private var pendingKind: NetworkKind? = null
    private var pendingSince: Long = 0
    private var actedKind: NetworkKind? = null
    private val attempts = ArrayDeque<Long>()
    private var overLimitStreak = 0

    /** Report the current underlying network. */
    fun onNetwork(kind: NetworkKind, nowMs: Long) {
        if (kind != pendingKind) {
            pendingKind = kind
            pendingSince = nowMs
        }
    }

    /**
     * Returns the network kind to reconnect for, if a stable change is pending and the rate limit
     * allows it now; otherwise null. When non-null the attempt is recorded.
     */
    fun poll(nowMs: Long): NetworkKind? {
        val kind = pendingKind ?: return null
        if (kind == actedKind) return null
        if (nowMs - pendingSince < debounceMs) return null
        if (nowMs < nextAllowedAt(nowMs)) return null
        record(nowMs)
        actedKind = kind
        return kind
    }

    /** Earliest time a reconnect is allowed, for scheduling the next [poll]. */
    fun nextAllowedAt(nowMs: Long): Long {
        prune(nowMs)
        if (attempts.size < maxInWindow) return nowMs
        val shift = overLimitStreak.coerceAtMost(20)
        val delay = (backoffBaseMs shl shift).coerceAtMost(backoffMaxMs)
        return attempts.last() + delay
    }

    /** Call after a manual user action (button press) — user intent resets the backoff. */
    fun resetByUser() {
        attempts.clear()
        overLimitStreak = 0
        actedKind = pendingKind
    }

    private fun record(nowMs: Long) {
        prune(nowMs)
        if (attempts.size >= maxInWindow) overLimitStreak++ else overLimitStreak = 0
        attempts.addLast(nowMs)
    }

    private fun prune(nowMs: Long) {
        while (attempts.isNotEmpty() && nowMs - attempts.first() > windowMs) attempts.removeFirst()
    }
}
