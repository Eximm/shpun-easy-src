package online.shpyn.easy.core.device

import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.slots.SlotUrls
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DeviceProtocolTest {
    private val id = "0b6f3c1e-2d4a-4f6b-8c9d-1e2f3a4b5c6d"
    private val req = "1a2b3c4d-5e6f-4a1b-8c2d-3e4f5a6b7c8d"
    private val token = "A".repeat(43)

    private fun device(state: String = "bound", extra: String = "", slots: String = "{}") =
        """{"deviceId":"$id","code":"012345","revision":3,"state":"$state"$extra,"slots":$slots,"endpoints":{"primary":"https://a.example.invalid","backup":"https://b.example.invalid"}}"""

    private val activeWifi = """{"wifi":{"revision":2,"subscriptionId":"w","status":"active","url":"https://a.example.invalid/t1","fallbackUrl":"https://b.example.invalid/t1"}}"""

    @Test
    fun `code keeps leading zeros and is shown in two groups`() {
        assertTrue(DeviceCode.isValid("012345"))
        assertEquals("012 345", DeviceCode.display("012345"))
        for (bad in listOf("12345", "1234567", "12 345", "12345a", "", null)) assertFalse(DeviceCode.isValid(bad), "$bad")
    }

    @Test
    fun `proof message matches the contract byte for byte`() {
        assertArrayEquals("shpun-easy-register/v1\nNONCE\n0123456789abcdef0123456789abcdef".toByteArray(),
            RegistrationProof.message("NONCE", "0123456789abcdef0123456789abcdef"))
    }

    @Test
    fun `registration answer is parsed with its token`() {
        val r = DeviceProtocol.parseRegistration("""{"deviceId":"$id","code":"000123","revision":1,"state":"unbound","deviceToken":"$token"}""")!!
        assertEquals("000123", r.code)
        assertEquals(token, r.token)
        assertEquals(DeviceState.Kind.UNBOUND, r.state)
        assertNull(DeviceProtocol.parseRegistration("""{"deviceId":"$id","code":"000123","revision":1,"state":"unbound","deviceToken":"short"}"""))
    }

    @Test
    fun `bound device with an active slot`() {
        val d = DeviceProtocol.parseDevice(device(slots = activeWifi))!!
        assertEquals(DeviceState.Kind.BOUND, d.kind)
        val w = d.slots[SlotId.WIFI]!!
        assertEquals(SlotUrls("https://a.example.invalid/t1", "https://b.example.invalid/t1"), w.urls)
        assertFalse(d.slots.containsKey(SlotId.MOBILE)) // omitted = untouched
    }

    @Test
    fun `pending carries the buyer mask and request`() {
        val d = DeviceProtocol.parseDevice(device("pending", ""","pending":{"requestId":"$req","buyer":"T***1","expiresAt":2000}"""))!!
        assertEquals(DeviceState.Pending(req, "T***1", 2000), d.pending)
        assertNull(DeviceProtocol.parseDevice(device("pending"))) // pending without request
    }

    @Test
    fun `malformed answers are rejected as a whole`() {
        val bad = listOf(
            device(slots = activeWifi.replace("https://b.example.invalid/t1", "http://b.example.invalid/t1")),
            device(slots = activeWifi.replace(",\"fallbackUrl\":\"https://b.example.invalid/t1\"", "")),
            device(slots = activeWifi.replace("https://b.example.invalid/t1", "https://a.example.invalid/t1")),
            device(state = "weird"),
            device().replace("012345", "12345"),
            device().replace(id, "not-a-uuid"),
            "[]", "not json",
        )
        for (b in bad) assertNull(DeviceProtocol.parseDevice(b), b)
    }

    @Test
    fun `unknown status is kept as unknown, not as a command`() {
        val d = DeviceProtocol.parseDevice(device(slots = """{"mobile":{"revision":5,"subscriptionId":"m","status":"brand_new"}}"""))!!
        assertEquals(SlotAction.Keep(DeviceState.Status.UNKNOWN), SlotPolicy.decide(d.slots[SlotId.MOBILE]!!, null))
    }

    private fun grant(rev: Long, status: DeviceState.Status, sub: String = "w", deletion: Boolean = false, urls: SlotUrls? = null) =
        DeviceState.SlotGrant(rev, sub, status, urls, deletion)

    @Test
    fun `slot policy applies only newer revisions`() {
        val urls = SlotUrls("https://a.example.invalid/t", "https://b.example.invalid/t")
        assertEquals(SlotAction.Apply(urls), SlotPolicy.decide(grant(2, DeviceState.Status.ACTIVE, urls = urls), AppliedSlot(1, "w")))
        assertEquals(SlotAction.Stale, SlotPolicy.decide(grant(1, DeviceState.Status.ACTIVE, urls = urls), AppliedSlot(1, "w")))
        assertEquals(SlotAction.Stale, SlotPolicy.decide(grant(1, DeviceState.Status.REVOKED), AppliedSlot(3, "w")))
        // A rebind to another subscription comes with a newer revision and replaces the slot.
        assertEquals(SlotAction.Apply(urls), SlotPolicy.decide(grant(4, DeviceState.Status.ACTIVE, sub = "w2", urls = urls), AppliedSlot(3, "w")))
    }

    @Test
    fun `deletion needs confirmation, a newer revision and the same subscription`() {
        assertEquals(SlotAction.Delete, SlotPolicy.decide(grant(5, DeviceState.Status.DELETED, deletion = true), AppliedSlot(4, "w")))
        assertEquals(SlotAction.Keep(DeviceState.Status.DELETED), SlotPolicy.decide(grant(5, DeviceState.Status.DELETED), AppliedSlot(4, "w")))
        assertEquals(SlotAction.Keep(DeviceState.Status.DELETED), SlotPolicy.decide(grant(5, DeviceState.Status.DELETED, sub = "other", deletion = true), AppliedSlot(4, "w")))
        assertEquals(SlotAction.Keep(DeviceState.Status.DELETED), SlotPolicy.decide(grant(5, DeviceState.Status.DELETED, deletion = true), null))
    }

    @Test
    fun `expiry and temporary problems keep the slot`() {
        for (s in listOf(DeviceState.Status.EXPIRED, DeviceState.Status.TRAFFIC_EXHAUSTED, DeviceState.Status.DEVICE_LIMIT,
            DeviceState.Status.TEMPORARILY_UNAVAILABLE, DeviceState.Status.INVALID_RESPONSE)) {
            assertEquals(SlotAction.Keep(s), SlotPolicy.decide(grant(9, s), AppliedSlot(1, "w")))
        }
        assertEquals(SlotAction.Revoke, SlotPolicy.decide(grant(9, DeviceState.Status.REVOKED), AppliedSlot(1, "w")))
    }

    @Test
    fun `a deleted subscription comes back only by an explicit action, even with the old revision`() {
        val urls = SlotUrls("https://a.example.invalid/t", "https://b.example.invalid/t")
        val same = grant(3, DeviceState.Status.ACTIVE, urls = urls)
        val newer = grant(4, DeviceState.Status.ACTIVE, urls = urls)
        val applied = AppliedSlot(3, "w")
        // Restart or background sync after deletion: nothing comes back, not even on a newer revision.
        assertEquals(SlotAction.Stale, SlotPolicy.decide(same, applied, LocalSlot.DELETED_BY_USER))
        assertEquals(SlotAction.Stale, SlotPolicy.decide(newer, applied, LocalSlot.DELETED_BY_USER))
        // Explicit re-binding of the same bundle with the old revision.
        assertEquals(SlotAction.Apply(urls), SlotPolicy.decide(same, applied, LocalSlot.DELETED_BY_USER, explicit = true))
        assertEquals(SlotAction.Apply(urls), SlotPolicy.decide(same, applied, LocalSlot.EMPTY, explicit = true))
        // Explicit never overrides a present slot, nor brings back an inactive one.
        assertEquals(SlotAction.Stale, SlotPolicy.decide(same, applied, LocalSlot.PRESENT, explicit = true))
        assertEquals(SlotAction.Stale, SlotPolicy.decide(grant(3, DeviceState.Status.EXPIRED), applied, LocalSlot.DELETED_BY_USER, explicit = true))
    }
}
