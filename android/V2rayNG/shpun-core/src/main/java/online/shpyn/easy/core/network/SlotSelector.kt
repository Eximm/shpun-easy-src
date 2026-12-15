package online.shpyn.easy.core.network

import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.slots.SlotProblem
import online.shpyn.easy.core.slots.SlotStatus

/** User-selected connection mode (main screen). */
enum class ConnectionMode { AUTO, WIFI, MOBILE }

/** Underlying (non-VPN) network the device currently uses. */
enum class NetworkKind { WIFI, CELLULAR, ETHERNET, OTHER, NONE }

sealed class SlotChoice {
    /** @param fallback true when AUTO had to use the other slot because the preferred one is unusable. */
    data class Use(val slot: SlotId, val fallback: Boolean) : SlotChoice()
    data object NoNetwork : SlotChoice()
    data class NoSubscription(val slot: SlotId, val problem: SlotProblem) : SlotChoice()
}

/**
 * Decides which subscription slot to connect with.
 *
 * - Manual modes (WIFI / MOBILE) never switch to the other slot: if the chosen slot is unusable the
 *   result is [SlotChoice.NoSubscription] so the UI can explain it. No hidden switching.
 * - AUTO prefers the slot matching the network type and falls back to the other usable slot,
 *   reporting `fallback = true` so the UI shows which subscription is in use.
 */
object SlotSelector {
    fun choose(
        mode: ConnectionMode,
        network: NetworkKind,
        slots: Map<SlotId, SlotStatus>,
        nowEpochSec: Long,
        allowAutoFallback: Boolean = true,
    ): SlotChoice {
        if (network == NetworkKind.NONE) return SlotChoice.NoNetwork

        fun status(id: SlotId) = slots[id] ?: SlotStatus(id, configured = false, expireAt = 0, serverCount = 0)

        return when (mode) {
            ConnectionMode.WIFI -> manual(status(SlotId.WIFI), nowEpochSec)
            ConnectionMode.MOBILE -> manual(status(SlotId.MOBILE), nowEpochSec)
            ConnectionMode.AUTO -> {
                val preferred = preferredSlot(network)
                val other = if (preferred == SlotId.WIFI) SlotId.MOBILE else SlotId.WIFI
                val p = status(preferred)
                when {
                    p.isUsable(nowEpochSec) -> SlotChoice.Use(preferred, fallback = false)
                    allowAutoFallback && status(other).isUsable(nowEpochSec) -> SlotChoice.Use(other, fallback = true)
                    else -> SlotChoice.NoSubscription(preferred, p.problem(nowEpochSec) ?: SlotProblem.MISSING)
                }
            }
        }
    }

    fun preferredSlot(network: NetworkKind): SlotId = when (network) {
        NetworkKind.CELLULAR -> SlotId.MOBILE
        NetworkKind.WIFI, NetworkKind.ETHERNET, NetworkKind.OTHER, NetworkKind.NONE -> SlotId.WIFI
    }

    private fun manual(s: SlotStatus, now: Long): SlotChoice =
        s.problem(now)?.let { SlotChoice.NoSubscription(s.id, it) } ?: SlotChoice.Use(s.id, fallback = false)
}
