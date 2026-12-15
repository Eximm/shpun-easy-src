package com.v2ray.ang.handler

import android.content.pm.PackageManager
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import okhttp3.Headers

// SHPUN-PATCH: hook that lets a distribution reject a subscription response before it replaces stored
// profiles (Shpun Easy #8: panel service profiles such as HWIDNotSupported arrive as HTTP 200 with
// placeholder servers). The implementation is named by <meta-data android:name="$META_KEY"> in the
// manifest, so it is found in every process that updates subscriptions (UI, ":bg", ":tasks").
// Playstore/fdroid declare none, so upstream behaviour is unchanged.
object SubscriptionResponseGate {
    const val META_KEY = "com.v2ray.ang.SUBSCRIPTION_RESPONSE_GATE"

    interface Gate {
        /** Returns a non-secret rejection code, or null to accept. Called before the body is parsed. */
        fun check(subId: String, headers: Headers?, body: String): String?

        /** Called after the response was accepted and stored. */
        fun onAccepted(subId: String, headers: Headers?) {}

        /**
         * Backup address for [subId], tried once with the same request settings when the primary failed
         * temporarily (network, timeout, 408/429/5xx, empty or unparsable body). Never on a rejection.
         */
        fun fallbackUrl(subId: String): String? = null

        /**
         * SHPUN-PATCH (#25): subscriptions whose scheduled update the distribution runs itself. They are scheduled
         * without a network-type constraint (JobScheduler never saw CONNECTIVITY satisfied while the app's own VPN
         * was up) and [runScheduled] checks the network, updates and reports the outcome inside the worker.
         */
        fun manages(subId: String): Boolean = false

        /** Blocking; runs in the worker. [attempt] counts retries of the current period from 0. */
        fun runScheduled(subId: String, attempt: Int): ScheduledRun = ScheduledRun.DONE

        /**
         * SHPUN-PATCH (#25): called by the running VPN service. Android may hold a ready periodic job for a long
         * time; the distribution updates its overdue subscriptions here (it must exclude duplicates with the
         * worker itself). Returns ms until the next call; 0 = no watch.
         */
        fun watchOverdue(): Long = 0L
    }

    /** DONE: success or a final refusal, wait for the next period. RETRY: temporary failure, bounded retry. */
    enum class ScheduledRun { DONE, RETRY }

    /** Declared but not loadable: fail closed, nothing is accepted. */
    private object Unavailable : Gate {
        override fun check(subId: String, headers: Headers?, body: String) = "gate_unavailable"
    }

    @Volatile
    private var resolved: Gate? = null

    @Volatile
    private var none = false

    val gate: Gate?
        get() {
            resolved?.let { return it }
            if (none) return null
            return synchronized(this) { resolved ?: if (none) null else resolve() }
        }

    private fun resolve(): Gate? {
        val name = runCatching {
            val ctx = AngApplication.application
            ctx.packageManager.getApplicationInfo(ctx.packageName, PackageManager.GET_META_DATA).metaData?.getString(META_KEY)
        }.getOrNull()
        if (name.isNullOrBlank()) {
            none = true
            return null
        }
        val gate = runCatching { Class.forName(name).getField("INSTANCE").get(null) as Gate }
            .onFailure { LogUtil.e(AppConfig.TAG, "Subscription response gate cannot be loaded", it) }
            .getOrNull() ?: Unavailable
        resolved = gate
        return gate
    }
}
