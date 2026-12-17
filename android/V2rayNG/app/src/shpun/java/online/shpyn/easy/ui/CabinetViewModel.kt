package online.shpyn.easy.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import online.shpyn.easy.EasyAccount
import online.shpyn.easy.core.account.Balance
import online.shpyn.easy.core.account.CabinetState
import online.shpyn.easy.core.account.DeviceList
import online.shpyn.easy.core.account.DisplayName
import online.shpyn.easy.core.account.FlexSubscription
import online.shpyn.easy.core.account.Forecast
import online.shpyn.easy.core.account.NewsPage
import online.shpyn.easy.core.account.NotificationPrefs

/** Devices of one subscription, loaded only when the owner opens them (#36). */
sealed class DevicesView {
    data object Loading : DevicesView()
    data class Loaded(val list: DeviceList) : DevicesView()
    data object Unavailable : DevicesView()
}

/** #45: where the sign-in is. BROWSER: the consent page is open; CHECKING: the callback is being redeemed. */
enum class SignInStep { IDLE, BROWSER, CHECKING }

/** #45 balance: HIDDEN until the server offers it (404), never a made-up zero. */
sealed class BalanceView {
    data object Hidden : BalanceView()
    data class Loaded(val balance: Balance) : BalanceView()
    data object Unavailable : BalanceView()
}

/**
 * #33/#36 owner cabinet. All owner data lives only here, in memory: sign-out, a revoked or expired session
 * and any 401 drop it at once. Nothing here touches the VPN or the subscriptions on the phone.
 */
data class CabinetUi(
    val enabled: Boolean = false,
    val state: CabinetState = CabinetState.SignedOut,
    val subscriptions: List<FlexSubscription>? = null,
    val subscriptionsError: Boolean = false,
    val devices: Map<Long, DevicesView> = emptyMap(),
    val prefs: NotificationPrefs? = null,
    val busy: Boolean = false,
    val signIn: SignInStep = SignInStep.IDLE,
    val balance: BalanceView = BalanceView.Hidden,
    val messageRes: Int? = null,
    val messageKind: NoticeKind = NoticeKind.SUCCESS,
)

class CabinetViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(CabinetUi(enabled = EasyAccount.origin(app) != null))
    val ui: StateFlow<CabinetUi> = _ui
    private val opened = HashSet<String>()

    private fun signedOutUi(state: CabinetState, message: Int? = null, kind: NoticeKind = NoticeKind.SUCCESS) =
        CabinetUi(enabled = _ui.value.enabled, state = state, messageRes = message, messageKind = kind)

    /** The page to open in the browser, or null when this build has no sign-in. */
    fun beginSignIn(): String? = EasyAccount.begin(getApplication())?.also {
        _ui.update { u -> u.copy(signIn = SignInStep.BROWSER, messageRes = null) }
    }

    /**
     * The app is in front again. Still BROWSER means no callback came: the owner closed the page or pressed
     * "Back". The started sign-in is dropped and the one button is shown again with a short reason.
     */
    fun onResumed() {
        if (_ui.value.signIn != SignInStep.BROWSER) return
        EasyAccount.cancelPending()
        _ui.update { it.copy(signIn = SignInStep.IDLE, messageRes = R.string.easy_cabinet_not_finished, messageKind = NoticeKind.INFO) }
    }

    fun completeSignIn(uri: String) {
        _ui.update { it.copy(busy = true, signIn = SignInStep.CHECKING, messageRes = null) }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { EasyAccount.complete(getApplication(), uri) }
            when (outcome) {
                EasyAccount.Outcome.SIGNED_IN -> { _ui.update { it.copy(busy = false, signIn = SignInStep.IDLE) }; refresh() }
                EasyAccount.Outcome.DENIED -> _ui.value = signedOutUi(CabinetState.SignedOut, R.string.easy_cabinet_denied, NoticeKind.INFO)
                EasyAccount.Outcome.IGNORED -> _ui.update { it.copy(busy = false, signIn = SignInStep.IDLE) } // a stale or foreign callback: nothing happens
                EasyAccount.Outcome.EXPIRED_CODE -> _ui.value = signedOutUi(CabinetState.SignedOut, R.string.easy_cabinet_code_expired, NoticeKind.WARNING)
                EasyAccount.Outcome.RATE_LIMITED -> _ui.value = signedOutUi(CabinetState.SignedOut, R.string.easy_cabinet_rate_limited, NoticeKind.WARNING)
                EasyAccount.Outcome.UNAVAILABLE -> _ui.value = signedOutUi(CabinetState.SignedOut, R.string.easy_cabinet_signin_failed, NoticeKind.ERROR)
            }
        }
    }

    /** Opening the screen: reads forecast, news, subscriptions and settings at once. */
    fun refresh() {
        if (!EasyAccount.signedIn()) {
            if (_ui.value.state !is CabinetState.SignedOut && _ui.value.state != CabinetState.SessionEnded) _ui.value = signedOutUi(CabinetState.SignedOut)
            return
        }
        viewModelScope.launch {
            val before = _ui.value.state
            _ui.update { it.copy(state = if (before is CabinetState.Ready) before else CabinetState.Loading, busy = true, messageRes = null) }
            val app = getApplication<Application>()
            val all = withContext(Dispatchers.IO) {
                listOf("/forecast", "/news", "/subscriptions", "/notifications", "/balance")
                    .map { path -> async { EasyAccount.call(app, "GET", path) } }.map { it.await() }
            }
            val (f, n, s, p) = all
            val b = all[4]
            if (all.any { it.code == 401 }) return@launch ended()
            val balance = when (b.code) {
                404 -> BalanceView.Hidden // not offered by this server yet
                200 -> Balance.parse(b.body)?.let { BalanceView.Loaded(it) } ?: BalanceView.Unavailable
                else -> BalanceView.Unavailable
            }
            val news = if (n.code == 200) NewsPage.parse(n.body) else null
            // A failed forecast alone must not hide news and balance (#45): the forecast card says "unknown".
            val forecast = if (f.code == 200) Forecast.parse(f.body) else Forecast.Unknown
            val state = if (news != null && f.code != 401) CabinetState.Ready(forecast, news.items, news.next)
                else CabinetState.afterResponse(n.code ?: 503, before) ?: CabinetState.Unavailable(before as? CabinetState.Ready)
            val subs = if (s.code == 200) FlexSubscription.parseList(s.body) else null
            _ui.update {
                it.copy(state = state, busy = false, balance = balance, subscriptions = subs ?: it.subscriptions, subscriptionsError = subs == null,
                    prefs = (if (p.code == 200) NotificationPrefs.parse(p.body) else null) ?: it.prefs)
            }
            (state as? CabinetState.Ready)?.news?.let { markOpened(it.filter { i -> i.unread }.map { i -> i.id }) } // read ones are never reported again
        }
    }

    fun clearMessage() = _ui.update { it.copy(messageRes = null) }

    private fun ended() {
        importJob?.cancel()
        opened.clear()
        _ui.value = signedOutUi(CabinetState.SessionEnded)
    }

    /** The owner saw these news items on the screen: "opened" is reported once each, apart from delivery. */
    private fun markOpened(ids: List<String>) {
        val fresh = ids.filter { opened.add(it) }
        if (fresh.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            fresh.forEach { id ->
                val r = EasyAccount.call(getApplication(), "POST", "/news/${EasyAccount.segment(id)}/opened")
                if (r.code == null || r.code >= 500) opened.remove(id) // try again next time
            }
        }
    }

    fun toggleDevices(usi: Long) {
        if (_ui.value.devices.containsKey(usi)) { _ui.update { it.copy(devices = it.devices - usi) }; return }
        _ui.update { it.copy(devices = it.devices + (usi to DevicesView.Loading)) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { EasyAccount.call(getApplication(), "GET", "/subscriptions/$usi/devices") }
            if (r.code == 401) return@launch ended()
            val view = (if (r.code == 200) DeviceList.parse(r.body) else null)?.let { DevicesView.Loaded(it) } ?: DevicesView.Unavailable
            _ui.update { if (it.devices.containsKey(usi)) it.copy(devices = it.devices + (usi to view)) else it }
        }
    }

    /** Pencil (#36): empty resets to the plan name. 409: someone renamed it meanwhile, the new name is shown. */
    fun rename(sub: FlexSubscription, input: String) {
        val name = DisplayName.normalize(input).getOrElse { _ui.update { it.copy(messageRes = R.string.easy_name_too_long, messageKind = NoticeKind.WARNING) }; return }
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, messageRes = null) }
            val r = withContext(Dispatchers.IO) {
                EasyAccount.call(getApplication(), "PUT", "/subscriptions/${sub.usi}/name", mapOf("displayName" to name, "nameVersion" to sub.nameVersion))
            }
            when (r.code) {
                401 -> return@launch ended()
                200 -> FlexSubscription.parseName(r.body)?.let { (n, v) ->
                    _ui.update { u -> u.copy(busy = false, messageRes = R.string.easy_name_saved, messageKind = NoticeKind.SUCCESS,
                        subscriptions = u.subscriptions?.map { if (it.usi == sub.usi) it.copy(displayName = n, nameVersion = v) else it }) }
                } ?: _ui.update { it.copy(busy = false) }
                409 -> { _ui.update { it.copy(busy = false, messageRes = R.string.easy_name_conflict, messageKind = NoticeKind.WARNING) }; reloadSubscriptions() }
                400 -> _ui.update { it.copy(busy = false, messageRes = R.string.easy_name_invalid, messageKind = NoticeKind.WARNING) }
                else -> _ui.update { it.copy(busy = false, messageRes = R.string.easy_name_failed, messageKind = NoticeKind.ERROR) }
            }
        }
    }

    private fun reloadSubscriptions() {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { EasyAccount.call(getApplication(), "GET", "/subscriptions") }
            if (r.code == 401) return@launch ended()
            FlexSubscription.parseList(r.body.takeIf { r.code == 200 })?.let { list -> _ui.update { it.copy(subscriptions = list) } }
        }
    }

    fun setPrefs(prefs: NotificationPrefs) {
        val old = _ui.value.prefs
        _ui.update { it.copy(prefs = prefs) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                EasyAccount.call(getApplication(), "PUT", "/notifications", mapOf("categories" to mapOf("news" to prefs.news, "renewal" to prefs.renewal)))
            }
            when {
                r.code == 401 -> ended()
                r.code == 200 -> NotificationPrefs.parse(r.body)?.let { p -> _ui.update { it.copy(prefs = p) } }
                else -> _ui.update { it.copy(prefs = old, messageRes = R.string.easy_prefs_failed, messageKind = NoticeKind.ERROR) }
            }
        }
    }

    private var importJob: kotlinx.coroutines.Job? = null

    /**
     * #39: "Добавить на этот телефон" for the Flex the owner chose. Nothing is chosen for them; the connection
     * that works now stays as it is. Leaving the cabinet cancels it.
     */
    fun addToPhone(usi: Long) {
        if (importJob?.isActive == true) return
        importJob = viewModelScope.launch {
            _ui.update { it.copy(busy = true, messageRes = null) }
            // withContext throws on return once cancelled (sign-out): a late result is never shown.
            val outcome = withContext(Dispatchers.IO) { online.shpyn.easy.EasyImport.add(getApplication(), usi) { isActive } }
            if (outcome == online.shpyn.easy.EasyImport.Outcome.SESSION_ENDED) return@launch ended()
            val (res, kind) = when (outcome) {
                online.shpyn.easy.EasyImport.Outcome.ADDED -> R.string.easy_import_added to NoticeKind.SUCCESS
                online.shpyn.easy.EasyImport.Outcome.ADDED_ACTIVE -> R.string.easy_import_added_active to NoticeKind.SUCCESS
                online.shpyn.easy.EasyImport.Outcome.EXPIRED -> R.string.easy_import_expired to NoticeKind.WARNING
                online.shpyn.easy.EasyImport.Outcome.CHANGED -> R.string.easy_import_changed to NoticeKind.WARNING
                online.shpyn.easy.EasyImport.Outcome.REFUSED -> R.string.easy_import_refused to NoticeKind.ERROR
                else -> R.string.easy_import_unavailable to NoticeKind.ERROR
            }
            _ui.update { it.copy(busy = false, messageRes = res, messageKind = kind) }
        }
    }

    fun signOut() {
        importJob?.cancel() // a grant not yet redeemed is simply never used
        opened.clear()
        _ui.value = signedOutUi(CabinetState.SignedOut, R.string.easy_cabinet_signed_out_msg)
        viewModelScope.launch(Dispatchers.IO) { EasyAccount.signOut(getApplication()) }
    }
}
