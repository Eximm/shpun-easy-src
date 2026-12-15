package online.shpyn.easy.core.network

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReconnectGuardTest {

    @Test
    fun `change is acted on only after debounce`() {
        val g = ReconnectGuard(debounceMs = 3_000)
        g.onNetwork(NetworkKind.WIFI, 0)
        assertNull(g.poll(1_000))
        assertEquals(NetworkKind.WIFI, g.poll(3_000))
        assertNull(g.poll(10_000)) // same network, nothing to do
    }

    @Test
    fun `flapping inside debounce window causes no reconnect`() {
        val g = ReconnectGuard(debounceMs = 3_000)
        var t = 0L
        repeat(20) { i ->
            g.onNetwork(if (i % 2 == 0) NetworkKind.WIFI else NetworkKind.CELLULAR, t)
            assertNull(g.poll(t))
            t += 1_000
        }
    }

    @Test
    fun `rate limit applies exponential backoff`() {
        val g = ReconnectGuard(debounceMs = 0, windowMs = 60_000, maxInWindow = 2, backoffBaseMs = 10_000, backoffMaxMs = 40_000)
        var t = 0L
        fun change(k: NetworkKind) { g.onNetwork(k, t) }
        change(NetworkKind.WIFI); assertEquals(NetworkKind.WIFI, g.poll(t))
        t += 100; change(NetworkKind.CELLULAR); assertEquals(NetworkKind.CELLULAR, g.poll(t))
        t += 100; change(NetworkKind.WIFI)
        assertNull(g.poll(t)) // limit reached
        assertEquals(100 + 10_000L, g.nextAllowedAt(t))
        t = 10_100; assertEquals(NetworkKind.WIFI, g.poll(t))
        t += 100; change(NetworkKind.CELLULAR)
        assertEquals(10_100 + 20_000L, g.nextAllowedAt(t)) // doubled
        assertTrue(g.poll(t) == null)
    }

    @Test
    fun `user action resets backoff`() {
        val g = ReconnectGuard(debounceMs = 0, windowMs = 60_000, maxInWindow = 1)
        g.onNetwork(NetworkKind.WIFI, 0); g.poll(0)
        g.onNetwork(NetworkKind.CELLULAR, 10); assertNull(g.poll(10))
        g.resetByUser()
        g.onNetwork(NetworkKind.WIFI, 20); assertEquals(NetworkKind.WIFI, g.poll(20))
    }
}
