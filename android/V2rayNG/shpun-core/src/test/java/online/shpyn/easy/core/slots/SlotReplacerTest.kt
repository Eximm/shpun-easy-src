package online.shpyn.easy.core.slots

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SlotReplacerTest {

    /** In-memory model of the slot storage, including metadata and per-server statistics. */
    private class FakeStorage : SlotStorage {
        data class Slot(val url: String, val title: String?, val servers: List<String>, val expire: Long, val stats: Map<String, Long>, val fallback: String? = null)

        val slots = mutableMapOf<SlotId, Slot>()
        val staging = mutableMapOf<SlotId, Slot>()
        var remote: (String) -> Slot? = { null }
        var throwOnFetch = false

        override fun currentUrl(slot: SlotId) = slots[slot]?.url
        override fun writeNew(slot: SlotId, urls: SlotUrls, title: String?) {
            slots[slot] = Slot(urls.primary, title, emptyList(), 0, emptyMap(), urls.fallback)
        }
        override fun updateMeta(slot: SlotId, title: String?, fallback: String?) {
            val s = slots.getValue(slot)
            slots[slot] = s.copy(title = title ?: s.title, fallback = fallback ?: s.fallback)
        }
        override fun fetchStaged(slot: SlotId, urls: SlotUrls, title: String?): Boolean {
            if (throwOnFetch) throw java.io.IOException("network")
            val got = (remote(urls.primary) ?: urls.fallback?.let(remote))?.copy(url = urls.primary, fallback = urls.fallback) ?: return false
            staging[slot] = got
            return got.servers.isNotEmpty()
        }
        override fun commitStaged(slot: SlotId, title: String?) {
            val s = staging.remove(slot)!!
            slots[slot] = s.copy(title = title ?: s.title, stats = emptyMap())
        }
        override fun discardStaged(slot: SlotId) {
            staging.remove(slot)
        }
    }

    private val working = FakeStorage.Slot("https://a.example/old", "Wi-Fi", listOf("s1", "s2"), 1_800_000_000, mapOf("s1" to 120L))

    @Test
    fun `empty slot is created without fetching`() {
        val st = FakeStorage()
        assertEquals(SlotChange.CREATED, SlotReplacer(st).assign(SlotId.WIFI, "https://a.example/x", null))
        assertEquals("https://a.example/x", st.slots[SlotId.WIFI]!!.url)
    }

    @Test
    fun `same url keeps servers and statistics`() {
        val st = FakeStorage().apply { slots[SlotId.WIFI] = working }
        assertEquals(SlotChange.UNCHANGED, SlotReplacer(st).assign(SlotId.WIFI, working.url, null))
        assertEquals(working, st.slots[SlotId.WIFI])
    }

    @Test
    fun `failed replacement keeps the working slot and its metadata`() {
        val st = FakeStorage().apply { slots[SlotId.WIFI] = working; remote = { null } }
        assertEquals(SlotChange.REPLACEMENT_FAILED, SlotReplacer(st).assign(SlotId.WIFI, "https://a.example/new", "X"))
        assertEquals(working, st.slots[SlotId.WIFI])
        assertEquals(emptyMap<SlotId, FakeStorage.Slot>(), st.staging)
    }

    @Test
    fun `empty or throwing replacement keeps the working slot`() {
        val empty = FakeStorage().apply {
            slots[SlotId.WIFI] = working
            remote = { FakeStorage.Slot(it, null, emptyList(), 0, emptyMap()) }
        }
        assertEquals(SlotChange.REPLACEMENT_FAILED, SlotReplacer(empty).assign(SlotId.WIFI, "https://a.example/new", null))
        assertEquals(working, empty.slots[SlotId.WIFI])

        val throwing = FakeStorage().apply { slots[SlotId.WIFI] = working; throwOnFetch = true }
        assertEquals(SlotChange.REPLACEMENT_FAILED, SlotReplacer(throwing).assign(SlotId.WIFI, "https://a.example/new", null))
        assertEquals(working, throwing.slots[SlotId.WIFI])
    }

    @Test
    fun `successful replacement resets old statistics and metadata`() {
        val st = FakeStorage().apply {
            slots[SlotId.WIFI] = working
            remote = { FakeStorage.Slot(it, "New", listOf("n1"), 1_900_000_000, emptyMap()) }
        }
        assertEquals(SlotChange.REPLACED, SlotReplacer(st).assign(SlotId.WIFI, "https://a.example/new", null))
        val s = st.slots.getValue(SlotId.WIFI)
        assertEquals("https://a.example/new", s.url)
        assertEquals(listOf("n1"), s.servers)
        assertEquals(1_900_000_000, s.expire)
        assertEquals(emptyMap<String, Long>(), s.stats)
    }

    @Test
    fun `replacing one slot never touches the other`() {
        val other = working.copy(url = "https://b.example/m")
        val st = FakeStorage().apply {
            slots[SlotId.WIFI] = working
            slots[SlotId.MOBILE] = other
            remote = { FakeStorage.Slot(it, null, listOf("n1"), 0, emptyMap()) }
        }
        SlotReplacer(st).assign(SlotId.WIFI, "https://a.example/new", null)
        assertEquals(other, st.slots[SlotId.MOBILE])
    }

    @Test
    fun `addresses are stored as a pair and roles never swap`() {
        val st = FakeStorage()
        SlotReplacer(st).assign(SlotId.WIFI, SlotUrls("https://a.example/t", "https://b.example/t"), null)
        assertEquals("https://a.example/t", st.slots[SlotId.WIFI]!!.url)
        assertEquals("https://b.example/t", st.slots[SlotId.WIFI]!!.fallback)
    }

    @Test
    fun `same primary updates the backup address without refetching`() {
        val st = FakeStorage().apply { slots[SlotId.WIFI] = working; throwOnFetch = true }
        assertEquals(SlotChange.UNCHANGED, SlotReplacer(st).assign(SlotId.WIFI, SlotUrls(working.url, "https://b.example/t"), null))
        assertEquals(working.copy(fallback = "https://b.example/t"), st.slots[SlotId.WIFI])
    }

    @Test
    fun `absent backup never clears the stored one`() {
        val st = FakeStorage().apply { slots[SlotId.WIFI] = working.copy(fallback = "https://b.example/t") }
        assertEquals(SlotChange.UNCHANGED, SlotReplacer(st).assign(SlotId.WIFI, working.url, null))
        assertEquals("https://b.example/t", st.slots[SlotId.WIFI]!!.fallback)
    }

    @Test
    fun `replacement verified through the backup keeps the new primary as primary`() {
        val fresh = FakeStorage.Slot("ignored", "Wi-Fi", listOf("n1"), 1_900_000_000, emptyMap())
        val st = FakeStorage().apply {
            slots[SlotId.WIFI] = working
            remote = { if (it == "https://b.example/new") fresh else null }
        }
        assertEquals(SlotChange.REPLACED, SlotReplacer(st).assign(SlotId.WIFI, SlotUrls("https://a.example/new", "https://b.example/new"), null))
        assertEquals("https://a.example/new", st.slots[SlotId.WIFI]!!.url)
        assertEquals("https://b.example/new", st.slots[SlotId.WIFI]!!.fallback)
    }

    @Test
    fun `backup equal to primary is refused`() {
        org.junit.jupiter.api.assertThrows<IllegalArgumentException> { SlotUrls("https://a.example/t", "https://a.example/t") }
    }
}
