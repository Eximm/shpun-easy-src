package com.v2ray.ang.util

/**
 * SHPUN-PATCH: #62 which apps the VPN interface takes: upstream per-app proxy settings plus the apps a
 * distribution (Shpun Easy) sends straight to the network. The upstream list is never inverted or rewritten;
 * the direct apps only add exclusions on top of it.
 */
object PerAppPlan {
    /** Exactly one of the two sets is used by [android.net.VpnService.Builder]; the other is empty. */
    data class Plan(val allowed: Set<String>, val disallowed: Set<String>) {
        val conflict get() = allowed.isEmpty() && disallowed.isEmpty()
    }

    fun plan(self: String, perAppOn: Boolean, bypassMode: Boolean, selected: Set<String>, direct: Set<String>): Plan {
        val extra = direct - self
        // Upstream per-app off (or no app picked): everything goes into the VPN except ourselves and direct apps.
        if (!perAppOn || selected.isEmpty()) return Plan(emptySet(), setOf(self) + extra)
        // Upstream bypass mode: its list and the direct apps are both left out.
        if (bypassMode) return Plan(emptySet(), selected + self + extra)
        // Upstream proxy mode: only the picked apps go into the VPN; a direct app is taken out of that list.
        val allowed = selected - self - extra
        // Empty on both sides means a conflict. Never silently switch from allow to bypass.
        return Plan(allowed, emptySet())
    }
}
