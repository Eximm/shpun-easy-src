package online.shpyn.easy

import com.google.gson.Gson
import com.tencent.mmkv.MMKV
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SubscriptionUpdater
import online.shpyn.easy.core.activation.ActivationState
import online.shpyn.easy.core.bundle.BundleOrigin
import online.shpyn.easy.core.bundle.BundleRecord
import online.shpyn.easy.core.bundle.BundleSlot
import online.shpyn.easy.core.bundle.LocalBundles
import online.shpyn.easy.core.bundle.SyncPlan
import online.shpyn.easy.core.network.ConnectionMode
import online.shpyn.easy.core.servers.ServerEntry
import online.shpyn.easy.core.servers.ServerPicker
import online.shpyn.easy.core.slots.SlotChange
import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.slots.SlotReplacer
import online.shpyn.easy.core.slots.SlotStorage
import online.shpyn.easy.core.slots.SlotUrls
import online.shpyn.easy.core.subscription.SubscriptionResponseValidator
import online.shpyn.easy.core.slots.SlotStatus

/**
 * Shpun Easy persistence.
 *
 * Slot servers live in upstream v2rayNG storage as ordinary subscriptions with fixed GUIDs
 * ([SlotId.subscriptionGuid]) so upstream parsing, update and the core keep working unchanged.
 * Shpun-only state (mode, anti-rollback state) lives in its own MMKV id: it has a different owner
 * and lifetime than upstream settings and must survive upstream schema changes.
 */
object EasyStore {
    private const val MMKV_ID = "SHPUN_EASY"
    private const val KEY_MODE = "mode"
    private const val KEY_ACTIVATION_STATE = "activation_state"
    private const val KEY_SUPPORT_URL = "support_url"
    private const val KEY_HWID = "hwid"
    private const val KEY_OFFLINE_FIRST = "offline_first_connect"
    private const val KEY_REJECTION = "rejection_"
    private const val KEY_MANUAL_SERVER = "manual_server_"
    private const val KEY_CONNECTED_SINCE = "connected_since"
    private const val KEY_EXIT_SEEN = "exit_seen_up_to"
    private const val KEY_EXIT_RECORDS = "exit_records"
    private const val KEY_FALLBACK = "fallback_url_"
    private const val KEY_STAGED_FALLBACK = "staged_fallback_url_"
    private const val KEY_SCHEDULE_MIGRATED = "schedule_migrated_v2"
    private const val KEY_DEVICE_CODE = "device_code"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_DEVICE_TOKEN = "device_token_sealed"
    // #33: owner account session, separate from the device token; sealed like it.
    private const val KEY_ACCOUNT_SESSION = "account_session_sealed"
    private const val KEY_ACCOUNT_EXPIRES = "account_session_expires"
    private const val KEY_ACCOUNT_PENDING = "account_auth_pending_sealed"
    private const val KEY_DEVICE_KIND = "device_kind"
    private const val KEY_DEVICE_PENDING = "device_pending"
    private const val KEY_APPLIED = "device_applied_"
    private const val KEY_SERVER_STATUS = "device_slot_status_"
    private const val KEY_PANEL_META = "panel_meta_"
    private const val KEY_DELETED_BY_USER = "deleted_by_user_"
    private const val KEY_UPDATE_LEASE = "update_lease_"
    private const val KEY_STAGED_INTERVAL = "staged_interval_"
    private const val KEY_BUNDLES = "bundles_v1"
    private const val KEY_ACTIVE_BUNDLE = "active_bundle"
    private const val KEY_DELETED_BUNDLES = "deleted_bundles"
    private const val KEY_SERVER_BUNDLES = "server_bundle_ids"
    private const val KEY_REVISION_SCOPE = "applied_revision_scope"
    private const val LEASE_MS = 120_000L
    private const val KEY_STAGED_PANEL_META = "staged_panel_meta_"

    /** Default slot refresh interval until the panel sends profile-update-interval (routing.md: 1 hour). */
    private const val SLOT_UPDATE_INTERVAL_MIN = 60L

    private val storage by lazy { MMKV.mmkvWithID(MMKV_ID, MMKV.MULTI_PROCESS_MODE) }
    private val gson = Gson()

    var mode: ConnectionMode
        get() = storage.decodeString(KEY_MODE)?.let { runCatching { ConnectionMode.valueOf(it) }.getOrNull() } ?: ConnectionMode.AUTO
        set(value) {
            storage.encode(KEY_MODE, value.name)
        }

