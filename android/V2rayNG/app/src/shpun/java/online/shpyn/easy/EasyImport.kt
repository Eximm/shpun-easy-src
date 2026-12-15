package online.shpyn.easy

import android.content.Context
import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.account.FlexImport

/**
 * #39 (pilot): adds the Flex the owner chose in the cabinet to this phone, without a code.
 * cabinet bearer → POST /account/subscriptions/{usi}/import {deviceId} → grant (memory only, 60 s)
 * device token  → POST /device/import {grant} → then the usual GET /device.
 * The working connection is never touched: a new bundle is stored next to the active one, and only a phone
 * without any subscription takes it as active (the server says so). The code path stays as it is.
 */
object EasyImport {
    enum class Outcome { ADDED, ADDED_ACTIVE, EXPIRED, CHANGED, REFUSED, SESSION_ENDED, UNAVAILABLE }

    /** What the phone uses now decides the words: the server's "active" is only about its own record. */
    private fun local(id: String) = if (EasyStore.activeBundleId?.lowercase() == id.lowercase()) Outcome.ADDED_ACTIVE else Outcome.ADDED

    /** Blocking; run off the main thread. */
    fun add(context: Context, usi: Long, pending: () -> Boolean): Outcome {
        // The cabinet needs this installation's id: the device API knows the phone first.
        if (!pending()) return Outcome.UNAVAILABLE
        val deviceId = EasyDevice.identityForImport(context) ?: return Outcome.UNAVAILABLE
        if (!pending()) return Outcome.UNAVAILABLE

        val issued = EasyAccount.call(context, "POST", "/subscriptions/$usi/import", mapOf("deviceId" to deviceId))
        when (issued.code) {
            201 -> Unit
            401 -> return Outcome.SESSION_ENDED
            null, 429 -> return Outcome.UNAVAILABLE
            else -> return if (issued.code >= 500) Outcome.UNAVAILABLE else Outcome.REFUSED
        }
        val grant = FlexImport.parseGrant(issued.body) ?: return Outcome.UNAVAILABLE

        if (!pending()) return Outcome.UNAVAILABLE
        val (added, failure) = EasyDevice.redeemImport(context, grant)
        if (added != null) {
            // Exactly this bundle may come back even if it was deleted here before: the owner chose it now.
            val id = added.bundleId
            val sync = EasyDevice.sync(context, explicit = true, acceptedId = id)
            val bundle = (sync as? EasyDevice.Result.Ok)?.state?.bundles?.singleOrNull { it.bundleId == id }
                ?: return Outcome.UNAVAILABLE
            val stored = if (EasyStore.activeBundleId == id) {
                SlotId.entries.associateWith { slot ->
                    EasyStore.appliedSlot(slot)?.takeIf { EasyStore.slotItem(slot) != null }?.subscriptionId
                }
            } else {
                EasyStore.bundleRecords().singleOrNull { it.id == id }?.slots
                    ?.associate { it.slot to it.applied?.subscriptionId }.orEmpty()
            }
            val expected = bundle.slots.filterValues { it.status.wire == "active" }.mapValues { it.value.subscriptionId }
            return if (FlexImport.saved(expected, stored)) local(id) else Outcome.UNAVAILABLE
        }
        return when (failure) {
            FlexImport.Redeem.EXPIRED -> Outcome.EXPIRED
            FlexImport.Redeem.REFUSED -> Outcome.REFUSED
            FlexImport.Redeem.CHANGED -> { EasyDevice.sync(context); Outcome.CHANGED }
            FlexImport.Redeem.UNKNOWN, null -> {
                // A concurrent code binding can also add one bundle. Never undo a deletion by guessing.
                EasyDevice.sync(context)
                Outcome.UNAVAILABLE
            }
        }
    }
}
