package online.shpyn.easy.core.ping

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** #57: one ping press over synthetic servers; no Android, no network. */
class PingSeriesTest {
    // Synthetic ids: three full Xray profiles (AUTO LTE + two reserves), one plain link.
    private val auto = "custom-auto"
    private val r1 = "custom-r1"
    private val r2 = "custom-r2"
    private val plain = "vless-1"

    @Test
    fun `full profiles skip TCP, each real result fills its row at once`() {
        val s = PingSeries(1, listOf(auto, r1, r2), quickIds = emptyList(), startedAtMs = 1_000)
        assertEquals(setOf(auto, r1, r2), s.waiting)
        assertEquals(120L, s.onResult(s.realRequest, auto, 120, 1_400))
        assertEquals(400L, s.firstResultAtMs!! - s.startedAtMs)
        assertEquals(setOf(r1, r2), s.waiting)
        assertFalse(s.finished)
    }

    @Test
    fun `no answer and not measured are different`() {
        val s = PingSeries(1, listOf(auto, r1, r2), emptyList(), 0)
        s.onResult(s.realRequest, auto, -1, 12_000) // the core timed out: a verdict
        assertTrue(s.onPassEnd(s.realRequest, 13_000)) // cancelled before r1 and r2
        assertEquals(mapOf(auto to -1L), s.values)
        assertEquals(setOf(r1, r2), s.unmeasured)
        assertTrue(s.waiting.isEmpty())
    }

    @Test
    fun `TCP number shows first, the real one replaces it, a late TCP never overwrites`() {
        val s = PingSeries(1, listOf(plain), listOf(plain), 0)
        assertEquals(40L, s.onResult(s.tcpRequest, plain, 40, 300))
        assertEquals(95L, s.onResult(s.realRequest, plain, 95, 2_000))
        assertNull(s.onResult(s.tcpRequest, plain, 30, 2_100))
        assertEquals(95L, s.values[plain])
    }

    @Test
    fun `a TCP miss is not a verdict`() {
        val s = PingSeries(1, listOf(plain), listOf(plain), 0)
        assertNull(s.onResult(s.tcpRequest, plain, -1, 300))
        assertEquals(setOf(plain), s.waiting)
    }

    @Test
    fun `the end of the TCP pass does not end the check`() {
        val s = PingSeries(1, listOf(plain, auto), listOf(plain), 0)
        assertFalse(s.onPassEnd(s.tcpRequest, 1_000))
        assertFalse(s.finished)
        assertTrue(s.onPassEnd(s.realRequest, 20_000))
        assertTrue(s.finished)
    }

    @Test
    fun `messages of an older press change nothing`() {
        val old = PingSeries(1, listOf(auto), emptyList(), 0)
        val now = PingSeries(2, listOf(auto), emptyList(), 5_000)
        assertFalse(now.owns(old.realRequest))
        assertNull(now.onResult(old.realRequest, auto, 80, 6_000))
        assertFalse(now.onPassEnd(old.realRequest, 6_000))
        assertEquals(setOf(auto), now.waiting)
    }

    @Test
    fun `results after the end and a second end change nothing`() {
        val s = PingSeries(1, listOf(auto, r1), emptyList(), 0)
        s.onPassEnd(s.realRequest, 1_000)
        assertNull(s.onResult(s.realRequest, auto, 50, 1_100))
        assertFalse(s.onPassEnd(s.realRequest, 1_200))
        assertEquals(setOf(auto, r1), s.unmeasured)
    }

    @Test
    fun `watchdog ends a check whose test process died`() {
        val s = PingSeries(1, listOf(auto, r1, r2), emptyList(), 0)
        s.onResult(s.realRequest, auto, 210, 3_000)
        s.abandon(PingSeries.limitMs(3))
        assertTrue(s.finished)
        assertEquals(setOf(r1, r2), s.unmeasured)
        assertEquals(PingSeries.limitMs(3), s.endedAtMs)
    }

    @Test
    fun `the server in use is checked first`() {
        assertEquals(listOf(r1, auto, r2), PingSeries.order(listOf(auto, r1, r2), listOf(r1, auto)))
        assertEquals(listOf(auto, r1, r2), PingSeries.order(listOf(auto, r1, r2), listOf(null, "gone")))
    }

    @Test
    fun `time limit covers one core timeout per server and is capped`() {
        assertEquals(58_000L, PingSeries.limitMs(3))
        assertEquals(PingSeries.MAX_LIMIT_MS, PingSeries.limitMs(40))
    }
}
