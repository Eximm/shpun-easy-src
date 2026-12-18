package online.shpyn.easy.ui

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.TestServiceMessage
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.MmkvManager

import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import online.shpyn.easy.EasyActivation
import online.shpyn.easy.EasyDevice
import online.shpyn.easy.EasyRouting
import online.shpyn.easy.EasyStore
import online.shpyn.easy.core.network.ConnectionMode
import online.shpyn.easy.core.network.NetworkKind
import online.shpyn.easy.core.network.ReconnectGuard
import online.shpyn.easy.core.network.SlotChoice
import online.shpyn.easy.core.network.SlotSelector
import online.shpyn.easy.core.ping.PingSeries
import com.v2ray.ang.extension.isComplexType
import online.shpyn.easy.core.slots.SlotChange
import online.shpyn.easy.core.slots.SlotId
import online.shpyn.easy.core.slots.SlotProblem
import online.shpyn.easy.core.slots.SlotStatus
import online.shpyn.easy.core.subscription.SubscriptionResponseValidator

data class EasyUiState(
    val running: Boolean = false,
    val busy: Boolean = false,
    /** #4: Shpun routing from the subscription; on unless switched off in the advanced settings. */
    val routingOn: Boolean = true,
    val mode: ConnectionMode = ConnectionMode.AUTO,
    val network: NetworkKind = NetworkKind.NONE,
    val slots: Map<SlotId, SlotStatus> = emptyMap(),
    val activeSlot: SlotId? = null,
    val fallback: Boolean = false,
    @StringRes val messageRes: Int? = null,
    val messageSlot: SlotId? = null,
    /** Slot shown on the main screen: the active one, else the one a connection would use now. */
    val displaySlot: SlotId? = null,
    val slotTitle: String? = null,
    val servers: List<ServerRow> = emptyList(),
    /** Null = automatic choice. */
    val manualServer: String? = null,
    val chosenServer: String? = null,
    /** #62: how many apps go without the VPN (split tunnelling). */
    val directApps: Int = 0,
    /** The server the subscription itself picks (its own automatic profile first); tapping it means "automatic". */
    val autoServer: String? = null,
    val testing: Boolean = false,
    /** Servers still waiting for their first result of this check: shown as "…", never as an old value. */
    val pingPending: Set<String> = emptySet(),
    /** #57: servers of the last check that got no result at all (check stopped or test process lost): "не проверен". */
    val pingUnmeasured: Set<String> = emptySet(),
    /** Response time of the running connection (one request through the live core, like Happ); null = not measured. */
    val liveDelay: Long? = null,
    val liveDelayPending: Boolean = false,
    val connectedSince: Long = 0,
    /** Slot being refreshed from the subscriptions screen. */
    val refreshing: SlotId? = null,
    /** Panel titles of both slots for the subscriptions screen. */
    val titles: Map<SlotId, String> = emptyMap(),
    /** Recovery code of this installation (#11), null until the server issued one. */
    val deviceCode: String? = null,
    val device: DeviceView = DeviceView.UNKNOWN,
    /** The last code refresh the user asked for failed; shown in the code form only, cleared by any good answer. */
    val deviceError: Boolean = false,
    /** A buyer asked to bind this phone; shown with their mask for confirmation. */
    val pending: online.shpyn.easy.core.device.DeviceState.Pending? = null,
    val deviceSyncing: Boolean = false,
    /** The one "Shpun" subscription of the phone (#29); null when no mode is on the phone. */
    val bundle: online.shpyn.easy.core.bundle.BundleSummary? = null,
    /** Other subscriptions stored on this phone (#31), each with its own data. */
    val others: List<OtherBundle> = emptyList(),
    /** Bundle being checked before a switch. */
    val switching: String? = null,
    /** Profile the core actually runs while protection is on (#32); null when off. */
    val runningServerId: String? = null,
    val runningServerName: String? = null,
    /** Last successful update and panel period of each mode on the phone (#32). */
    val updates: Map<SlotId, SlotUpdate> = emptyMap(),
    /** #57: the newest abnormal end of an app process in the last two weeks, shown in Settings. */
    val lastExit: online.shpyn.easy.core.diag.ExitRecord? = null,
) {
    /** Server shown on Home: the running one while connected, else the one for the next connection. */
    val currentServerName: String? get() = if (running) runningServerName ?: chosen?.name else chosen?.name
    val currentServerId: String? get() = if (running) runningServerId ?: chosenServer else chosenServer

    enum class DeviceView { UNKNOWN, NOT_CONFIGURED, UNAVAILABLE, READY, REVOKED }

    /** No slot can carry traffic: show the recovery code on the main screen (contract "Восстановление"). */
    val canReplace: Boolean get() {
        val now = System.currentTimeMillis() / 1000
        return slots.isNotEmpty() && slots.values.all { !it.configured || it.problem(now) == SlotProblem.EXPIRED }
    }

    val needsRecovery: Boolean
        get() {
            val now = System.currentTimeMillis() / 1000
            return slots.values.none { it.configured && it.problem(now) == null }
        }

    /** The panel refused this device (#8): shown as the error state of the main screen. */
    val deviceRejected: Boolean get() = messageRes in DEVICE_ERRORS

    val chosen: ServerRow? get() = servers.firstOrNull { it.id == chosenServer }

    companion object {
        val DEVICE_ERRORS = setOf(R.string.easy_msg_hwid_not_supported, R.string.easy_msg_device_limit)
        val SUCCESS_MESSAGES = setOf(R.string.easy_msg_link_saved, R.string.easy_msg_updated, R.string.easy_msg_slot_updated, R.string.easy_msg_sub_deleted, R.string.easy_msg_restored, R.string.easy_msg_switched)
    }
}

