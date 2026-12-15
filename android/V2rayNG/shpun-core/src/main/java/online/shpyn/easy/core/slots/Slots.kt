package online.shpyn.easy.core.slots

/** The two independent subscription slots of Shpun Easy. */
enum class SlotId(val key: String) {
    WIFI("wifi"),
    MOBILE("mobile");

    /** Stable v2rayNG subscription GUID used to store this slot's servers. Never change. */
    val subscriptionGuid: String get() = "shpun-slot-$key"

    companion object {
        fun fromKey(key: String): SlotId? = entries.firstOrNull { it.key == key }
    }
}

/** Snapshot of one slot as seen by the selection logic. */
data class SlotStatus(
    val id: SlotId,
    val configured: Boolean,
    /** Unix seconds; 0 = unknown / no expiry. */
    val expireAt: Long,
    val serverCount: Int,
) {
    fun problem(nowEpochSec: Long): SlotProblem? = when {
        !configured -> SlotProblem.MISSING
        expireAt in 1..nowEpochSec -> SlotProblem.EXPIRED
        serverCount <= 0 -> SlotProblem.NO_SERVERS
        else -> null
    }

    fun isUsable(nowEpochSec: Long) = problem(nowEpochSec) == null
}

enum class SlotProblem { MISSING, EXPIRED, NO_SERVERS }
