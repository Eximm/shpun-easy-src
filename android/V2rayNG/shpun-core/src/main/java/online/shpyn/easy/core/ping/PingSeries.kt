package online.shpyn.easy.core.ping

/**
 * One "Проверить пинг" press (#57): which servers still wait, which answered, which were never measured.
 *
 * Two passes run side by side in the test service: a quick TCP connect for plain links and the real check
 * through the proxy for every server. The real check is the verdict; a TCP number only fills the row until
 * the real one arrives, and a TCP miss says nothing (a full Xray profile has no single address to dial).
 *
 * Messages carry the request id of their pass. Anything from an older press, or a pass already closed,
 * changes nothing. When the real pass ends (finished, cancelled, or the watchdog gave up because the test
 * process died), every server still waiting is "not measured" — never shown as "no answer".
 */
class PingSeries(
    val generation: Int,
    ids: List<String>,
    quickIds: List<String>,
    val startedAtMs: Long,
) {
    val tcpRequest = "$TCP#$generation"
    val realRequest = "$REAL#$generation"

    private val pending = ids.toMutableSet()
    private val realDone = mutableSetOf<String>()
    private val results = linkedMapOf<String, Long>()
    private var tcpOpen = quickIds.isNotEmpty()
    private var realOpen = ids.isNotEmpty()

    var firstResultAtMs: Long? = null
        private set
    var endedAtMs: Long? = null
        private set
    var unmeasured: Set<String> = emptySet()
        private set

    val waiting: Set<String> get() = pending.toSet()
    val finished: Boolean get() = !realOpen
    val values: Map<String, Long> get() = results.toMap()

    fun owns(request: String?): Boolean = request == tcpRequest || request == realRequest

    /** A result of one server. Returns the delay to show now, or null when the row stays as it is. */
    fun onResult(request: String?, guid: String, delayMs: Long, nowMs: Long): Long? {
        when (request) {
            realRequest -> {
                if (!realOpen || guid in realDone) return null
                realDone += guid
            }
            tcpRequest -> {
                // A TCP miss is not a verdict; a TCP number never replaces the real one.
                if (!tcpOpen || delayMs <= 0 || guid in realDone || guid !in pending) return null
            }
            else -> return null
        }
        pending -= guid
        results[guid] = delayMs
        if (firstResultAtMs == null) firstResultAtMs = nowMs
        return delayMs
    }

    /** The pass of [request] ended. True when the whole series is over (the real pass ended). */
    fun onPassEnd(request: String?, nowMs: Long): Boolean {
        when (request) {
            tcpRequest -> tcpOpen = false
            realRequest -> if (realOpen) end(nowMs) else return false
            else -> return false
        }
        return !realOpen
    }

    /** The watchdog: no end message came (the test process may have died). */
    fun abandon(nowMs: Long) {
        tcpOpen = false
        if (realOpen) end(nowMs)
    }

    private fun end(nowMs: Long) {
        realOpen = false
        tcpOpen = false
        endedAtMs = nowMs
        // A server answered by TCP only still counts as measured: it showed a number and the real check of it
        // did not come back with a verdict. Only rows that show nothing at all are "not measured".
        unmeasured = pending.toSet()
        pending.clear()
    }

    companion object {
        const val TCP = "shpun-easy-ping-tcp"
        const val REAL = "shpun-easy-ping"

        /** Core probe timeout (12 s, AndroidLibXrayLite) plus start and teardown; full profiles run one by one. */
        const val PER_SERVER_LIMIT_MS = 16_000L
        const val BASE_LIMIT_MS = 10_000L
        const val MAX_LIMIT_MS = 180_000L

        fun limitMs(servers: Int): Long = (BASE_LIMIT_MS + PER_SERVER_LIMIT_MS * servers).coerceAtMost(MAX_LIMIT_MS)

        /** Order of the real pass: the server in use (or chosen) is requested first. Best effort: the workers start
         *  together, so the core guard usually, not always, takes it first. */
        fun order(ids: List<String>, first: List<String?>): List<String> {
            val head = first.filterNotNull().distinct().filter { it in ids }
            return head + ids.filter { it !in head }
        }
    }
}
