package online.shpyn.easy.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.mobile.AboutActivity
import com.v2ray.ang.ui.mobile.ScannerActivity
import com.v2ray.ang.ui.mobile.main.MainActivity
import kotlinx.coroutines.launch
import online.shpyn.easy.EasyStore
import online.shpyn.easy.core.slots.SlotId

/** #51: how often an open cabinet looks for new messages. */
private val CABINET_POLL_MS: Long = 60_000L

/** Launcher activity of Shpun Easy: one big button. Upstream v2rayNG UI stays reachable as "advanced". */
class EasyMainActivity : ComponentActivity() {

    private val vm: EasyViewModel by viewModels()
    private val cabinet: CabinetViewModel by viewModels()

    /** Bumped when the cabinet callback arrives: show the cabinet. */
    private val cabinetRequests = mutableIntStateOf(0)

    /** #33: the owner sign-in callback (debug test origin only, see the shpunDebug manifest). */
    private fun handleCallback(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (intent.action != Intent.ACTION_VIEW || data.scheme != "https" || data.path != "/easy/callback") return false
        intent.data = null // a recreated activity must not replay the callback
        cabinet.completeSignIn(data.toString())
        cabinetRequests.intValue++
        return true
    }

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) vm.startPrepared() else vm.permissionDenied()
    }

    // Foreground-service notification; the VPN works without it, so a denial is not fatal.
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val scanner = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringExtra("SCAN_RESULT")
        if (result.resultCode == RESULT_OK && text != null) vm.importLink(text)
    }

    /** Bumped when the app is reopened from the launcher icon or the VPN notification: show Home. */
    private val homeRequests = mutableIntStateOf(0)
    // Opened from the "update available" notification: check at once, past the 6-hour pause.
    private val updateFromNotice = mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) homeRequests.intValue++
        if (intent.getBooleanExtra(EasyUpdateWorker.EXTRA_CHECK, false)) updateFromNotice.intValue++
        handleCallback(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        lifecycleScope.launch {
            vm.events.collect { event ->
                when (event) {
                    EasyEvent.NeedVpnPermission -> requestVpnAndStart()
                }
            }
        }

        if (savedInstanceState == null) handleCallback(intent)
        if (savedInstanceState == null && intent.getBooleanExtra(EasyUpdateWorker.EXTRA_CHECK, false)) updateFromNotice.intValue++
        EasyUpdateWorker.schedule(applicationContext)

        setContent {
            ShpunTheme {
                val state by vm.state.collectAsStateWithLifecycle()
                var tab by rememberSaveable { mutableStateOf(EasyTab.HOME) }
                LaunchedEffect(homeRequests.intValue) { if (homeRequests.intValue > 0) tab = EasyTab.HOME }
                LaunchedEffect(cabinetRequests.intValue) { if (cabinetRequests.intValue > 0) tab = EasyTab.CABINET }
                val cabinetUi by cabinet.ui.collectAsStateWithLifecycle()
                LaunchedEffect(tab) { if (tab == EasyTab.CABINET && !cabinetUi.busy) cabinet.refresh() }
                // #51: an open cabinet looks for new messages once a minute, only while the app is on screen.
                val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
                LaunchedEffect(tab) {
                    if (tab != EasyTab.CABINET) return@LaunchedEffect
                    lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                        while (true) { kotlinx.coroutines.delay(CABINET_POLL_MS); if (!cabinet.ui.value.busy) cabinet.refresh(quiet = true) }
                    }
                }
                // Updates run in other processes (the worker, the VPN service, #25): each screen shows fresh data.
                LaunchedEffect(tab) { vm.reloadSlots() }
                // A result belongs to the screen it was shown on: going to another tab ends it, or it would
                // slide in again on every tab ("подписки обновлены" after each switch). Not on the first
                // composition: a message set while the app opens (an activation link) must still be seen.
                var shownTab by rememberSaveable { mutableStateOf(tab) }
                LaunchedEffect(tab) { if (tab != shownTab) { shownTab = tab; vm.clearMessage() } }
                var subsFrom by rememberSaveable { mutableStateOf(EasyTab.SETTINGS) }
                val openSubs = { from: EasyTab -> subsFrom = from; tab = EasyTab.SUBSCRIPTIONS }
                BackHandler(enabled = tab != EasyTab.HOME) {
                    tab = when (tab) {
                        EasyTab.SUBSCRIPTIONS -> subsFrom
                        EasyTab.CABINET, EasyTab.ADVANCED -> EasyTab.SETTINGS
                        EasyTab.SPLIT -> EasyTab.ADVANCED
                        else -> EasyTab.HOME
                    }
                }
                PendingDialog(state, vm::confirmPending)
                var updateRequest by rememberSaveable { mutableIntStateOf(0) }
                LaunchedEffect(updateFromNotice.intValue) { if (updateFromNotice.intValue > 0) updateRequest++ }
                UpdatePrompt(state.pending != null || state.busy, updateRequest, vm::showMessage)
                // Swiped away or faded out: the screens' result message goes.
                androidx.compose.runtime.CompositionLocalProvider(LocalNoticeDismiss provides { vm.clearMessage(); cabinet.clearMessage() }) {
                EasyShell(tab, onTab = { tab = it }, protected = state.running) {
                    when (tab) {
                        EasyTab.HOME -> HomeScreen(
                            state = state,
                            onToggle = vm::toggle,
                            onMode = vm::setMode,
                            onRefresh = vm::refreshAll,
                            onHelp = ::openHelp,
                            onServers = { tab = EasyTab.SERVERS },
                            onSubscriptions = { openSubs(EasyTab.HOME) },
                            onSendCode = ::sendCode,
                            onDeviceRefresh = ::restoreByCode,
                            onCabinet = { openUrl(getString(R.string.easy_cabinet_url)) },
                            onCheckConnection = vm::checkConnection,
                        )
                        EasyTab.SERVERS -> ServersScreen(
                            state = state,
                            onBack = { tab = EasyTab.HOME },
                            onChoose = vm::chooseServer,
                            onPing = vm::testPing,
                            onRefresh = vm::refreshAll,
                        )
                        EasyTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onSubscriptions = { openSubs(EasyTab.SETTINGS) },
                            onRefresh = vm::refreshAll,
                            onCabinet = { tab = EasyTab.CABINET },
                            onSupport = ::openHelp,
                            onAdvanced = { tab = EasyTab.ADVANCED },
                            onCheckUpdate = if (getString(R.string.easy_update_origin).isNotBlank() &&
                                resources.getStringArray(R.array.easy_update_keys).isNotEmpty()) ({ updateRequest++ }) else null,
                            onLicenses = { startActivity(Intent(this@EasyMainActivity, AboutActivity::class.java)) },
                            onSourceCode = { openUrl(getString(R.string.easy_source_url)) },
                        )
                        EasyTab.ADVANCED -> AdvancedScreen(
                            state = state,
                            onBack = { tab = EasyTab.SETTINGS },
                            onRouting = vm::setRouting,
                            onV2rayNg = { startActivity(Intent(this@EasyMainActivity, MainActivity::class.java)) },
                            onSplit = { tab = EasyTab.SPLIT },
                        )
                        EasyTab.SPLIT -> SplitTunnelScreen(
                            running = state.running,
                            onBack = { tab = EasyTab.ADVANCED },
                            onSave = vm::setDirectApps,
                        )
                        EasyTab.SUBSCRIPTIONS -> SubscriptionsScreen(
                            state = state,
                            onBack = { tab = subsFrom },
                            onImport = { vm.importLink(it) },
                            onScan = { scanner.launch(Intent(this@EasyMainActivity, ScannerActivity::class.java)) },
                            onRefresh = vm::refreshAll,
                            onDelete = vm::deleteBundle,
                            onSendCode = ::sendCode,
                            onDeviceRefresh = ::restoreByCode,
                            onCabinet = { openUrl(getString(R.string.easy_cabinet_url)) },
                            onSwitch = vm::switchBundle,
                            onDeleteOther = vm::deleteOther,
                        )
                        // #33/#36: the sign-in exists only where easy_account_origin is set (debug: the test stand).
                        EasyTab.CABINET -> CabinetScreen(
                            ui = cabinetUi,
                            onBack = { tab = EasyTab.SETTINGS },
                            onSignIn = { cabinet.beginSignIn()?.let(::openCustomTab) },
                            onOpenShpunApp = { openUrl(getString(R.string.easy_cabinet_url)) },
                            onTopUp = { openUrl(getString(R.string.easy_cabinet_url).trimEnd('/') + "/payments") },
                            onRetry = cabinet::refresh,
                            onOpenNews = cabinet::openNews,
                            onRename = cabinet::rename,
                            onDevices = cabinet::toggleDevices,
                            onPrefs = cabinet::setPrefs,
                            onSignOut = cabinet::signOut,
                            // #39 pilot: only where this build talks to the device API.
                            onAddToPhone = if (online.shpyn.easy.EasyDevice.endpoints(this@EasyMainActivity).isNotEmpty()) cabinet::addToPhone else null,
                        )
                    }
                }
                }
            }
        }
    }

    internal fun pollCode() = vm.syncDevice()

    override fun onResume() {
        super.onResume()
        vm.reloadSlots()
        vm.onResumed()
        cabinet.onResumed()
    }

    private fun requestVpnAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (!SettingsManager.isVpnMode()) {
            vm.startPrepared()
            return
        }
        val intent = VpnService.prepare(this)
        if (intent == null) vm.startPrepared() else vpnPermission.launch(intent)
    }

    /** Share sheet with the code only (no links, no tokens): the user sends it to a relative or support. */
    private fun sendCode(shown: String) {
        val text = getString(R.string.easy_code_share_text, shown)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    /** "Обновить" on the code card: re-read the device state and bring back the empty slots. */
    private fun restoreByCode() {
        val empty = online.shpyn.easy.core.slots.SlotId.entries.filter { online.shpyn.easy.EasyStore.slotItem(it) == null }.toSet()
        vm.syncDevice(empty, userAction = true)
    }

    private fun openHelp() {
        val url = EasyStore.supportLink(vm.state.value.displaySlot) ?: getString(R.string.easy_support_url).takeIf { it.isNotBlank() }
        if (url == null) {
            vm.showMessage(R.string.easy_help_fallback)
            return
        }
        openUrl(url)
    }

    /**
     * The system browser as a Custom Tab (the bare Custom Tabs protocol, no WebView and no extra library): the
     * cabinet keeps its own cookies, the app never sees them. Falls back to a plain browser.
     */
    private fun openCustomTab(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).apply {
            // A separately installed cabinet WebAPK may otherwise claim this link.
            setPackage("com.android.chrome")
            putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
            putExtra("android.support.customtabs.extra.SHARE_STATE", 2) // no share button for the consent page
        }
        runCatching { startActivity(intent) }.onFailure { openUrl(url) }
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { vm.showMessage(R.string.easy_help_fallback) }
    }
}
