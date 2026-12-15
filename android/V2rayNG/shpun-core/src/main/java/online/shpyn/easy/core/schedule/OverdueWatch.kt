package online.shpyn.easy.core.schedule

/**
 * #25: when the VPN service catches up a subscription update that Android's job scheduler is holding back.
 * Pure; times are epoch ms.
 */
object OverdueWatch {
    /** The worker gets this much time after its own due moment before the service steps in. */
    const val GRACE_MS = 5 * 60_000L
    /** Never wake more often than this, never sleep longer than [MAX_SLEEP_MS]. */
    const val MIN_SLEEP_MS = 60_000L
    const val MAX_SLEEP_MS = 60 * 60_000L
    /** Temporary failures back off 5, 10, 20, 40 min, then wait the panel interval. */
    const val FIRST_BACKOFF_MS = 5 * 60_000L
    const val MAX_FAILURES = 4

    /** One mode on the phone. [lastAttemptMs]/[failures]/[refused] describe the service's own catch-ups. */
    data class Timer(
        val autoUpdate: Boolean,
        val intervalMinutes: Long,
        val lastUpdatedMs: Long,
        val lastAttemptMs: Long = 0,
        val failures: Int = 0,
        val refused: Boolean = false,
    )

    /** When the service should update this mode; null: not watched (off, no interval, never updated). */
    fun dueAt(t: Timer): Long? {
        if (!t.autoUpdate || t.intervalMinutes <= 0 || t.lastUpdatedMs <= 0) return null
        val interval = t.intervalMinutes * 60_000L
        val due = t.lastUpdatedMs + interval + GRACE_MS
        if (t.lastAttemptMs <= 0 || t.lastAttemptMs < t.lastUpdatedMs) return due
        // A refusal of the panel (HWID, limit, service profile) and repeated failures wait a whole interval.
        val wait = if (t.refused || t.failures >= MAX_FAILURES) interval
        else (FIRST_BACKOFF_MS shl (t.failures - 1).coerceAtLeast(0)).coerceAtMost(interval)
        return maxOf(due, t.lastAttemptMs + wait)
    }

    fun shouldRun(t: Timer, now: Long): Boolean = dueAt(t)?.let { now >= it } == true

    /** Sleep until the nearest due mode, within [MIN_SLEEP_MS]..[MAX_SLEEP_MS]; nothing watched: the maximum. */
    fun sleepMs(timers: Collection<Timer>, now: Long): Long =
        (timers.mapNotNull { dueAt(it) }.minOrNull()?.minus(now) ?: MAX_SLEEP_MS).coerceIn(MIN_SLEEP_MS, MAX_SLEEP_MS)

    /**
     * Read again under the update lease: another runner (the worker, a manual update) may have finished while
     * this one waited. Fresh = updated less than half an interval ago; a clock moved back is not fresh.
     */
    fun isFresh(intervalMinutes: Long, lastUpdatedMs: Long, now: Long): Boolean {
        if (intervalMinutes <= 0 || lastUpdatedMs <= 0) return false
        val age = now - lastUpdatedMs
        return age in 0 until intervalMinutes * 60_000L / 2
    }
}
