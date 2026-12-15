package online.shpyn.easy.core.schedule

import online.shpyn.easy.core.schedule.OverdueWatch.Timer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OverdueWatchTest {
    private val min = 60_000L
    private val t0 = 1_800_000_000_000L

    @Test
    fun `due right after the panel interval plus a short grace`() {
        val t = Timer(true, 60, t0)
        assertEquals(t0 + 65 * min, OverdueWatch.dueAt(t))
        assertFalse(OverdueWatch.shouldRun(t, t0 + 65 * min - 1))
        assertTrue(OverdueWatch.shouldRun(t, t0 + 65 * min))
    }

    @Test
    fun `off, no interval or never updated are not watched`() {
        assertNull(OverdueWatch.dueAt(Timer(false, 60, t0)))
        assertNull(OverdueWatch.dueAt(Timer(true, 0, t0)))
        assertNull(OverdueWatch.dueAt(Timer(true, 60, 0)))
        assertEquals(OverdueWatch.MAX_SLEEP_MS, OverdueWatch.sleepMs(listOf(Timer(false, 60, t0)), t0))
    }

    @Test
    fun `sleeps until the nearest of two modes, within bounds`() {
        val wifi = Timer(true, 360, t0)
        val mobile = Timer(true, 60, t0 + 10 * min)
        assertEquals(55 * min, OverdueWatch.sleepMs(listOf(wifi, mobile), t0 + 20 * min))
        assertEquals(OverdueWatch.MIN_SLEEP_MS, OverdueWatch.sleepMs(listOf(mobile), t0 + 300 * min)) // overdue: soon
        assertEquals(OverdueWatch.MAX_SLEEP_MS, OverdueWatch.sleepMs(listOf(wifi), t0)) // far: capped
    }

    @Test
    fun `temporary failures back off, then wait an interval`() {
        val overdue = t0 + 120 * min
        fun after(failures: Int) = OverdueWatch.dueAt(Timer(true, 60, t0, overdue, failures))
        assertEquals(overdue + 5 * min, after(1))
        assertEquals(overdue + 10 * min, after(2))
        assertEquals(overdue + 20 * min, after(3))
        assertEquals(overdue + 60 * min, after(4))
        assertEquals(overdue + 60 * min, after(9))
    }

    @Test
    fun `a panel refusal is not retried before an interval`() {
        val overdue = t0 + 120 * min
        assertEquals(overdue + 60 * min, OverdueWatch.dueAt(Timer(true, 60, t0, overdue, 1, refused = true)))
    }

    @Test
    fun `a success after the attempt resets the backoff`() {
        val t = Timer(true, 60, t0 + 200 * min, lastAttemptMs = t0 + 100 * min, failures = 4)
        assertEquals(t0 + 265 * min, OverdueWatch.dueAt(t))
    }

    @Test
    fun `fresh check under the lease`() {
        assertTrue(OverdueWatch.isFresh(60, t0, t0 + 29 * min))
        assertFalse(OverdueWatch.isFresh(60, t0, t0 + 30 * min))
        assertFalse(OverdueWatch.isFresh(60, t0 + 10 * min, t0)) // clock moved back
        assertFalse(OverdueWatch.isFresh(0, t0, t0))
        assertFalse(OverdueWatch.isFresh(60, 0, t0))
    }
}