    var activationState: ActivationState
        get() = storage.decodeString(KEY_ACTIVATION_STATE)
            ?.let { runCatching { gson.fromJson(it, ActivationState::class.java) }.getOrNull() }
            ?: ActivationState.EMPTY
        set(value) {
            storage.encode(KEY_ACTIVATION_STATE, gson.toJson(value))
        }

    /**
     * flags.offline_first_connect from the activation payload. Recorded only: the client never embeds servers,
     * so a first connection always needs one successful download; absent/false never grants anything (#9).
     */
    var offlineFirstConnect: Boolean
        get() = storage.decodeBool(KEY_OFFLINE_FIRST, false)
        set(value) {
            storage.encode(KEY_OFFLINE_FIRST, value)
        }

    /**
     * Support link, owner decision (A-018): the panel sends it with the subscription (`Support-Url`
     * header, validated by upstream SubscriptionInfoParser). Preferred slot first, then the other one,
     * then the link from activation. Null when none is known; the caller decides the fallback.
     */
    fun supportLink(preferred: SlotId? = null): String? =
        (listOfNotNull(preferred) + SlotId.entries).firstNotNullOfOrNull { slotItem(it)?.usageInfo?.supportUrl?.takeIf { u -> u.isNotBlank() } }
            ?: supportUrl

    /** Support link from activation (payload supportTelegram). */
    var supportUrl: String?
        get() = storage.decodeString(KEY_SUPPORT_URL)
        set(value) {
            if (value == null) storage.removeValueForKey(KEY_SUPPORT_URL) else storage.encode(KEY_SUPPORT_URL, value)
        }

    /** One random 16-byte id per installation, shared by both slots (routing.md). Never logged. */
    val hwid: String
        @Synchronized get() = storage.decodeString(KEY_HWID)?.takeIf { it.length == 32 } ?: run {
            val bytes = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
            bytes.joinToString("") { "%02x".format(it) }.also { storage.encode(KEY_HWID, it) }
        }

    /** Own client identity; Shpun Easy never presents itself as Happ or v2rayNG. */
    internal val userAgent get() = "Shpun-Easy/${com.v2ray.ang.BuildConfig.VERSION_NAME} (Android)"

    private fun ascii(s: String?) = s.orEmpty().filter { it in ' '..'~' }.trim().ifEmpty { "unknown" }

    private fun requestHeadersJson(): String = gson.toJson(
        linkedMapOf(
            "x-hwid" to hwid,
            "x-device-os" to "Android",
            "x-ver-os" to ascii(android.os.Build.VERSION.RELEASE),
            "x-device-model" to ascii(android.os.Build.MODEL),
        )
    )

    private fun SubscriptionItem.withClientIdentity() = apply {
        userAgent = this@EasyStore.userAgent
        requestHeaders = requestHeadersJson()
    }

    /**
     * Brings both slots to the current UA/HWID headers (0.1.0 sent the v2rayNG UA and no HWID) and (re)schedules
     * each slot's own periodic update: two independent schedules, one per slot (#8).
     *
     * #25: 0.1.0 stored upstream's 360-minute default without autoUpdate. That is migrated exactly once; after
     * that the interval the panel sent (e.g. 6 hours) and a disabled auto-update survive every restart.
     * Rescheduling keeps the timer: the first run is counted from the last successful update.
     */
    fun ensureClientIdentityAndSchedules() {
        val migrate = !storage.decodeBool(KEY_SCHEDULE_MIGRATED, false)
        SlotId.entries.forEach { slot ->
            val item = slotItem(slot) ?: return@forEach
            val before = item.copy()
            item.withClientIdentity()
            if (migrate) {
                if (item.updateInterval == 360L) item.updateInterval = SLOT_UPDATE_INTERVAL_MIN
                item.autoUpdate = true
            }
            if (item != before) MmkvManager.encodeSubscription(slot.subscriptionGuid, item)
            SubscriptionUpdater.syncOne(subId = slot.subscriptionGuid)
        }
        if (migrate) storage.encode(KEY_SCHEDULE_MIGRATED, true)
    }

    // ---- device registration (#11/#25); the token is sealed with a Keystore key, never stored in clear

    var deviceCode: String?
        get() = storage.decodeString(KEY_DEVICE_CODE)
        set(value) = putOrRemove(KEY_DEVICE_CODE, value)

    /** This installation's id at the device API (#39 sends it to the cabinet); not secret, never shown. */
    var deviceId: String?
        get() = storage.decodeString(KEY_DEVICE_ID)
        set(value) = putOrRemove(KEY_DEVICE_ID, value)

    var accountSession: String?
        get() = storage.decodeString(KEY_ACCOUNT_SESSION)
        set(value) = putOrRemove(KEY_ACCOUNT_SESSION, value)

