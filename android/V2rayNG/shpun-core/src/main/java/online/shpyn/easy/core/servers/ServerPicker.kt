package online.shpyn.easy.core.servers

import online.shpyn.easy.core.subscription.SubscriptionResponseValidator

/**
 * One server of a slot as the picker sees it.
 * [delayMs]: last real-ping result, 0 = not tested, negative = no answer (upstream convention).
 * [custom]: a full Xray JSON profile; it has no single host and may carry its own balancer.
 */
data class ServerEntry(val id: String, val host: String?, val custom: Boolean, val delayMs: Long)

/**
 * Server choice of the Easy main screen (A-018): "Автовыбор" or a server chosen by hand.
 * Remnawave service entries (0.0.0.0, ::) are never offered and never chosen.
 */
object ServerPicker {

    fun usable(servers: List<ServerEntry>): List<ServerEntry> =
        servers.filter { it.custom || !SubscriptionResponseValidator.isPlaceholderHost(it.host) }

    /**
     * [manualId] = server chosen by hand, null = automatic. A manual choice that no longer exists
     * (subscription changed) falls back to automatic.
     *
     * Automatic, when the subscription carries full Xray JSON profiles: the first one in panel order.
     * Routing and balancing come from the server (CLAUDE.md); the panel puts its own automatic profile
     * first, while other profiles may serve a narrow purpose (one site, one country) and must not win on
     * ping alone. A "has balancers" test does not work: on the test stand most country profiles carry
     * their own balancer too.
     * Automatic for plain server lists: the fastest answered server, or the first in subscription order
     * while nothing has been measured.
     */
    fun choose(servers: List<ServerEntry>, manualId: String?): String? {
        val list = usable(servers)
        if (manualId != null) list.firstOrNull { it.id == manualId }?.let { return it.id }
        if (list.any { it.custom }) return list.first().id
        return list.filter { it.delayMs > 0 }.minByOrNull { it.delayMs }?.id ?: list.firstOrNull()?.id
    }

}
