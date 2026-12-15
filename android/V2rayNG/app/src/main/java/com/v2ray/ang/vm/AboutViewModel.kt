package com.v2ray.ang.vm

import android.app.Application
import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.ui.mobile.compose.Brand
import com.v2ray.ang.util.Utils

class AboutViewModel(application: Application) : BaseViewModel(application) {

    val versionText: String by lazy {
        val libVersion = CoreNativeManager.getLibVersion()
        "v${BuildConfig.VERSION_NAME} ($libVersion)"
    }

    val appIdText: String = BuildConfig.APPLICATION_ID

    // SHPUN-PATCH: links follow Brand.spec when a distribution declares one (null = entry hidden).
    private val brand = Brand.spec
    val hasIssues = brand == null || brand.feedbackUrl != null
    val hasTelegram = brand == null || brand.telegramUrl != null
    val hasPrivacyPolicy = brand == null || brand.privacyPolicyUrl != null
    val upstreamNotice: String? = brand?.upstreamNotice

    fun openSourceCodeUrl(context: Context) {
        Utils.openUri(context, brand?.sourceCodeUrl ?: AppConfig.APP_URL)
    }

    fun openIssuesUrl(context: Context) {
        Utils.openUri(context, brand?.feedbackUrl ?: AppConfig.APP_ISSUES_URL)
    }

    fun openTelegramChannelUrl(context: Context) {
        Utils.openUri(context, brand?.telegramUrl ?: AppConfig.TG_CHANNEL_URL)
    }

    fun openPrivacyPolicyUrl(context: Context) {
        Utils.openUri(context, brand?.privacyPolicyUrl ?: AppConfig.APP_PRIVACY_POLICY)
    }
}