    /** Epoch ms after which the account session is not used any more. */
    var accountExpiresMs: Long
        get() = storage.decodeLong(KEY_ACCOUNT_EXPIRES, 0L)
        set(value) { storage.encode(KEY_ACCOUNT_EXPIRES, value) }

    var accountPending: String?
        get() = storage.decodeString(KEY_ACCOUNT_PENDING)
        set(value) = putOrRemove(KEY_ACCOUNT_PENDING, value)

    var deviceToken: String?
        get() = storage.decodeString(KEY_DEVICE_TOKEN)
        set(value) = putOrRemove(KEY_DEVICE_TOKEN, value)

    var deviceKind: String?
        get() = storage.decodeString(KEY_DEVICE_KIND)
        set(value) = putOrRemove(KEY_DEVICE_KIND, value)

    var devicePending: online.shpyn.easy.core.device.DeviceState.Pending?
        get() = storage.decodeString(KEY_DEVICE_PENDING)?.let {
            runCatching { gson.fromJson(it, online.shpyn.easy.core.device.DeviceState.Pending::class.java) }.getOrNull()
        }
        set(value) = putOrRemove(KEY_DEVICE_PENDING, value?.let { gson.toJson(it) })

    /** Last applied server revision of a slot; kept when the slot is deleted so old commands are never replayed. */
    fun appliedSlot(slot: SlotId): online.shpyn.easy.core.device.AppliedSlot? = storage.decodeString(KEY_APPLIED + slot.key)
        ?.let { runCatching { gson.fromJson(it, online.shpyn.easy.core.device.AppliedSlot::class.java) }.getOrNull() }

    fun setAppliedSlot(slot: SlotId, applied: online.shpyn.easy.core.device.AppliedSlot) =
        storage.encode(KEY_APPLIED + slot.key, gson.toJson(applied))

    // ---- panel data per slot (#29), from verified subscription responses only

    fun panelMeta(slot: SlotId, staged: Boolean = false): online.shpyn.easy.core.bundle.PanelMeta? =
        storage.decodeString((if (staged) KEY_STAGED_PANEL_META else KEY_PANEL_META) + slot.key)
            ?.let { runCatching { gson.fromJson(it, online.shpyn.easy.core.bundle.PanelMeta::class.java) }.getOrNull() }

    /**
     * Live slot: merged into the last good values (absent header = unchanged). Staging (a replacement being
     * verified): starts from nothing, since it is another subscription; it becomes live in commitStaged.
     */
    fun recordPanelMeta(slot: SlotId, staged: Boolean, next: online.shpyn.easy.core.bundle.PanelMeta) {
        val base = if (staged) online.shpyn.easy.core.bundle.PanelMeta() else panelMeta(slot) ?: online.shpyn.easy.core.bundle.PanelMeta()
        storage.encode((if (staged) KEY_STAGED_PANEL_META else KEY_PANEL_META) + slot.key, gson.toJson(base.merge(next)))
    }

    fun bundleSummary(): online.shpyn.easy.core.bundle.BundleSummary = online.shpyn.easy.core.bundle.BundleSummary.of(
        metaOrLegacy(SlotId.WIFI),
        metaOrLegacy(SlotId.MOBILE),
    )

    /**
     * Installations updated before #29 have no stored panel data until the next accepted response; until then the
     * term and title come from upstream's parsed headers. Its traffic fields cannot tell 0 from absent: unknown.
     */
    private fun metaOrLegacy(slot: SlotId): online.shpyn.easy.core.bundle.PanelMeta? {
        val item = slotItem(slot) ?: return null
        panelMeta(slot)?.let { return it }
        val u = item.usageInfo
        return online.shpyn.easy.core.bundle.PanelMeta(expire = u?.expire?.takeIf { it > 0 }, title = u?.title ?: item.remarks)
    }

    fun setStagedInterval(slot: SlotId, minutes: Long) = storage.encode(KEY_STAGED_INTERVAL + slot.key, minutes)

    // ---- several bundles on one installation (#31); the active one lives in the two working slots

    private val bundleListType = object : com.google.gson.reflect.TypeToken<List<BundleRecord>>() {}.type

    fun bundleRecords(): List<BundleRecord> = storage.decodeString(KEY_BUNDLES)
        ?.let { runCatching { gson.fromJson<List<BundleRecord>>(it, bundleListType) }.getOrNull() }
        ?.filter { it.id.isNotBlank() } ?: emptyList()

    private fun saveBundleRecords(list: List<BundleRecord>) = storage.encode(KEY_BUNDLES, gson.toJson(list))

