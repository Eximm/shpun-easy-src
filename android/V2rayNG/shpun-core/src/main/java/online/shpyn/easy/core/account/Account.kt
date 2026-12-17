package online.shpyn.easy.core.account

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.math.BigDecimal

/**
 * Owner cabinet (#33): data of the whole account, available only after the owner signed in to ShpunApp.
 * A device token, binding code, HWID or subscription link never reaches these answers.
 *
 * Kept apart from the VPN: subscription term, traffic reset and this forecast are three different dates.
 */
sealed class Forecast {
    /** No data, malformed data or a field missing: never shown as "nothing to pay". */
    data object Unknown : Forecast()

    /** The balance covers the nearest charge: "Средств достаточно". [date] when the server names it. */
    data class Covered(val date: String?) : Forecast()

    /** [amount] is to be topped up by [date] for all services of that day; it never authorizes a payment. */
    data class TopUp(val amount: BigDecimal, val currency: String, val date: String) : Forecast()

    companion object {
        private val CURRENCY = Regex("^[A-Z]{3}$")
        private val DATE = Regex("^\\d{4}-\\d{2}-\\d{2}([ T]\\d{2}:\\d{2}(:\\d{2})?)?$")

        /**
         * GET /account/forecast body. Strict: an unknown status, a missing or negative amount, a bad date or
         * currency make it [Unknown]. "covered" is believed only with amount 0 or none; a positive amount
         * with "covered" is a contradiction and also [Unknown].
         */
        fun parse(json: String?): Forecast = runCatching {
            val o = JsonParser.parseString(json ?: return Unknown).asJsonObject
            if (o.str("scope") != "account") return Unknown
            when (o.str("status")) {
                "unknown" -> Unknown
                "covered" -> {
                    val amount = o.decimal("amount")
                    if (o.has("amount") && (amount == null || amount.signum() != 0)) return Unknown
                    Covered(o.str("date")?.takeIf { DATE.matches(it) })
                }
                "top_up" -> {
                    val amount = o.decimal("amount")?.takeIf { it.signum() > 0 && it.stripTrailingZeros().scale() <= 2 } ?: return Unknown // contract: <= 2 decimals
                    val currency = o.str("currency")?.takeIf { CURRENCY.matches(it) } ?: return Unknown
                    val date = o.str("date")?.takeIf { DATE.matches(it) } ?: return Unknown
                    TopUp(amount, currency, date)
                }
                else -> Unknown
            }
        }.getOrDefault(Unknown)
    }
}

/**
 * Account balance (#45): GET /account/balance -> {amount, currency}. Zero and a negative amount (a debt) are real
 * values and shown as they are; anything broken is null, so an error is never shown as zero.
 */
data class Balance(val amount: BigDecimal, val currency: String) {
    companion object {
        private val CURRENCY = Regex("^[A-Z]{3}$")

        fun parse(json: String?): Balance? = runCatching {
            val o = JsonParser.parseString(json ?: return null).asJsonObject
            val amount = o.get("amount")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asBigDecimal
                ?.takeIf { it.stripTrailingZeros().scale() <= 2 } ?: return null
            val currency = o.str("currency")?.takeIf { CURRENCY.matches(it) } ?: return null
            Balance(amount, currency)
        }.getOrNull()
    }
}

/**
 * One service message or news item of the owner's feed. [ts] is Unix seconds. Text is plain, never markup.
 * [unread] comes only from the server (#45); without the field nothing is marked as new.
 */
data class NewsItem(val id: String, val ts: Long, val title: String, val message: String, val unread: Boolean = false)

data class NewsCursor(val beforeTs: Long, val beforeId: String)

data class NewsPage(val items: List<NewsItem>, val next: NewsCursor?) {
    companion object {
        /** GET /account/news body; a broken item is dropped, duplicates by id keep the first, a broken page is null. */
        fun parse(json: String?): NewsPage? = runCatching {
            val o = JsonParser.parseString(json ?: return null).asJsonObject
            val seen = HashSet<String>()
            val items = o.getAsJsonArray("items").mapNotNull { e ->
                runCatching {
                    val i = e.asJsonObject
                    val id = i.str("id")?.takeIf { it.isNotEmpty() && it.length <= 256 } ?: return@mapNotNull null
                    val ts = i.get("ts")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong
                        ?.takeIf { it > 0 } ?: return@mapNotNull null
                    val unread = i.get("unread")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean == true
                    NewsItem(id, ts, i.str("title").orEmpty(), i.str("message").orEmpty(), unread)
                        .takeIf { (it.title.isNotBlank() || it.message.isNotBlank()) && seen.add(id) }
                }.getOrNull()
            }
            val next = o.get("next")?.takeIf { it.isJsonObject }?.asJsonObject?.let { n ->
                val ts = n.get("beforeTs")?.asLong ?: return@let null
                val id = n.str("beforeId")?.takeIf { it.isNotEmpty() } ?: return@let null
                NewsCursor(ts, id)
            }
            NewsPage(items, next)
        }.getOrNull()
    }
}

/**
 * What the cabinet screen shows. A VPN-side error never lands here and a cabinet error never replaces the
 * VPN status (#33: "Сервисная ошибка остаётся в разделе кабинета").
 */
sealed class CabinetState {
    /** No owner session on this phone: only "Войти через ShpunApp". */
    data object SignedOut : CabinetState()

    data object Loading : CabinetState()

    /** 401 on any request: the session ended or was revoked; the VPN keeps working. */
    data object SessionEnded : CabinetState()

    /** 503 or no network: the last known data may still be shown, marked as not current. */
    data class Unavailable(val last: Ready?) : CabinetState()

    data class Ready(val forecast: Forecast, val news: List<NewsItem>, val next: NewsCursor?) : CabinetState()

    companion object {
        /** HTTP answer of one cabinet request; [previous] is what the screen showed before. */
        fun afterResponse(code: Int?, previous: CabinetState): CabinetState? = when (code) {
            200 -> null // the caller parses the body
            401 -> SessionEnded
            else -> Unavailable(previous as? Ready ?: (previous as? Unavailable)?.last)
        }
    }
}

private fun JsonObject.str(name: String): String? = get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

private fun JsonObject.decimal(name: String): BigDecimal? =
    get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.let { e: JsonElement -> e.asBigDecimal }
        ?.takeIf { it.signum() >= 0 }
