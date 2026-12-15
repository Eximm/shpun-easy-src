package com.v2ray.ang.ui.mobile.compose

import android.content.pm.PackageManager
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil

// SHPUN-PATCH: lets a distribution rebrand the upstream (advanced) screens without forking them:
// colours, drawer entries that make no sense outside v2rayNG (promotion, v2rayNG update check)
// and the About links. Named by <meta-data android:name="$META_KEY"> like SubscriptionResponseGate;
// playstore/fdroid declare none, so upstream look and behaviour are unchanged.
object Brand {
    const val META_KEY = "com.v2ray.ang.BRAND"

    interface Spec {
        /** Always used (no light theme, no dynamic colour) when non-null. */
        val colorScheme: ColorScheme?
        val accent: Color?
        val pingGood: Color?
        val pingBad: Color?

        /** Names of `MainDestination` entries to hide. */
        val hiddenDrawerItems: Set<String>

        /** Null hides the About entry. The source code entry must stay: GPL-3.0 source offer. */
        val sourceCodeUrl: String
        val feedbackUrl: String?
        val telegramUrl: String?
        val privacyPolicyUrl: String?

        /** Attribution shown in About (upstream copyright notice is kept). */
        val upstreamNotice: String?
    }

    val spec: Spec? by lazy {
        val name = runCatching {
            val ctx = AngApplication.application
            ctx.packageManager.getApplicationInfo(ctx.packageName, PackageManager.GET_META_DATA).metaData?.getString(META_KEY)
        }.getOrNull()
        if (name.isNullOrBlank()) null
        else runCatching { Class.forName(name).getField("INSTANCE").get(null) as Spec }
            .onFailure { LogUtil.e(AppConfig.TAG, "Brand cannot be loaded", it) }
            .getOrNull()
    }
}