    var activeBundleId: String?
        get() = storage.decodeString(KEY_ACTIVE_BUNDLE)
        private set(value) = putOrRemove(KEY_ACTIVE_BUNDLE, value)

    fun deletedBundles(): Set<String> = storage.decodeStringSet(KEY_DELETED_BUNDLES, emptySet())?.toSet() ?: emptySet()

    var serverBundleIds: Set<String>
        get() = storage.decodeStringSet(KEY_SERVER_BUNDLES, emptySet())?.toSet() ?: emptySet()
        set(value) { storage.encode(KEY_SERVER_BUNDLES, value) }

    fun localBundles() = LocalBundles(bundleRecords(), activeBundleId, deletedBundles())

    fun saveSyncPlan(plan: SyncPlan) {
        saveBundleRecords(plan.records)
        storage.encode(KEY_DELETED_BUNDLES, plan.deleted)
    }

    private fun upsert(record: BundleRecord) {
        val list = bundleRecords().toMutableList()
        val i = list.indexOfFirst { it.id == record.id }
        if (i >= 0) list[i] = record else list += record
        saveBundleRecords(list)
    }

    /**
     * Gives the subscription in the working slots an identity: the APK's bundle_id, else a local id (pasted link,
     * installations from before #31). Called at start, after the embedded activation.
     */
    fun ensureActiveBundle() {
        if (activeBundleId != null || SlotId.entries.none { slotItem(it) != null }) return
        val apk = activationState.currentBundleId?.lowercase()?.takeIf { it !in deletedBundles() }
        val id = apk ?: "link-" + java.util.UUID.randomUUID()
        activeBundleId = id
        upsert(BundleRecord(id, if (apk != null) BundleOrigin.APK else BundleOrigin.LINK, emptyList()))
    }

    /**
     * Server revisions of bundles are counted per bundle, apart from the legacy top-level slots: when the client
     * first reads `bundles`, the working slots' applied revisions start over (same addresses change nothing).
     */
    fun useBundleRevisions() {
        if (storage.decodeString(KEY_REVISION_SCOPE) == "bundle") return
        SlotId.entries.forEach { storage.removeValueForKey(KEY_APPLIED + it.key) }
        storage.encode(KEY_REVISION_SCOPE, "bundle")
    }

    /** The working slots as a stored bundle: addresses, revisions, panel data and interval of each mode. */
    private fun snapshotLive(): List<BundleSlot> = SlotId.entries.mapNotNull { slot ->
        val item = slotItem(slot) ?: return@mapNotNull null
        BundleSlot(slot, SlotUrls(item.url, fallbackUrl(slot)?.takeIf { it != item.url }), appliedSlot(slot), panelMeta(slot), item.updateInterval)
    }

    enum class SwitchResult { OK, CHECK_FAILED, SERVER_REFUSED, UNKNOWN }

    /**
     * Makes [targetId] the active bundle (#31). Every mode of the target is fetched and verified in staging first;
     * then [confirmServer] (POST /device/active for a bundle the server knows); only then the current bundle is
     * stored as a record and the target moves into the working slots. Any failure leaves everything as it was.
     */
    @Synchronized
    fun switchBundle(targetId: String, confirmServer: () -> Boolean): SwitchResult {
        val target = bundleRecords().firstOrNull { it.id == targetId && it.slots.isNotEmpty() } ?: return SwitchResult.UNKNOWN
        if (targetId == activeBundleId) return SwitchResult.OK
        for (bs in target.slots) {
            if (!slotStorage.fetchStaged(bs.slot, bs.urls, null)) {
                SlotId.entries.forEach { slotStorage.discardStaged(it) }
                return SwitchResult.CHECK_FAILED
            }
        }
        if (!confirmServer()) {
            SlotId.entries.forEach { slotStorage.discardStaged(it) }
            return SwitchResult.SERVER_REFUSED
        }
        activeBundleId?.let { cur ->
            val old = bundleRecords().firstOrNull { it.id == cur }
            upsert(BundleRecord(cur, old?.origin ?: BundleOrigin.LINK, snapshotLive()))
        }
        for (slot in SlotId.entries) {
            val bs = target.slot(slot)
            if (bs == null) {
                clearSlotState(slot)
                continue
            }
            // The panel's interval in the fresh response wins over the stored one.
            val fresh = storage.decodeLong(KEY_STAGED_INTERVAL + slot.key, 0L) > 0
            slotStorage.commitStaged(slot, null)
            restoreSlotState(slot, bs, applyInterval = !fresh)
        }
        activeBundleId = targetId
        upsert(target.copy(slots = emptyList()))
        return SwitchResult.OK
    }

