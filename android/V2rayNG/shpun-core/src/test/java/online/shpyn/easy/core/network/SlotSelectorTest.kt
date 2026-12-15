package online.shpyn.easy.core.network

import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.slots.SlotProblem
import online.shpyn.easy.core.slots.SlotStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SlotSelectorTest {
    private val now = 1_000L
    private fun ok(id: SlotId) = id to SlotStatus(id, true, 0, 3)
    private fun expired(id: SlotId) = id to SlotStatus(id, true, 500, 3)
    private val both = mapOf(ok(SlotId.WIFI), ok(SlotId.MOBILE))

    @Test
    fun `auto picks slot by network type`() {
        assertEquals(SlotChoice.Use(SlotId.WIFI, false), SlotSelector.choose(ConnectionMode.AUTO, NetworkKind.WIFI, both, now))
        assertEquals(SlotChoice.Use(SlotId.MOBILE, false), SlotSelector.choose(ConnectionMode.AUTO, NetworkKind.CELLULAR, both, now))
        assertEquals(SlotChoice.Use(SlotId.WIFI, false), SlotSelector.choose(ConnectionMode.AUTO, NetworkKind.ETHERNET, both, now))
    }

    @Test
    fun `auto falls back visibly when preferred slot is unusable`() {
        val slots = mapOf(expired(SlotId.MOBILE), ok(SlotId.WIFI))
        assertEquals(SlotChoice.Use(SlotId.WIFI, true), SlotSelector.choose(ConnectionMode.AUTO, NetworkKind.CELLULAR, slots, now))
    }

    @Test
    fun `auto without fallback reports the preferred slot problem`() {
        val slots = mapOf(expired(SlotId.MOBILE), ok(SlotId.WIFI))
        assertEquals(
            SlotChoice.NoSubscription(SlotId.MOBILE, SlotProblem.EXPIRED),
            SlotSelector.choose(ConnectionMode.AUTO, NetworkKind.CELLULAR, slots, now, allowAutoFallback = false),
        )
    }

    @Test
    fun `manual mode never switches to the other slot`() {
        val onlyWifi = mapOf(ok(SlotId.WIFI))
        assertEquals(
            SlotChoice.NoSubscription(SlotId.MOBILE, SlotProblem.MISSING),
            SlotSelector.choose(ConnectionMode.MOBILE, NetworkKind.CELLULAR, onlyWifi, now),
        )
        // manual Wi-Fi subscription is used even on cellular: the user chose it
        assertEquals(SlotChoice.Use(SlotId.WIFI, false), SlotSelector.choose(ConnectionMode.WIFI, NetworkKind.CELLULAR, onlyWifi, now))
    }

    @Test
    fun `expiry of one slot does not block the other`() {
        val slots = mapOf(expired(SlotId.WIFI), ok(SlotId.MOBILE))
        assertEquals(SlotChoice.Use(SlotId.MOBILE, false), SlotSelector.choose(ConnectionMode.MOBILE, NetworkKind.WIFI, slots, now))
    }

    @Test
    fun `no network and empty slots`() {
        assertEquals(SlotChoice.NoNetwork, SlotSelector.choose(ConnectionMode.AUTO, NetworkKind.NONE, both, now))
        assertEquals(
            SlotChoice.NoSubscription(SlotId.WIFI, SlotProblem.MISSING),
            SlotSelector.choose(ConnectionMode.AUTO, NetworkKind.WIFI, emptyMap(), now),
        )
        val noServers = mapOf(SlotId.WIFI to SlotStatus(SlotId.WIFI, true, 0, 0))
        assertEquals(
            SlotChoice.NoSubscription(SlotId.WIFI, SlotProblem.NO_SERVERS),
            SlotSelector.choose(ConnectionMode.WIFI, NetworkKind.WIFI, noServers, now),
        )
    }
}
