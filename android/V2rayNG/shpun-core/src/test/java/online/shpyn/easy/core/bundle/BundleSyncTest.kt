package online.shpyn.easy.core.bundle

import online.shpyn.easy.core.device.AppliedSlot
import online.shpyn.easy.core.device.DeviceProtocol
import online.shpyn.easy.core.device.DeviceState
import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.slots.SlotUrls
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class BundleSyncTest {
    private val fixture = File("../../../tests/contracts/device/two-bundles.json").readText()
    private val a = "00000000-0000-4000-8000-000000000002"
    private val b = "00000000-0000-4000-8000-000000000003"
    @Test
    fun `accept only restores the bundle named in the acknowledgement`() {
        val local = LocalBundles(emptyList(), null, setOf(a,b))
        val result = BundleSync.plan(state, local, true, b)!!
        assertEquals(listOf(b), result.records.map { it.id })
        assertTrue(a in result.deleted)
    }

    private val state get() = DeviceProtocol.parseDevice(fixture)!!

    private fun plan(local: LocalBundles, explicit: Boolean = false, s: DeviceState = state) = BundleSync.plan(s, local, explicit)!!

    @Test
    fun `contract fixture parses both bundles and the selected one`() {
        val s = state
        assertEquals(listOf(a, b), s.bundles!!.map { it.bundleId })
        assertEquals(a, s.activeBundleId)
        assertEquals(SlotUrls("https://example.invalid/wifi2", "https://backup.example.invalid/wifi2"), s.bundles!![1].slots[SlotId.WIFI]!!.urls)
    }

    @Test
    fun `empty phone adopts the server's selected bundle and stores the other one`() {
        val p = plan(LocalBundles(emptyList(), null, emptySet()))
        assertEquals(a, p.adopt)
        assertEquals(listOf(a, b), p.records.map { it.id })
        assertEquals(2, p.records[1].slots.size)
        assertNull(p.activeGrants)
    }

    @Test
    fun `never the first bundle in place of a missing selection`() {
        val noActive = DeviceProtocol.parseDevice(fixture.replace("\"activeBundleId\": \"$a\",", ""))!!
        assertNull(noActive.activeBundleId)
        assertNull(plan(LocalBundles(emptyList(), null, emptySet()), s = noActive).adopt)
    }

    @Test
    fun `the active bundle goes to the working slots, a new one is only added`() {
        val p = plan(LocalBundles(listOf(BundleRecord(a, BundleOrigin.APK, emptyList())), a, emptySet()))
        assertNull(p.adopt)
        assertEquals(setOf(SlotId.WIFI, SlotId.MOBILE), p.activeGrants!!.keys)
        assertEquals(BundleOrigin.APK, p.records.first { it.id == a }.origin) // deduplicated by UUID, origin kept
        assertEquals(listOf(a, b), p.records.map { it.id })
    }

    @Test
    fun `a bundle missing from the answer is kept`() {
        val local = BundleRecord("00000000-0000-4000-8000-000000000009", BundleOrigin.APK,
            listOf(BundleSlot(SlotId.WIFI, SlotUrls("https://x.example.invalid/w", "https://y.example.invalid/w"), null, null, 60)))
        val p = plan(LocalBundles(listOf(local), local.id, emptySet()))
        assertTrue(p.records.any { it.id == local.id })
        assertNull(p.activeGrants) // its server data is not in the answer: working slots untouched
    }

    @Test
    fun `a deleted bundle comes back only by an explicit action`() {
        val p = plan(LocalBundles(emptyList(), null, setOf(a)))
        assertEquals(listOf(b), p.records.map { it.id })
        assertNull(p.adopt) // the selected one was deleted here: no automatic restore
        val e = plan(LocalBundles(emptyList(), null, setOf(a)), explicit = true)
        assertEquals(a, e.adopt)
        assertTrue(a !in e.deleted)
    }

    @Test
    fun `inactive bundle keeps its data on the same revision and takes a newer one`() {
        val meta = PanelMeta(total = 0, expire = 1893456000)
        val stored = BundleRecord(b, BundleOrigin.SERVER, listOf(
            BundleSlot(SlotId.WIFI, SlotUrls("https://example.invalid/wifi2", "https://backup.example.invalid/wifi2"), AppliedSlot(1, "wifi2"), meta, 360)))
        val same = plan(LocalBundles(listOf(stored), a, emptySet())).records.first { it.id == b }
        assertEquals(meta, same.slot(SlotId.WIFI)!!.meta)
        assertEquals(360L, same.slot(SlotId.WIFI)!!.intervalMinutes)
        assertNotNull(same.slot(SlotId.MOBILE)) // the other mode is added

        val movedJson = fixture
            .replace("\"https://example.invalid/wifi2\"", "\"https://example.invalid/wifi3\"")
            .replace("\"https://backup.example.invalid/wifi2\"", "\"https://backup.example.invalid/wifi3\"")
        val moved = DeviceProtocol.parseDevice(movedJson)!!
        val bumped = DeviceProtocol.parseDevice(movedJson.replace(
            "\"revision\": 1,\n          \"subscriptionId\": \"wifi2\"", "\"revision\": 2,\n          \"subscriptionId\": \"wifi2\""))!!
        // Same revision with other URLs: stale, nothing replaced.
        assertEquals("https://example.invalid/wifi2", plan(LocalBundles(listOf(stored), a, emptySet()), s = moved)
            .records.first { it.id == b }.slot(SlotId.WIFI)!!.urls.primary)
        val newer = plan(LocalBundles(listOf(stored), a, emptySet()), s = bumped).records.first { it.id == b }.slot(SlotId.WIFI)!!
        assertEquals("https://example.invalid/wifi3", newer.urls.primary)
        assertNull(newer.meta) // panel data of the old address is not carried over
    }

    @Test
    fun `older server without bundles keeps the legacy path`() {
        val legacy = DeviceProtocol.parseDevice(File("../../../tests/contracts/device/bound.json").readText())!!
        assertNull(legacy.bundles)
        assertNull(BundleSync.plan(legacy, LocalBundles(emptyList(), null, emptySet()), false))
    }

    @Test
    fun `malformed bundles reject the answer`() {
        assertNull(DeviceProtocol.parseDevice(fixture.replace(b, a))) // duplicate bundle
        assertNull(DeviceProtocol.parseDevice(fixture.replace("\"bundleId\": \"$b\"", "\"bundleId\": \"nope\"")))
        assertNull(DeviceProtocol.parseDevice(fixture.replace("\"activeBundleId\": \"$a\"", "\"activeBundleId\": 5")))
    }
}