    /**
     * Name, term and traffic of a stored bundle that is not in use: each mode is fetched once into staging,
     * its panel data and interval go to the bundle's record, and staging is discarded. Working slots untouched.
     */
    @Synchronized
    fun probeBundle(id: String) {
        val record = bundleRecords().firstOrNull { it.id == id && id != activeBundleId } ?: return
        val slots = record.slots.map { bs ->
            val ok = slotStorage.fetchStaged(bs.slot, bs.urls, null)
            val meta = if (ok) panelMeta(bs.slot, staged = true) else null
            val minutes = storage.decodeLong(KEY_STAGED_INTERVAL + bs.slot.key, 0L).takeIf { it > 0 }
            slotStorage.discardStaged(bs.slot)
            bs.copy(meta = meta ?: bs.meta, intervalMinutes = minutes ?: bs.intervalMinutes)
        }
        bundleRecords().firstOrNull { it.id == id }?.let { upsert(it.copy(slots = slots)) }
    }

    /** Phone without an active bundle: the chosen one moves into the empty working slots. */
    @Synchronized
    fun activateIntoEmpty(targetId: String): Set<SlotId> {
        val target = bundleRecords().firstOrNull { it.id == targetId } ?: return emptySet()
        val done = mutableSetOf<SlotId>()
        for (bs in target.slots) {
            val r = assignSlot(bs.slot, bs.urls, null)
            if (r == online.shpyn.easy.core.slots.SlotChange.REPLACEMENT_FAILED) continue
            restoreSlotState(bs.slot, bs)
            refreshSlot(bs.slot)
            done += bs.slot
        }
        if (done.isNotEmpty()) {
            activeBundleId = targetId
            upsert(target.copy(slots = emptyList()))
        }
        return done
    }

    private fun restoreSlotState(slot: SlotId, bs: BundleSlot, applyInterval: Boolean = true) {
        bs.applied?.let { setAppliedSlot(slot, it) } ?: storage.removeValueForKey(KEY_APPLIED + slot.key)
        storage.removeValueForKey(KEY_DELETED_BY_USER + slot.key)
        setManualServer(slot, null)
        setLastRejection(slot, null)
        bs.meta?.takeIf { panelMeta(slot) == null }?.let { storage.encode(KEY_PANEL_META + slot.key, gson.toJson(it)) }
        if (applyInterval) bs.intervalMinutes?.takeIf { it > 0 }?.let { setUpdateInterval(slot, it) }
        SubscriptionUpdater.syncOne(subId = slot.subscriptionGuid)
    }

    /** A mode the newly active bundle does not have: emptied, without the user's deletion mark. */
    private fun clearSlotState(slot: SlotId) {
        removeSlot(slot)
        storage.removeValueForKey(KEY_APPLIED + slot.key)
        storage.removeValueForKey(KEY_SERVER_STATUS + slot.key)
    }

    /** Deletes a bundle from this phone by the user's choice; it comes back only by an explicit action. */
    @Synchronized
    fun forgetBundle(id: String) {
        saveBundleRecords(bundleRecords().filterNot { it.id == id })
        if (!id.startsWith("link-")) storage.encode(KEY_DELETED_BUNDLES, deletedBundles() + id)
        if (id == activeBundleId) activeBundleId = null
    }

    /** Status the device API reported for a slot (expired, device_limit, ...); for display only. */
    fun slotServerStatus(slot: SlotId): String? = storage.decodeString(KEY_SERVER_STATUS + slot.key)
    fun setSlotServerStatus(slot: SlotId, status: String) = storage.encode(KEY_SERVER_STATUS + slot.key, status)

    private fun putOrRemove(key: String, value: String?) {
        if (value == null) storage.removeValueForKey(key) else storage.encode(key, value)
    }

    /** Backup address of a live slot (#25), or of its staged replacement. Never logged. */
    fun fallbackUrl(slot: SlotId, staged: Boolean = false): String? =
        storage.decodeString((if (staged) KEY_STAGED_FALLBACK else KEY_FALLBACK) + slot.key)?.takeIf { it.isNotBlank() }

    private fun setFallback(key: String, url: String?) {
        if (url.isNullOrBlank()) storage.removeValueForKey(key) else storage.encode(key, url)
    }

    /** Slot owning a subscription GUID, including its staging subscription. */
    fun slotOfGuid(guid: String): SlotId? =
        SlotId.entries.firstOrNull { guid == it.subscriptionGuid || guid == stagingGuid(it) }

    fun lastRejection(slot: SlotId): SubscriptionResponseValidator.Rejection? =
        storage.decodeString(KEY_REJECTION + slot.key)?.let { code ->
            SubscriptionResponseValidator.Rejection.entries.firstOrNull { it.code == code }
        }

