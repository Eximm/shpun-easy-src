package online.shpyn.easy.core.bundle

import online.shpyn.easy.core.device.AppliedSlot
import online.shpyn.easy.core.device.DeviceState
import online.shpyn.easy.core.device.LocalSlot
import online.shpyn.easy.core.device.SlotAction
import online.shpyn.easy.core.device.SlotPolicy
import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.slots.SlotUrls

/**
 * Several subscriptions (bundles) on one installation (#31, contracts/subscriptions-api.md).
 *
 * The active bundle lives in the two working slots; every other bundle is a [BundleRecord] with its own address
 * pairs, applied revisions, panel data and update interval, so nothing of two bundles is ever mixed.
 */
enum class BundleOrigin { APK, SERVER, LINK }

/** One mode of a stored bundle. All fields are written; [slot] keeps JSON free of enum map keys. */
data class BundleSlot(
    val slot: SlotId,
    val urls: SlotUrls,
    val applied: AppliedSlot?,
    val meta: PanelMeta?,
    val intervalMinutes: Long?,
)

data class BundleRecord(
    /** bundle_id of the APK or bundleId of the server (lower-case UUID), or "link-…" for a pasted link. */
    val id: String,
    val origin: BundleOrigin,
    /** Stored state of an inactive bundle. For the active bundle the working slots are authoritative. */
    val slots: List<BundleSlot>,
) {
    fun slot(id: SlotId): BundleSlot? = slots.firstOrNull { it.slot == id }

    val summary: BundleSummary get() = BundleSummary.of(slot(SlotId.WIFI)?.let { it.meta ?: PanelMeta() }, slot(SlotId.MOBILE)?.let { it.meta ?: PanelMeta() })
}

data class LocalBundles(
    val records: List<BundleRecord>,
    /** Bundle in the working slots; null when the phone has none selected. */
    val activeId: String?,
    /** Bundles the user deleted here: they come back only by an explicit action. */
    val deleted: Set<String>,
)

data class SyncPlan(
    val records: List<BundleRecord>,
    val deleted: Set<String>,
    /** Server grants of the active bundle: applied to the working slots with [SlotPolicy] as before. */
    val activeGrants: Map<SlotId, DeviceState.SlotGrant>?,
    /** The phone has no active bundle and the server names one it has: make it active. Never "the first one". */
    val adopt: String?,
)

object BundleSync {
    /**
     * Null when the server sent no `bundles` (older server): the top-level slots are then the only source.
     * With `bundles` the top-level slots are never imported again.
     * [explicit]: the user acted on this phone (accepted a binding, «Обновить» on the code card).
     */
    fun plan(state: DeviceState, local: LocalBundles, explicit: Boolean, acceptedId: String? = null): SyncPlan? {
        val server = state.bundles ?: return null
        val records = local.records.associateBy { it.id }.toMutableMap()
        val order = local.records.map { it.id }.toMutableList()
        val deleted = local.deleted.toMutableSet()
        var activeGrants: Map<SlotId, DeviceState.SlotGrant>? = null

        for (b in server) {
            if (b.bundleId in deleted) {
                if (!explicit || (acceptedId != null && b.bundleId != acceptedId)) continue
                deleted -= b.bundleId
            }
            if (b.bundleId == local.activeId) {
                activeGrants = b.slots
                continue
            }
            val old = records[b.bundleId]
            val slots = old?.slots?.associateBy { it.slot }?.toMutableMap() ?: mutableMapOf()
            for ((slot, grant) in b.slots) {
                val cur = slots[slot]
                when (val action = SlotPolicy.decide(grant, cur?.applied, if (cur != null) LocalSlot.PRESENT else LocalSlot.EMPTY)) {
                    is SlotAction.Apply -> {
                        val same = cur?.urls == action.urls
                        slots[slot] = BundleSlot(slot, action.urls, AppliedSlot(grant.revision, grant.subscriptionId),
                            if (same) cur?.meta else null, if (same) cur?.intervalMinutes else null)
                    }
                    SlotAction.Revoke, SlotAction.Delete -> slots.remove(slot)
                    is SlotAction.Keep -> if (cur != null) slots[slot] = cur.copy(applied = AppliedSlot(grant.revision, grant.subscriptionId))
                    SlotAction.Stale -> Unit
                }
            }
            if (slots.isEmpty()) {
                // Nothing usable: a new bundle is not stored; a stored one was revoked or deleted by the server.
                records.remove(b.bundleId)
                order.remove(b.bundleId)
                continue
            }
            records[b.bundleId] = BundleRecord(b.bundleId, old?.origin ?: BundleOrigin.SERVER,
                SlotId.entries.mapNotNull { slots[it] })
            if (b.bundleId !in order) order += b.bundleId
        }
        // Bundles missing from the answer are kept: omission is not deletion.
        val adopt = if (local.activeId == null) state.activeBundleId?.takeIf { records[it]?.slots?.isNotEmpty() == true } else null
        return SyncPlan(order.mapNotNull { records[it] }, deleted, activeGrants, adopt)
    }
}
