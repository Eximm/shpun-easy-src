package online.shpyn.easy.core.servers

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ServerPickerTest {
    private fun s(id: String, host: String? = "$id.example.invalid", delay: Long = 0, custom: Boolean = false) =
        ServerEntry(id, host, custom, delay)

    @Test
    fun `service entries are hidden and never chosen`() {
        val list = listOf(s("p1", "0.0.0.0", 5), s("p2", "::"), s("p3", " [::] "), s("ok", delay = 90))
        assertEquals(listOf("ok"), ServerPicker.usable(list).map { it.id })
        assertEquals("ok", ServerPicker.choose(list, manualId = "p1"))
    }

    @Test
    fun `custom json profile without host stays usable`() {
        assertEquals("j", ServerPicker.choose(listOf(s("j", host = null, custom = true)), null))
    }

    @Test
    fun `auto picks the fastest answered server`() {
        val list = listOf(s("a", delay = 120), s("b", delay = -1), s("c", delay = 48), s("d"))
        assertEquals("c", ServerPicker.choose(list, null))
    }

    @Test
    fun `auto without measurements keeps subscription order`() {
        assertEquals("a", ServerPicker.choose(listOf(s("a"), s("b", delay = -1)), null))
    }

    @Test
    fun `manual choice wins and falls back to auto when it disappears`() {
        val list = listOf(s("a", delay = 40), s("b", delay = 200))
        assertEquals("b", ServerPicker.choose(list, "b"))
        assertEquals("a", ServerPicker.choose(list, "gone"))
    }

    @Test
    fun `full json subscription keeps the panel order and ignores ping`() {
        val list = listOf(
            s("auto", host = null, delay = 82, custom = true),
            s("ru-youtube", host = null, delay = 20, custom = true),
            s("fi", host = null, delay = 0, custom = true),
        )
        assertEquals("auto", ServerPicker.choose(list, null))
        assertEquals("ru-youtube", ServerPicker.choose(list, "ru-youtube"))
    }

    @Test
    fun `nothing usable gives null`() {
        assertNull(ServerPicker.choose(listOf(s("p", "0.0.0.0")), null))
        assertNull(ServerPicker.choose(emptyList(), null))
    }
}