    fun setLastRejection(slot: SlotId, rejection: SubscriptionResponseValidator.Rejection?) {
        if (rejection == null) storage.removeValueForKey(KEY_REJECTION + slot.key) else storage.encode(KEY_REJECTION + slot.key, rejection.code)
    }

    /** Stores the panel's interval for one slot; true when it changed (caller reschedules that slot only). */
    fun setUpdateInterval(slot: SlotId, minutes: Long): Boolean {
        val item = slotItem(slot) ?: return false
        if (item.updateInterval == minutes) return false
        item.updateInterval = minutes
        MmkvManager.encodeSubscription(slot.subscriptionGuid, item)
        return true
    }

    /**
     * Slot of the server the core was started with (upstream "selected server"). Lets a screen opened
     * while the VPN already runs (notification, recreated process) know which slot is live.
     */
    fun runningSlot(): SlotId? =
        MmkvManager.getSelectServer()?.let { MmkvManager.decodeServerConfig(it)?.subscriptionId }?.let { slotOfGuid(it) }

    fun slotItem(slot: SlotId): SubscriptionItem? = MmkvManager.decodeSubscription(slot.subscriptionGuid)

    fun slotServers(slot: SlotId): List<String> = MmkvManager.decodeServerList(slot.subscriptionGuid)

    fun slotStatus(slot: SlotId): SlotStatus {
        val item = slotItem(slot)
        return SlotStatus(
            id = slot,
            configured = item != null && item.url.isNotBlank(),
            expireAt = item?.usageInfo?.expire ?: 0,
            serverCount = if (item == null) 0 else serverInfos(slot).size,
        )
    }

    /** A usable server of a slot for the server list (A-018); service entries are excluded. */
    data class ServerInfo(val entry: ServerEntry, val name: String, val detail: String)

    fun serverInfos(slot: SlotId): List<ServerInfo> {
        val infos = slotServers(slot).mapNotNull { guid ->
            val p = MmkvManager.decodeServerConfig(guid) ?: return@mapNotNull null
            val delay = MmkvManager.decodeServerAffiliationInfo(guid)?.testDelayMillis ?: 0L
            val custom = p.configType == EConfigType.CUSTOM
            val entry = ServerEntry(guid, p.server, custom, delay)
            // A full Xray JSON profile has no single protocol worth showing; "CUSTOM" means nothing to the user.
            val detail = if (custom) "" else listOfNotNull(p.configType.name,
                p.security?.takeIf { it.isNotBlank() && it != "none" }?.let { if (it == "reality") "Reality" else it.uppercase() })
                .joinToString(" · ")
            ServerInfo(entry, p.remarks.ifBlank { p.server.orEmpty() }, detail)
        }
        val usable = ServerPicker.usable(infos.map { it.entry }).map { it.id }.toSet()
        return infos.filter { it.entry.id in usable }
    }

    /** Server chosen by hand for a slot; null = automatic choice. */
    fun manualServer(slot: SlotId): String? = storage.decodeString(KEY_MANUAL_SERVER + slot.key)

    fun setManualServer(slot: SlotId, guid: String?) {
        if (guid == null) storage.removeValueForKey(KEY_MANUAL_SERVER + slot.key) else storage.encode(KEY_MANUAL_SERVER + slot.key, guid)
    }

    /** The server the subscription picks by itself (no manual choice). */
    fun autoServer(slot: SlotId): String? = ServerPicker.choose(serverInfos(slot).map { it.entry }, null)

    /** The server the core should use for this slot: manual if still present, else the fastest measured, else the first. */
    fun chosenServer(slot: SlotId): String? = ServerPicker.choose(serverInfos(slot).map { it.entry }, manualServer(slot))

    /** Start of the current VPN session (epoch ms), 0 = unknown; kept across screen restarts for the timer. */
    /** #57: newest process end already read from the system (ApplicationExitInfo timestamp). */
    var exitSeenUpTo: Long
        get() = storage.decodeLong(KEY_EXIT_SEEN, 0L)
        set(value) {
            storage.encode(KEY_EXIT_SEEN, value)
        }

    /** #57: last abnormal process ends, newest first, as ExitRecord.encode() lines (no addresses, no configs). */
    var exitRecords: List<String>
        get() = storage.decodeString(KEY_EXIT_RECORDS, null)?.split("\n")?.filter { it.isNotBlank() }.orEmpty()
        set(value) {
            storage.encode(KEY_EXIT_RECORDS, value.joinToString("\n"))
        }

