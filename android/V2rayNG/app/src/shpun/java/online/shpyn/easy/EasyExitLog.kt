package online.shpyn.easy

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil
import online.shpyn.easy.core.diag.ExitRecord

/**
 * #57: reads from Android why processes of the app ended since the last look and keeps the abnormal ones
 * (crash, native crash, ANR, killed by the system) as short records: time, process, reason code, exception
 * class name. Nothing from the crash text beyond the class name is kept, so no address, token, config or HWID
 * can end up here. Logged once to logcat and shown as one line in Settings for the owner to pass on.
 * Android 11+ only; on older phones nothing is recorded.
 */
object EasyExitLog {

    /** Reads new ends and returns the kept records, newest first. Call off the main thread. */
    fun collect(context: Context): List<ExitRecord> {
        val kept = EasyStore.exitRecords.mapNotNull(ExitRecord::decode)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return kept
        val fresh = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.getHistoricalProcessExitReasons(context.packageName, 0, 16).map { info ->
                ExitRecord(
                    timeMs = info.timestamp,
                    process = ExitRecord.processOf(info.processName, context.packageName),
                    reason = info.reason,
                    exception = ExitRecord.exceptionOf(info.description),
                )
            }
        }.onFailure { LogUtil.e(AppConfig.TAG, "Shpun: exit reasons unavailable", it) }.getOrNull()
            ?.let { ExitRecord.attachFatal(it, MmkvManager.decodeSettingsString(AppConfig.PREF_LAST_FATAL), context.packageName) }
            ?: return kept
        val seen = EasyStore.exitSeenUpTo
        val (records, mark) = ExitRecord.merge(kept, fresh, seen)
        records.filter { it.timeMs > seen && it !in kept }.forEach {
            LogUtil.w(AppConfig.TAG, "Shpun: process ended abnormally: ${it.process.key} ${it.reasonName} ${it.exception ?: "-"} at ${it.timeMs}")
        }
        EasyStore.exitSeenUpTo = mark
        EasyStore.exitRecords = records.map { it.encode() }
        return records
    }
}
