package online.shpyn.easy

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.annotation.Keep
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.handler.SubscriptionResponseGate
import com.v2ray.ang.handler.SubscriptionUpdater
import okhttp3.Headers
import online.shpyn.easy.core.bundle.PanelMeta
import online.shpyn.easy.core.schedule.OverdueWatch
import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.subscription.SubscriptionResponseValidator

/**
 * Validates every subscription response of the two slots before upstream stores it (#8), in every process
 * that updates subscriptions. Found by name through the manifest meta-data, see SubscriptionResponseGate.
 */
@Keep
object EasyGate : SubscriptionResponseGate.Gate {

    override fun check(subId: String, headers: Headers?, body: String): String? {
        val slot = EasyStore.slotOfGuid(subId) ?: return null // not a Shpun slot: upstream behaviour
        val rejection = SubscriptionResponseValidator.check({ headers?.get(it) }, body)
        EasyStore.setLastRejection(slot, rejection)
        if (rejection == null) EasyRouting.onResponse(subId, { headers?.get(it) }, body) // #4
        return rejection?.code
    }

    /** #25: the slot's backup address on another HTTPS host, tried once on a temporary failure. */
    override fun fallbackUrl(subId: String): String? {
        val slot = EasyStore.slotOfGuid(subId) ?: return null
        return EasyStore.fallbackUrl(slot, staged = subId != slot.subscriptionGuid)
    }

    /** #25: only the two live slots; staging is never scheduled. */
    override fun manages(subId: String): Boolean = EasyStore.slotOfGuid(subId)?.subscriptionGuid == subId

    override fun runScheduled(subId: String, attempt: Int): SubscriptionResponseGate.ScheduledRun {
        val slot = EasyStore.slotOfGuid(subId) ?: return SubscriptionResponseGate.ScheduledRun.DONE
        val retry = if (attempt < MAX_RETRIES) SubscriptionResponseGate.ScheduledRun.RETRY else SubscriptionResponseGate.ScheduledRun.DONE
        // Already caught up by the VPN service (or by hand) during this period: nothing to fetch.
        if (!hasInternet()) {
            LogUtil.i(AppConfig.TAG, "Shpun: scheduled update of ${slot.key} skipped, no network (attempt $attempt)")
            return retry // the working profile and the last success time stay as they are
        }
        val ok = EasyStore.refreshSlot(slot, scheduled = true, onlyIfStale = true)
        LogUtil.i(AppConfig.TAG, "Shpun: scheduled update of ${slot.key} -> ${ok ?: "busy or fresh"} (attempt $attempt)")
        return when {
            ok == null || ok -> SubscriptionResponseGate.ScheduledRun.DONE // busy: the other update counts
            EasyStore.lastRejection(slot) != null -> SubscriptionResponseGate.ScheduledRun.DONE // refusals are not retried
            else -> retry
        }
    }

    private const val MAX_RETRIES = 3

    /**
     * #25: called by the running VPN service. Wakes at the nearest due moment of the two modes (panel interval +
     * a short grace for the worker), updates what is due, and backs off after failures; a panel refusal waits a
     * whole interval. The update itself re-reads the time under the lease, so a runner that finished meanwhile
     * is never repeated. Attempt state lives as long as the service.
     */
    override fun watchOverdue(): Long {
        val now = System.currentTimeMillis()
        val timers = SlotId.entries.mapNotNull { slot -> EasyStore.slotItem(slot)?.let { slot to timerOf(slot, it) } }
        for ((slot, timer) in timers) {
            if (!OverdueWatch.shouldRun(timer, now) || !hasInternet()) continue
            val ok = EasyStore.refreshSlot(slot, scheduled = true, onlyIfStale = true)
            val prev = attempts[slot]
            attempts[slot] = when (ok) {
                null -> Attempt(now, prev?.failures ?: 0, false) // busy or already fresh: look again later
                true -> Attempt(now, 0, false)
                false -> Attempt(now, (prev?.failures ?: 0) + 1, EasyStore.lastRejection(slot) != null)
            }
            LogUtil.i(AppConfig.TAG, "Shpun: overdue update of ${slot.key} (${(now - timer.lastUpdatedMs) / 60_000} min) -> ${ok ?: "busy or fresh"}")
        }
        val after = System.currentTimeMillis()
        return OverdueWatch.sleepMs(SlotId.entries.mapNotNull { s -> EasyStore.slotItem(s)?.let { timerOf(s, it) } }, after)
    }

    private data class Attempt(val atMs: Long, val failures: Int, val refused: Boolean)

    private val attempts = java.util.concurrent.ConcurrentHashMap<SlotId, Attempt>()

    private fun timerOf(slot: SlotId, item: com.v2ray.ang.dto.entities.SubscriptionItem): OverdueWatch.Timer {
        val a = attempts[slot]
        return OverdueWatch.Timer(item.autoUpdate, item.updateInterval, item.lastUpdated, a?.atMs ?: 0, a?.failures ?: 0, a?.refused ?: false)
    }

    /** Any network with internet, the VPN included: it is how this app reaches the panel while protection is on. */
    private fun hasInternet(): Boolean = runCatching {
        val cm = AngApplication.application.getSystemService(ConnectivityManager::class.java)
        cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)

    override fun onAccepted(subId: String, headers: Headers?) {
        val slot = EasyStore.slotOfGuid(subId) ?: return
        EasyStore.setLastRejection(slot, null)
        // Panel data of the accepted response, primary or backup address alike (#29).
        EasyStore.recordPanelMeta(slot, staged = subId != slot.subscriptionGuid, PanelMeta.parse { headers?.get(it) })
        EasyRouting.onAccepted(subId, slot) // #4: the panel's routing profile
        val minutes = SubscriptionResponseValidator.updateIntervalMinutes { headers?.get(it) } ?: return
        // Only the live slot owns a schedule; a staged interval is applied when the staging becomes live.
        if (subId != slot.subscriptionGuid) {
            EasyStore.setStagedInterval(slot, minutes)
            return
        }
        if (EasyStore.setUpdateInterval(slot, minutes)) SubscriptionUpdater.syncOne(subId = subId)
    }
}