/** [lastUpdatedMs] <= 0: never updated. [intervalMinutes] from the panel; [auto] false: no background updates. */
data class SlotUpdate(val lastUpdatedMs: Long, val intervalMinutes: Long, val auto: Boolean)

data class OtherBundle(val id: String, val summary: online.shpyn.easy.core.bundle.BundleSummary)

/** [delayMs]: 0 = not measured, negative = no answer. */
data class ServerRow(val id: String, val name: String, val detail: String, val delayMs: Long)

sealed class EasyEvent {
    /** Activity must run VpnService.prepare() and call [EasyViewModel.startPrepared]. */
    data object NeedVpnPermission : EasyEvent()
}

/**
 * Main-screen logic of Shpun Easy.
 *
 * PROTOTYPE LIMITATION: automatic slot switching on network change runs only while this ViewModel
 * is alive (screen open). Background switching belongs in the service process (task A-009).
 */
class EasyViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(EasyUiState(mode = EasyStore.mode))
    val state: StateFlow<EasyUiState> = _state.asStateFlow()

    private val eventChannel = Channel<EasyEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private val guard = ReconnectGuard()
    private var guardJob: Job? = null
    private val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_STATE_RUNNING, AppConfig.MSG_STATE_START_SUCCESS -> {
                    val now = System.currentTimeMillis()
                    val since = EasyStore.connectedSince.takeIf { it > 0 && intent.getIntExtra("key", 0) == AppConfig.MSG_STATE_RUNNING }
                        ?: now.also { EasyStore.connectedSince = it }
                    val fresh = intent.getIntExtra("key", 0) == AppConfig.MSG_STATE_START_SUCCESS
                    if (fresh) resetLiveProbe()
                    _state.update { it.copy(running = true, busy = false, messageRes = null, connectedSince = since,
                        liveDelayPending = !fresh && it.liveDelayPending,
                        liveDelay = if (fresh) null else it.liveDelay) }
                    // A new connection (or the screen found one running): measure it once; the core needs a moment.
                    if (fresh || _state.value.liveDelay == null) viewModelScope.launch { delay(LIVE_DELAY_SETTLE_MS); checkConnection() }
                    if (_state.value.activeSlot == null) {
                        // Screen opened while the VPN already ran: recover the live slot, or a manual
                        // server choice would only apply after the next reconnect.
                        viewModelScope.launch {
                            val live = withContext(Dispatchers.IO) { EasyStore.runningSlot() }
                            _state.update { if (it.running && it.activeSlot == null) it.copy(activeSlot = live) else it }
                            reloadSlots()
                        }
                    } else reloadSlots()
                }
                AppConfig.MSG_STATE_NOT_RUNNING, AppConfig.MSG_STATE_STOP_SUCCESS -> {
                    resetLiveProbe()
                    EasyStore.connectedSince = 0
                    _state.update { it.copy(running = false, busy = false, activeSlot = null, connectedSince = 0,
                        liveDelay = null, liveDelayPending = false) }
                    reloadSlots()
                }
                AppConfig.MSG_MEASURE_DELAY_RESULT -> {
                    if (liveRequest == null || intent.getStringExtra(MessageHelper.EXTRA_REQUEST_ID) != liveRequest) return
                    @Suppress("DEPRECATION")
                    val r = intent.getSerializableExtra("content") as? com.v2ray.ang.dto.ConnectionTestResult ?: return
                    resetLiveProbe()
                    // Only the time is used; the country/IP part of upstream's second message is never shown.
                    _state.update { st ->
                        st.copy(liveDelay = r.delayMillis, liveDelayPending = false,
                            servers = st.servers.map { row -> if (row.id == st.runningServerId) row.copy(delayMs = r.delayMillis) else row })
                    }
                }
                AppConfig.MSG_MEASURE_DELAY_CANCEL -> {
                    if (liveRequest == null || intent.getStringExtra(MessageHelper.EXTRA_REQUEST_ID) != liveRequest) return
                    resetLiveProbe()
                    _state.update { it.copy(liveDelayPending = false) }
                }
                AppConfig.MSG_MEASURE_CONFIG_SUCCESS -> {
                    val series = ping ?: return
                    val request = intent.getStringExtra(MessageHelper.EXTRA_REQUEST_ID)
                    if (!series.owns(request)) return // an older check: changes nothing, reloads nothing
                    @Suppress("DEPRECATION")
                    val r = intent.getSerializableExtra("content") as? com.v2ray.ang.dto.RealPingResult ?: return
                    val shown = series.onResult(request, r.guid, r.delayMillis, System.currentTimeMillis()) ?: return
                    // One row changes: no store reload per result.
                    _state.update { st ->
                        st.copy(pingPending = series.waiting,
                            servers = st.servers.map { row -> if (row.id == r.guid) row.copy(delayMs = shown) else row })
                    }
                }
                AppConfig.MSG_MEASURE_CONFIG_FINISH, AppConfig.MSG_MEASURE_CONFIG_CANCEL -> {
                    val series = ping ?: return
                    val request = intent.getStringExtra(MessageHelper.EXTRA_REQUEST_ID)
                    if (!series.owns(request)) return
                    if (series.onPassEnd(request, System.currentTimeMillis())) endPing(series)
                }
                AppConfig.MSG_STATE_START_FAILURE ->
                    _state.update { it.copy(running = false, busy = false, messageRes = R.string.easy_msg_start_failed) }
            }
        }
    }

    /** Listens to the underlying (non-VPN) network, like upstream NetworkMonitor. */
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            onNetwork(kindOf(caps))
        }

        override fun onLost(network: Network) {
            onNetwork(NetworkKind.NONE)
        }
    }

    init {
        viewModelScope.launch {
            val records = withContext(Dispatchers.IO) { online.shpyn.easy.EasyExitLog.collect(app) }
            val recent = records.firstOrNull()?.takeIf { System.currentTimeMillis() - it.timeMs < EXIT_SHOWN_MS }
            _state.update { it.copy(lastExit = recent) }
        }
        runCatching {
            ContextCompat.registerReceiver(app, serviceReceiver, IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY), Utils.receiverFlags())
            MessageHelper.sendMsg2Service(app, AppConfig.MSG_REGISTER_CLIENT, "")
        }.onFailure { LogUtil.e(AppConfig.TAG, "Shpun: register receiver failed", it) }
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            // requestNetwork (not registerNetworkCallback): we want THE default non-VPN network, not all of them.
            connectivity.requestNetwork(request, networkCallback)
        }.onFailure { LogUtil.e(AppConfig.TAG, "Shpun: network callback failed", it) }

        viewModelScope.launch {
            // #4: no upstream presets or bundled geo files; rules and geo files come from the panel's profile.
            withContext(Dispatchers.IO) { EasyRouting.startUp(app) }
            _state.update { it.copy(routingOn = EasyRouting.enabled, directApps = EasySplit.direct().size) }
            val outcome = withContext(Dispatchers.IO) {
                EasyStore.cleanupStaging()
                EasyActivation.applyEmbedded(app).also {
                    EasyStore.ensureClientIdentityAndSchedules()
                    EasyStore.ensureActiveBundle()
                }
            }
            LogUtil.i(AppConfig.TAG, "Shpun activation outcome: $outcome")
            if (outcome is EasyActivation.Outcome.Applied) {
                withContext(Dispatchers.IO) { outcome.slots.forEach { EasyStore.refreshSlot(it) } }
            }
            reloadSlots()
            // #29: installations from before the panel data have none until the next update; fetch it once in
            // the background. A failed fetch keeps the working profile (nothing is replaced on failure).
            val missing = SlotId.entries.filter { EasyStore.slotItem(it) != null && EasyStore.panelMeta(it) == null }
            if (missing.isNotEmpty()) {
                withContext(Dispatchers.IO) { missing.forEach { EasyStore.refreshSlot(it) } }
                reloadSlots()
            }
            // Registration never blocks the VPN: it runs after the slots are usable.
            syncDevice()
        }
    }

    private var pendingPoll: Job? = null

    /**
     * Reads the device state from the Easy API (#11/#25): code, pending confirmation, new slot revisions.
     * [restore]: empty slots the user explicitly wants back.
     */
    fun syncDevice(restore: Set<SlotId> = emptySet(), userAction: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(deviceSyncing = true) }
            // A refresh the user pressed is the explicit action that may bring back a bundle deleted here (#31),
            // also while another bundle is in use.
            val result = withContext(Dispatchers.IO) { EasyDevice.sync(getApplication(), restore, explicit = userAction || restore.isNotEmpty()) }
            showDevice(result, userAction)
        }
    }

    fun confirmPending(accept: Boolean) {
        val p = _state.value.pending ?: return
        val connect = accept && _state.value.canReplace && !_state.value.busy
        viewModelScope.launch {
            _state.update { it.copy(deviceSyncing = true, pending = null) }
            val result = withContext(Dispatchers.IO) { EasyDevice.confirm(getApplication(), p.requestId, accept) }
            showDevice(result, userAction = accept)
            val id = (result as? EasyDevice.Result.Ok)?.acceptedId
            if (connect && id != null && !_state.value.busy) {
                if (id == EasyStore.activeBundleId) {
                    if (!_state.value.running) toggle()
                } else if (_state.value.canReplace) switchAndMaybeStart(id, true)
            }
        }
    }

    private suspend fun showDevice(result: EasyDevice.Result, userAction: Boolean) {
        val view = when (result) {
            is EasyDevice.Result.Ok -> EasyUiState.DeviceView.READY
            EasyDevice.Result.NotConfigured -> EasyUiState.DeviceView.NOT_CONFIGURED
            EasyDevice.Result.Unavailable -> EasyUiState.DeviceView.UNAVAILABLE
            EasyDevice.Result.Revoked -> EasyUiState.DeviceView.REVOKED
        }
        val applied = (result as? EasyDevice.Result.Ok)?.applied.orEmpty()
        _state.update {
            it.copy(
                deviceSyncing = false, device = view,
                deviceCode = EasyStore.deviceCode?.takeIf { c -> online.shpyn.easy.core.device.DeviceCode.isValid(c) },
                pending = (result as? EasyDevice.Result.Ok)?.state?.pending,
                deviceError = when (view) {
                    EasyUiState.DeviceView.UNAVAILABLE -> userAction || it.deviceError
                    else -> false
                },
                messageRes = when {
                    applied.isNotEmpty() -> R.string.easy_msg_restored
                    // an older screen-wide device error never outlives a good answer, even with unchanged revisions
                    it.messageRes == R.string.easy_msg_device_unavailable -> null
                    else -> it.messageRes
                },
            )
        }
        reloadSlots() // other subscriptions may have been added even when the working slots did not change
        // Pending: re-read while the screen is open (server sends Retry-After 15 s) until it is answered or expires.
        pendingPoll?.cancel()
        if (_state.value.pending != null) {
            pendingPoll = viewModelScope.launch {
                kotlinx.coroutines.delay(15_000)
                syncDevice()
            }
        }
    }

    fun reloadSlots() {
        viewModelScope.launch {
            val s = _state.value
            val view = withContext(Dispatchers.IO) {
                val slots = EasyStore.allSlotStatus()
                val display = displaySlotOf(s, slots)
                val rows = display?.let { slot ->
                    EasyStore.serverInfos(slot).map { ServerRow(it.entry.id, it.name, it.detail, it.entry.delayMs) }
                }.orEmpty()
                val titles = SlotId.entries.mapNotNull { s -> EasyStore.slotItem(s)?.remarks?.takeIf { it.isNotBlank() }?.let { s to it } }.toMap()
                val runningId = if (s.running) MmkvManager.getSelectServer() else null
                val runningName = runningId?.let { g -> rows.firstOrNull { it.id == g }?.name ?: MmkvManager.decodeServerConfig(g)?.remarks }
                val updates = SlotId.entries.mapNotNull { sl ->
                    EasyStore.slotItem(sl)?.let { sl to SlotUpdate(it.lastUpdated, it.updateInterval, it.autoUpdate) }
                }.toMap()
                SlotView(slots, display, display?.let { titles[it] }, rows,
                    display?.let { EasyStore.manualServer(it) }, display?.let { EasyStore.chosenServer(it) }, titles,
                    EasyStore.bundleSummary().takeIf { slots.values.any { st -> st.configured } },
                    EasyStore.bundleRecords().filter { r -> r.id != EasyStore.activeBundleId && r.slots.isNotEmpty() }
                        .map { r -> OtherBundle(r.id, r.summary) }, runningId, runningName, updates,
                    display?.let { EasyStore.autoServer(it) })
            }
            _state.update {
                it.copy(slots = view.slots, displaySlot = view.slot, slotTitle = view.title, servers = view.rows,
                    manualServer = view.manual?.takeIf { m -> m != view.auto }, chosenServer = view.chosen, titles = view.titles, bundle = view.bundle,
                    others = view.others, runningServerId = view.runningId, runningServerName = view.runningName, updates = view.updates,
                    autoServer = view.auto)
            }
        }
    }

    private data class SlotView(
        val slots: Map<SlotId, SlotStatus>, val slot: SlotId?, val title: String?,
        val rows: List<ServerRow>, val manual: String?, val chosen: String?, val titles: Map<SlotId, String>,
        val bundle: online.shpyn.easy.core.bundle.BundleSummary?,
        val others: List<OtherBundle>,
        val runningId: String?,
        val runningName: String?,
        val updates: Map<SlotId, SlotUpdate>,
        val auto: String?,
    )

    private fun displaySlotOf(s: EasyUiState, slots: Map<SlotId, SlotStatus>): SlotId? {
        if (s.running && s.activeSlot != null) return s.activeSlot
        val network = if (s.network == NetworkKind.NONE) currentNetworkKind() else s.network
        val choice = SlotSelector.choose(s.mode, network, slots, nowSec())
        LogUtil.d(AppConfig.TAG, "Shpun: display slot, mode=${s.mode} network=$network (state ${s.network}) choice=$choice")
        (choice as? SlotChoice.Use)?.let { return it.slot }
        return when (s.mode) {
            ConnectionMode.WIFI -> SlotId.WIFI
            ConnectionMode.MOBILE -> SlotId.MOBILE
            ConnectionMode.AUTO -> SlotId.entries.firstOrNull { slots[it]?.configured == true }
        }?.takeIf { slots[it]?.configured == true }
    }

    /** Server list: null = automatic. Reconnects only when the shown slot is the one in use. */
    fun chooseServer(picked: String?) {
        val slot = _state.value.displaySlot ?: return
        // No separate "automatic" item: the server the subscription picks by itself is the automatic choice.
        val guid = picked?.takeIf { it != _state.value.autoServer }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { EasyStore.setManualServer(slot, guid) }
            val s = _state.value
            val live = s.activeSlot ?: if (s.running) withContext(Dispatchers.IO) { EasyStore.runningSlot() } else null
            if (s.running && live == slot) {
                withContext(Dispatchers.IO) { selectServerOf(slot) }
                LauncherManager.restartService(getApplication())
            }
            reloadSlots()
        }
    }

    /**
     * Real-ping of the shown slot's servers through upstream CoreTestService (#57).
     *
     * Two passes start together while the screen is in front (a start from the background may be refused):
     * a parallel TCP connect for plain links, answering within about a second, and the real check through each
     * proxy for every server, the server in use requested first (the core guard takes them roughly, not strictly,
     * in that order). Each result fills its row as it comes. Full Xray profiles
     * (the panel's XRAY_JSON) have no single address for TCP and are checked one at a time by the core (JNI guard),
     * up to 12 s each when a server does not answer. The button stays busy until the real check ends, so a second
     * press never queues another full series behind the first one. A watchdog ends the check if the test process
     * is lost: rows without a result then read "не проверен", not "нет ответа".
     * serverGuids, not subscriptionId: upstream's "remove invalid after test" must never delete slot servers.
     */
    fun testPing() {
        val s = _state.value
        val ids = s.servers.map { it.id }
        if (ids.isEmpty() || s.testing) return
        val gen = ++pingGen
        _state.update { it.copy(testing = true, pingPending = ids.toSet(), pingUnmeasured = emptySet()) }
        viewModelScope.launch {
            val ordered = PingSeries.order(ids, listOf(s.currentServerId, s.chosenServer))
            val quick = withContext(Dispatchers.IO) { ordered.filter(::tcpMeasurable) }
            if (gen != pingGen) return@launch
            val series = PingSeries(gen, ordered, quick, System.currentTimeMillis())
            ping = series
            LogUtil.i(AppConfig.TAG, "Shpun: ping #$gen start, servers=${ordered.size} tcp=${quick.size}")
            if (quick.isNotEmpty())
                MessageHelper.sendMsg2TestService(getApplication(),
                    TestServiceMessage(AppConfig.MSG_MEASURE_CONFIG_START, serverGuids = quick, onlyTcp = true), series.tcpRequest)
            MessageHelper.sendMsg2TestService(getApplication(),
                TestServiceMessage(AppConfig.MSG_MEASURE_CONFIG_START, serverGuids = ordered), series.realRequest)
            pingWatchdog?.cancel()
            pingWatchdog = viewModelScope.launch {
                delay(PingSeries.limitMs(ordered.size))
                if (ping === series && !series.finished) {
                    LogUtil.w(AppConfig.TAG, "Shpun: ping #$gen got no end message, stopping it")
                    MessageHelper.sendMsg2TestService(getApplication(), TestServiceMessage(AppConfig.MSG_MEASURE_CONFIG_CANCEL))
                    series.abandon(System.currentTimeMillis())
                    endPing(series)
                }
            }
        }
    }

    /**
     * Response time of the running connection, as Happ shows it: one request through the core that already carries
     * the traffic (upstream MSG_MEASURE_DELAY), so no second core, no JNI queue, usually about a second.
     */
    fun checkConnection() {
        val s = _state.value
        if (!s.running || s.liveDelayPending) return
        val request = "$LIVE_REQUEST#${++liveGen}"
        liveRequest = request
        _state.update { it.copy(liveDelayPending = true) }
        MessageHelper.sendMsg2ServiceForResult(getApplication(), AppConfig.MSG_MEASURE_DELAY, request) { handled ->
            if (!handled && liveRequest == request) _state.update { it.copy(liveDelayPending = false) }
        }
        liveWatchdog?.cancel()
        liveWatchdog = viewModelScope.launch {
            delay(LIVE_DELAY_LIMIT_MS) // the core gives up after 12 s, twice at most
            if (liveRequest == request && _state.value.liveDelayPending) {
                liveRequest = null
                _state.update { it.copy(liveDelayPending = false, liveDelay = -1) }
            }
        }
    }

    private fun resetLiveProbe() {
        liveRequest = null
        liveWatchdog?.cancel()
    }

    private var liveRequest: String? = null
    private var liveGen = android.os.SystemClock.elapsedRealtimeNanos()
    private var liveWatchdog: Job? = null

    private var ping: PingSeries? = null
    private var pingGen = android.os.SystemClock.elapsedRealtime().toInt()
    private var pingWatchdog: Job? = null

    private fun endPing(series: PingSeries) {
        if (ping !== series) return
        pingWatchdog?.cancel()
        val first = series.firstResultAtMs?.let { it - series.startedAtMs }
        val total = (series.endedAtMs ?: System.currentTimeMillis()) - series.startedAtMs
        LogUtil.w(AppConfig.TAG, "Shpun: ping #${series.generation} end, first=${first ?: "-"}ms total=${total}ms " +
            "results=${series.values.size} answered=${series.values.count { it.value > 0 }} unmeasured=${series.unmeasured.size}")
        _state.update { it.copy(testing = false, pingPending = emptySet(), pingUnmeasured = series.unmeasured) }
        reloadSlots()
    }

    /** Same test as upstream's TCP pass (RealPingWorkerService.startTcping): only plain links have one address. */
    private fun tcpMeasurable(guid: String): Boolean {
        val config = MmkvManager.decodeServerConfig(guid) ?: return false
        return !config.configType.isComplexType()
            && config.configType != com.v2ray.ang.enums.EConfigType.HYSTERIA2
            && config.configType != com.v2ray.ang.enums.EConfigType.WIREGUARD
            && config.alpn?.split(',')?.all { it.trim().startsWith("h3") } != true
            && !config.server.isNullOrEmpty()
            && config.serverPort?.toIntOrNull() != null
    }

    /** The user swiped the result message away or it faded out; a device rejection is a card, not a message. */
    /** A message from the activity (no help link, no browser): shown as a banner like any other result. */
    fun showMessage(res: Int) = _state.update { if (it.deviceRejected) it else it.copy(messageRes = res, messageSlot = null) }

    fun clearMessage() {
        _state.update { if (it.deviceRejected) it else it.copy(messageRes = null, messageSlot = null) }
    }

    fun setMode(mode: ConnectionMode) {
        EasyStore.mode = mode
        _state.update { it.copy(mode = mode) }
        reloadSlots()
        guard.resetByUser()
        if (_state.value.running) switchIfNeeded(userAction = true)
    }

    /** #4: advanced switch. Takes effect at the next connection, as in Happ. */
    /** #62: store the apps that go without the VPN; a running VPN reconnects once to take them. */
    fun setDirectApps(apps: Set<String>) {
        val running = _state.value.running
        _state.update { it.copy(directApps = apps.size) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { EasySplit.save(apps) }
            if (running) LauncherManager.restartService(getApplication())
        }
    }

    fun setRouting(on: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { EasyRouting.enabled = on }
            _state.update {
                it.copy(routingOn = on, messageSlot = null,
                    messageRes = if (on) R.string.easy_msg_routing_on else R.string.easy_msg_routing_off)
            }
        }
    }

    /** The big button. */
    fun toggle() {
        guard.resetByUser()
        if (_state.value.running) {
            _state.update { it.copy(busy = true) }
            LauncherManager.stopService(getApplication())
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = true, messageRes = null, messageSlot = null) }
            val slot = prepareSlot() ?: return@launch
            _state.update { it.copy(activeSlot = slot.first, fallback = slot.second) }
            eventChannel.send(EasyEvent.NeedVpnPermission)
        }
    }

    /** Called by the activity once VPN permission is granted. */
    fun startPrepared() {
        LauncherManager.startService(getApplication())
    }

    fun permissionDenied() {
        _state.update { it.copy(busy = false, messageRes = R.string.easy_msg_vpn_denied) }
    }

    /** Adds a subscription to an empty slot. A stored link is never edited: delete it first (A-018). */
    fun importLink(slot: SlotId, url: String) {
        if (EasyStore.slotItem(slot) != null) {
            _state.update { it.copy(messageRes = R.string.easy_msg_slot_occupied, messageSlot = slot) }
            return
        }
        val clean = url.trim()
        if (!clean.startsWith("https://") && !clean.startsWith("http://")) {
            _state.update { it.copy(messageRes = R.string.easy_msg_bad_link) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val ok = withContext(Dispatchers.IO) {
                when (EasyStore.assignSlot(slot, clean, null)) {
                    SlotChange.REPLACED -> true
                    // The working slot was kept as it was.
                    SlotChange.REPLACEMENT_FAILED -> false
                    SlotChange.CREATED, SlotChange.UNCHANGED -> EasyStore.refreshSlot(slot)
                }.also { EasyStore.ensureActiveBundle() }
            }
            _state.update {
                it.copy(busy = false, messageRes = if (ok) R.string.easy_msg_link_saved else failureMessage(slot), messageSlot = slot)
            }
            reloadSlots()
        }
    }

    /** User deleted a slot on the subscriptions screen. Stops the VPN first when that slot is in use. */
    /**
     * "Удалить" of the one subscription card (#29): both modes go, locally only, after the user confirmed. The tunnel
     * stops first. Services and HWID in the cabinet are untouched; nothing comes back by itself afterwards.
     */
    fun deleteBundle() {
        viewModelScope.launch {
            if (_state.value.running) LauncherManager.stopService(getApplication())
            withContext(Dispatchers.IO) {
                SlotId.entries.forEach { EasyStore.removeSlot(it, byUser = true) }
                EasyStore.activeBundleId?.let { EasyStore.forgetBundle(it) }
            }
            LogUtil.i(AppConfig.TAG, "Shpun: subscription deleted by user")
            _state.update { it.copy(messageRes = R.string.easy_msg_sub_deleted, messageSlot = null, activeSlot = null) }
            reloadSlots()
        }
    }

    /**
     * Switch to another stored subscription (#31). Its modes are fetched and checked first, then the server
     * confirms (for a bundle it knows); any failure keeps the current subscription. A running VPN moves over.
     */
    fun switchBundle(id: String) = switchAndMaybeStart(id, false)

    private fun switchAndMaybeStart(id: String, start: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, switching = id, messageRes = null) }
            val app = getApplication<Application>()
            val result = withContext(Dispatchers.IO) {
                EasyStore.switchBundle(id) { id !in EasyStore.serverBundleIds || EasyDevice.select(app, id) }
            }
            LogUtil.i(AppConfig.TAG, "Shpun: switch bundle -> $result")
            val s = _state.value
            if (result == EasyStore.SwitchResult.OK && s.running) {
                val slot = withContext(Dispatchers.IO) {
                    (s.activeSlot?.takeIf { EasyStore.slotItem(it) != null } ?: SlotId.entries.firstOrNull { EasyStore.slotItem(it) != null })
                        ?.also { selectServerOf(it) }
                }
                _state.update { it.copy(activeSlot = slot) }
                if (slot != null) LauncherManager.restartService(app) else LauncherManager.stopService(app)
            }
            _state.update {
                it.copy(busy = false, switching = null,
                    messageRes = if (result == EasyStore.SwitchResult.OK) R.string.easy_msg_switched else R.string.easy_msg_switch_failed,
                    messageSlot = null)
            }
            reloadSlots()
            if (result == EasyStore.SwitchResult.SERVER_REFUSED) syncDevice()
            if (start && result == EasyStore.SwitchResult.OK && !s.running && !_state.value.running) toggle()
        }
    }

    /** Deletes a subscription that is not in use; the one in use and the others stay as they are. */
    fun deleteOther(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { EasyStore.forgetBundle(id) }
            _state.update { it.copy(messageRes = R.string.easy_msg_sub_deleted, messageSlot = null) }
            reloadSlots()
        }
    }

    /** Link or QR import of a single key goes to the first empty mode (other ways, when there is no subscription). */
    fun importLink(url: String) {
        val slot = SlotId.entries.firstOrNull { EasyStore.slotItem(it) == null }
        if (slot == null) {
            _state.update { it.copy(messageRes = R.string.easy_msg_slot_occupied, messageSlot = null) }
            return
        }
        importLink(slot, url)
    }

    fun refreshSlot(slot: SlotId) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, refreshing = slot) }
            val ok = withContext(Dispatchers.IO) { EasyStore.refreshSlot(slot) }
            _state.update {
                it.copy(busy = false, refreshing = null, messageSlot = slot,
                    messageRes = if (ok) R.string.easy_msg_slot_updated else failureMessage(slot))
            }
            reloadSlots()
        }
    }

    /**
     * Re-reads the device state when the user comes back to the app (e.g. from the ShpunApp cabinet after
     * entering the code), at most every 10 s: a new binding request then shows up for confirmation.
     */
    fun onResumed() {
        val now = System.currentTimeMillis()
        if (now - lastResumeSync < 10_000 || _state.value.deviceSyncing) return
        lastResumeSync = now
        syncDevice()
    }

    private var lastResumeSync = 0L

    fun refreshAll() {
        syncDevice() // new subscriptions and binding requests come with the device state
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val ok = withContext(Dispatchers.IO) { SlotId.entries.filter { EasyStore.slotItem(it) != null }.map { EasyStore.refreshSlot(it) } }
            val rejected = SlotId.entries.firstOrNull { EasyStore.lastRejection(it) != null }
            _state.update {
                it.copy(
                    busy = false,
                    // Nothing on the phone means nothing was updated: never report success for an empty list.
                    messageRes = when {
                        ok.isEmpty() -> R.string.easy_msg_nothing_to_update
                        ok.all { r -> r } -> R.string.easy_msg_updated
                        else -> rejected?.let(::failureMessage) ?: R.string.easy_msg_update_failed
                    },
                    messageSlot = rejected,
                )
            }
            reloadSlots()
        }
    }

    /** Why a slot update failed, in words the user can act on (#8). */
    private fun failureMessage(slot: SlotId): Int = when (EasyStore.lastRejection(slot)) {
        SubscriptionResponseValidator.Rejection.HWID_NOT_SUPPORTED -> R.string.easy_msg_hwid_not_supported
        SubscriptionResponseValidator.Rejection.DEVICE_LIMIT -> R.string.easy_msg_device_limit
        SubscriptionResponseValidator.Rejection.SERVICE_PROFILE -> R.string.easy_msg_service_profile
        null -> R.string.easy_msg_update_failed
    }

    /** Chooses the slot, refreshes it if it has no servers yet, selects a server. Null = cannot connect (message set). */
    private suspend fun prepareSlot(): Pair<SlotId, Boolean>? {
        val s = _state.value
        var slots = withContext(Dispatchers.IO) { EasyStore.allSlotStatus() }
        // Slot configured but never downloaded (e.g. right after activation without network): try once.
        val network = if (s.network == NetworkKind.NONE) currentNetworkKind() else s.network
        var choice = SlotSelector.choose(s.mode, network, slots, nowSec())
        if (choice is SlotChoice.NoSubscription && choice.problem == SlotProblem.NO_SERVERS) {
            withContext(Dispatchers.IO) { EasyStore.refreshSlot(choice.slot) }
            slots = withContext(Dispatchers.IO) { EasyStore.allSlotStatus() }
            choice = SlotSelector.choose(s.mode, network, slots, nowSec())
        }
        _state.update { it.copy(slots = slots) }
        return when (choice) {
            is SlotChoice.Use -> {
                selectServerOf(choice.slot)
                choice.slot to choice.fallback
            }
            SlotChoice.NoNetwork -> {
                _state.update { it.copy(busy = false, messageRes = R.string.easy_msg_no_network) }
                null
            }
            is SlotChoice.NoSubscription -> {
                val res = when (choice.problem) {
                    SlotProblem.MISSING -> R.string.easy_msg_slot_missing
                    SlotProblem.EXPIRED -> R.string.easy_msg_slot_expired
                    SlotProblem.NO_SERVERS -> failureMessage(choice.slot)
                }
                _state.update { it.copy(busy = false, messageRes = res, messageSlot = choice.slot) }
                null
            }
        }
    }

    private fun selectServerOf(slot: SlotId) {
        EasyStore.chosenServer(slot)?.let { MmkvManager.setSelectServer(it) }
        EasyRouting.apply(slot) // #4: each subscription brings its own routing
    }

    private fun onNetwork(kind: NetworkKind) {
        LogUtil.d(AppConfig.TAG, "Shpun: underlying network $kind")
        val now = System.currentTimeMillis()
        guard.onNetwork(kind, now)
        val changed = _state.value.network != kind
        _state.update { it.copy(network = kind) }
        if (changed && !_state.value.running) reloadSlots()
        guardJob?.cancel()
        guardJob = viewModelScope.launch {
            delay(DEBOUNCE_POLL_MS)
            val wait = guard.nextAllowedAt(System.currentTimeMillis()) - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            if (guard.poll(System.currentTimeMillis()) != null && _state.value.running) switchIfNeeded(userAction = false)
        }
    }

    private fun switchIfNeeded(userAction: Boolean) {
        viewModelScope.launch {
            val s = _state.value
            val slots = withContext(Dispatchers.IO) { EasyStore.allSlotStatus() }
            when (val choice = SlotSelector.choose(s.mode, s.network, slots, nowSec())) {
                is SlotChoice.Use -> if (choice.slot != s.activeSlot) {
                    LogUtil.i(AppConfig.TAG, "Shpun: switching to slot ${choice.slot.key} (user=$userAction)")
                    selectServerOf(choice.slot)
                    _state.update { it.copy(activeSlot = choice.slot, fallback = choice.fallback, slots = slots) }
                    LauncherManager.restartService(getApplication())
                }
                is SlotChoice.NoSubscription -> _state.update {
                    it.copy(slots = slots, messageRes = R.string.easy_msg_slot_missing, messageSlot = choice.slot)
                }
                SlotChoice.NoNetwork -> Unit // core keeps running; upstream NetworkMonitor handles recovery
            }
        }
    }

    private fun currentNetworkKind(): NetworkKind {
        val caps = connectivity.activeNetwork?.let { connectivity.getNetworkCapabilities(it) } ?: return NetworkKind.NONE
        return kindOf(caps)
    }

    override fun onCleared() {
        runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
        runCatching { MessageHelper.sendMsg2Service(getApplication(), AppConfig.MSG_UNREGISTER_CLIENT, "") }
        runCatching { getApplication<Application>().unregisterReceiver(serviceReceiver) }
        super.onCleared()
    }

    companion object {
        private const val DEBOUNCE_POLL_MS = 3_100L
        private const val EXIT_SHOWN_MS = 14L * 24 * 3600 * 1000
        private const val LIVE_REQUEST = "shpun-easy-live"
        private const val LIVE_DELAY_SETTLE_MS = 1_500L
        private const val LIVE_DELAY_LIMIT_MS = 30_000L

        private fun nowSec() = System.currentTimeMillis() / 1000

        fun kindOf(caps: NetworkCapabilities): NetworkKind = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkKind.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkKind.CELLULAR
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkKind.ETHERNET
            else -> NetworkKind.OTHER
        }
    }
}