    var connectedSince: Long
        get() = storage.decodeLong(KEY_CONNECTED_SINCE, 0L)
        set(value) {
            storage.encode(KEY_CONNECTED_SINCE, value)
        }

    fun allSlotStatus(): Map<SlotId, SlotStatus> = SlotId.entries.associateWith { slotStatus(it) }

    /**
     * Assigns a subscription URL to one slot; the other slot is never touched. A different URL replaces the
     * current one only after it was downloaded and parsed in staging (#10). Blocking network call when replacing.
     */
    fun assignSlot(slot: SlotId, url: String, title: String?): SlotChange = assignSlot(slot, SlotUrls(url), title)

    /** Same, with the panel's backup address (activation, later GET /device). */
    fun assignSlot(slot: SlotId, urls: SlotUrls, title: String?): SlotChange = SlotReplacer(slotStorage).assign(slot, urls, title)

    private fun stagingGuid(slot: SlotId) = "shpun-staging-${slot.key}"

    private fun newSlotItem(slot: SlotId, url: String, title: String?, base: SubscriptionItem? = null) =
        (base?.copy() ?: SubscriptionItem()).apply {
            remarks = title?.takeIf { it.isNotBlank() } ?: base?.remarks?.takeIf { it.isNotBlank() } ?: defaultTitle(slot)
            this.url = url
            enabled = true
            autoUpdate = true
            if (base == null) updateInterval = SLOT_UPDATE_INTERVAL_MIN
            withClientIdentity()
        }

    private val slotStorage = object : SlotStorage {
        override fun currentUrl(slot: SlotId): String? = slotItem(slot)?.url

        override fun writeNew(slot: SlotId, urls: SlotUrls, title: String?) {
            setFallback(KEY_FALLBACK + slot.key, urls.fallback)
            storage.removeValueForKey(KEY_PANEL_META + slot.key) // a new subscription starts without old panel data
            storage.removeValueForKey(KEY_DELETED_BY_USER + slot.key)
            MmkvManager.encodeSubscription(slot.subscriptionGuid, newSlotItem(slot, urls.primary, title))
        }

        override fun updateMeta(slot: SlotId, title: String?, fallback: String?) {
            if (fallback != null) setFallback(KEY_FALLBACK + slot.key, fallback)
            val item = slotItem(slot) ?: return
            if (title.isNullOrBlank() || item.remarks == title) return
            item.remarks = title
            MmkvManager.encodeSubscription(slot.subscriptionGuid, item)
        }

        override fun fetchStaged(slot: SlotId, urls: SlotUrls, title: String?): Boolean {
            discardStaged(slot)
            val url = urls.primary
            setFallback(KEY_STAGED_FALLBACK + slot.key, urls.fallback)
            // Same request settings as the slot; never auto-updated by upstream while staged.
            val staged = newSlotItem(slot, url, title, slotItem(slot)).apply {
                autoUpdate = false
                usageInfo = null
                lastUpdated = -1
            }
            val guid = stagingGuid(slot)
            MmkvManager.encodeSubscription(guid, staged)
            val result = AngConfigManager.updateConfigViaSub(SubscriptionCache(guid, staged))
            return result.successCount > 0 && MmkvManager.decodeServerList(guid).isNotEmpty()
        }

        override fun commitStaged(slot: SlotId, title: String?) {
            val guid = stagingGuid(slot)
            val staged = MmkvManager.decodeSubscription(guid) ?: return
            val stagedServers = MmkvManager.decodeServerList(guid).toList()
            val oldServers = MmkvManager.decodeServerList(slot.subscriptionGuid).toList()

            // 1) New URL and metadata (old usage/expiry are replaced, not merged).
            val item = newSlotItem(slot, staged.url, title, slotItem(slot)).apply {
                lastUpdated = staged.lastUpdated
                usageInfo = staged.usageInfo
            }
            MmkvManager.encodeSubscription(slot.subscriptionGuid, item)
            // The backup belongs to the new primary: never keep the old one with a new token.
            setFallback(KEY_FALLBACK + slot.key, fallbackUrl(slot, staged = true))
            setFallback(KEY_STAGED_FALLBACK + slot.key, null)
            putOrRemove(KEY_PANEL_META + slot.key, storage.decodeString(KEY_STAGED_PANEL_META + slot.key))
            storage.removeValueForKey(KEY_STAGED_PANEL_META + slot.key)
            // The panel's interval of the new subscription, when its staged response carried one.
            storage.decodeLong(KEY_STAGED_INTERVAL + slot.key, 0L).takeIf { it > 0 }?.let { item.updateInterval = it }
            storage.removeValueForKey(KEY_STAGED_INTERVAL + slot.key)
            // 2) Move staged server payloads to the slot, then publish the slot index.
            stagedServers.forEach { g ->
                MmkvManager.decodeServerConfig(g)?.let { cfg ->
                    cfg.subscriptionId = slot.subscriptionGuid
                    MmkvManager.encodeServerConfig(g, cfg)
                }
            }
            MmkvManager.encodeServerList(stagedServers.toMutableList(), slot.subscriptionGuid)
            MmkvManager.encodeServerList(mutableListOf(), guid)
            // 3) Drop the old servers with their delay statistics, then the empty staging subscription.
            MmkvManager.removeServers(oldServers.filterNot { it in stagedServers }, slot.subscriptionGuid)
            MmkvManager.removeSubscription(guid)
        }

        override fun discardStaged(slot: SlotId) {
            setFallback(KEY_STAGED_FALLBACK + slot.key, null)
            storage.removeValueForKey(KEY_STAGED_PANEL_META + slot.key)
            storage.removeValueForKey(KEY_STAGED_INTERVAL + slot.key)
            val guid = stagingGuid(slot)
            if (MmkvManager.decodeSubscription(guid) != null || MmkvManager.decodeServerList(guid).isNotEmpty()) {
                MmkvManager.removeSubscription(guid)
            }
        }
    }

