package online.shpyn.easy.core.account

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class AccountTest {
    @Test
    fun `top up as the server sends it`() {
        val f = Forecast.parse("""{"scope":"account","status":"top_up","date":"2027-01-05 11:00:00","amount":300,"currency":"RUB"}""")
        assertEquals(Forecast.TopUp(BigDecimal(300), "RUB", "2027-01-05 11:00:00"), f)
    }

    @Test
    fun `covered means enough money, never unknown amount`() {
        assertEquals(Forecast.Covered(null), Forecast.parse("""{"scope":"account","status":"covered","amount":0,"date":"2027-01-05","currency":"RUB"}""").let { (it as Forecast.Covered).copy(date = null) })
        assertEquals(Forecast.Covered(null), Forecast.parse("""{"scope":"account","status":"covered"}"""))
    }

    @Test
    fun `missing or broken amount is unknown, not zero`() {
        listOf(
            """{"scope":"account","status":"unknown"}""",
            """{"scope":"account","status":"top_up","date":"2027-01-05","currency":"RUB"}""",
            """{"scope":"account","status":"top_up","amount":0,"date":"2027-01-05","currency":"RUB"}""",
            """{"scope":"account","status":"top_up","amount":-5,"date":"2027-01-05","currency":"RUB"}""",
            """{"scope":"account","status":"top_up","amount":"300","date":"2027-01-05","currency":"RUB"}""",
            """{"scope":"account","status":"top_up","amount":300,"currency":"RUB"}""",
            """{"scope":"account","status":"top_up","amount":300,"date":"soon","currency":"RUB"}""",
            """{"scope":"account","status":"top_up","amount":300,"date":"2027-01-05","currency":"rub"}""",
            """{"scope":"account","status":"covered","amount":10}""",
            """{"scope":"service","status":"covered"}""",
            """{"scope":"account","status":"paid"}""",
            """{}""", "[]", "not json", null,
        ).forEach { assertEquals(Forecast.Unknown, Forecast.parse(it), it) }
    }

    @Test
    fun `fractional amounts are kept exactly`() {
        val f = Forecast.parse("""{"scope":"account","status":"top_up","date":"2027-01-05","amount":149.90,"currency":"RUB"}""") as Forecast.TopUp
        assertEquals(0, BigDecimal("149.90").compareTo(f.amount))
    }

    @Test
    fun `news page drops broken and duplicate items`() {
        val page = NewsPage.parse(
            """{"items":[
              {"id":"a","ts":1800000000,"title":"Работы","message":"Ночью"},
              {"id":"a","ts":1800000000,"title":"Дубль","message":""},
              {"id":"","ts":1800000000,"title":"x"},
              {"id":"b","ts":"1800000000","title":"x"},
              {"id":"c","ts":1799999999,"title":"","message":""},
              {"id":"d","ts":1799999998,"message":"Только текст"}
            ],"next":{"beforeTs":1799999998,"beforeId":"d"}}""",
        )!!
        assertEquals(listOf("a", "d"), page.items.map { it.id })
        assertEquals("", page.items[1].title)
        assertEquals(NewsCursor(1799999998, "d"), page.next)
    }

    @Test
    fun `last page and broken pages`() {
        assertNull(NewsPage.parse("""{"items":[],"next":null}""")!!.next)
        assertNull(NewsPage.parse("""{"next":null}"""))
        assertNull(NewsPage.parse("<html>"))
    }

    @Test
    fun `errors stay in the cabinet and keep the last data`() {
        val ready = CabinetState.Ready(Forecast.Unknown, emptyList(), null)
        assertNull(CabinetState.afterResponse(200, CabinetState.Loading))
        assertEquals(CabinetState.SessionEnded, CabinetState.afterResponse(401, ready))
        assertEquals(CabinetState.Unavailable(ready), CabinetState.afterResponse(503, ready))
        assertEquals(CabinetState.Unavailable(ready), CabinetState.afterResponse(null, CabinetState.Unavailable(ready)))
        assertTrue(CabinetState.afterResponse(null, CabinetState.SignedOut) == CabinetState.Unavailable(null))
    }
}
