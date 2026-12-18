package online.shpyn.easy.core.split

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** #62: list logic of the split tunnelling screen over synthetic apps. */
class SplitAppsTest {
    private val self = "online.shpyn.easy"
    private val bank = SplitApps.App("ru.example.bank", "Банк")
    private val maps = SplitApps.App("com.example.maps", "Карты")
    private val alpha = SplitApps.App("com.example.alpha", "alpha")
    private val apps = listOf(maps, bank, alpha)

    @Test
    fun `by name, any case`() {
        assertEquals(listOf(alpha, bank, maps), SplitApps.visible(apps, "", emptySet()))
    }

    @Test
    fun `apps sent direct come first`() {
        assertEquals(listOf(maps, alpha, bank), SplitApps.visible(apps, "", setOf(maps.pkg)))
    }

    @Test
    fun `search by name or package`() {
        assertEquals(listOf(bank), SplitApps.visible(apps, " бАнк ", emptySet()))
        assertEquals(listOf(bank), SplitApps.visible(apps, "ru.example", emptySet()))
        assertEquals(emptyList<SplitApps.App>(), SplitApps.visible(apps, "нет такого", emptySet()))
    }

    @Test
    fun `candidates keep direct apps without a launcher icon and drop ourselves`() {
        val service = SplitApps.App("com.example.service", "Служба")
        val me = SplitApps.App(self, "Shpun Easy")
        assertEquals(listOf(maps, service), SplitApps.candidates(listOf(maps, me), listOf(service, maps), self))
    }

    @Test
    fun `removed apps and ourselves are dropped on save`() {
        assertEquals(setOf(bank.pkg), SplitApps.cleaned(setOf(bank.pkg, "gone.app", self), setOf(bank.pkg, self), self))
    }
}