    /** Removes staging leftovers of an interrupted replacement (e.g. process killed mid-way). */
    fun cleanupStaging() = SlotId.entries.forEach { slotStorage.discardStaged(it) }

    /**
     * Deleted by the user on the subscriptions screen (A-018): subscription, its servers, the periodic
     * update and per-slot choices go. Never called on a failed or odd server response (#10).
     */
    /** Set by the user's "Удалить" only; cleared as soon as the slot gets a subscription again by any way. */
    fun deletedByUser(slot: SlotId): Boolean = storage.decodeBool(KEY_DELETED_BY_USER + slot.key, false)

    fun removeSlot(slot: SlotId, byUser: Boolean = false) {
        if (byUser) storage.encode(KEY_DELETED_BY_USER + slot.key, true)
        SubscriptionUpdater.cancelOne(subId = slot.subscriptionGuid)
        slotStorage.discardStaged(slot)
        MmkvManager.removeSubscription(slot.subscriptionGuid)
        setManualServer(slot, null)
        setLastRejection(slot, null)
        setFallback(KEY_FALLBACK + slot.key, null)
        storage.removeValueForKey(KEY_PANEL_META + slot.key)
        EasyRouting.forget(slot)
    }

    /** Blocking network call: run off the main thread. Returns true when servers were fetched. */
    fun refreshSlot(slot: SlotId): Boolean = refreshSlot(slot, scheduled = false) == true

    /**
     * One update of a slot at a time across processes (worker, app, device sync): a lease in the multi-process
     * store. [scheduled]: called by the periodic worker, which must not replace its own work. A manual update
     * waits for a running one, then restarts the timer from the new success time (#25).
     * Returns null when another update held the slot for too long.
     */
    fun refreshSlot(slot: SlotId, scheduled: Boolean, onlyIfStale: Boolean = false): Boolean? {
        if (!acquireLease(slot, waitMs = if (scheduled) 0 else 60_000)) return null
        try {
            val item = slotItem(slot) ?: return false
            // #25: read again under the lease; another runner may have finished while this one waited.
            if (onlyIfStale && online.shpyn.easy.core.schedule.OverdueWatch.isFresh(item.updateInterval, item.lastUpdated, System.currentTimeMillis())) return null
            val ok = AngConfigManager.updateConfigViaSub(SubscriptionCache(slot.subscriptionGuid, item)).successCount > 0
            if (ok && !scheduled) SubscriptionUpdater.syncOne(subId = slot.subscriptionGuid)
            return ok
        } finally {
            storage.removeValueForKey(KEY_UPDATE_LEASE + slot.key)
        }
    }

    private fun acquireLease(slot: SlotId, waitMs: Long): Boolean {
        val until = System.currentTimeMillis() + waitMs
        while (true) {
            synchronized(this) {
                val now = System.currentTimeMillis()
                if (storage.decodeLong(KEY_UPDATE_LEASE + slot.key, 0L) <= now) {
                    storage.encode(KEY_UPDATE_LEASE + slot.key, now + LEASE_MS)
                    return true
                }
            }
            if (System.currentTimeMillis() >= until) return false
            Thread.sleep(500)
        }
    }

    private fun defaultTitle(slot: SlotId) = when (slot) {
        SlotId.WIFI -> "Shpun Wi-Fi"
        SlotId.MOBILE -> "Shpun Mobile"
    }
}
