package online.shpyn.easy.ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.v2ray.ang.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Looks for a new app version while Shpun Easy is closed and, once per version, shows a notification.
 * A tap opens the app, where the usual update dialog offers the install. Nothing is downloaded here.
 */
class EasyUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val origin = updateOrigin(applicationContext) ?: return@withContext Result.success()
        val release = runCatching { UpdateClient(applicationContext, origin).peek() }.getOrNull()
            ?: return@withContext Result.success() // no release, or no network: the next run tries again
        val seen = applicationContext.getSharedPreferences(PREFS, 0)
        if (seen.getLong(KEY_NOTIFIED, 0) >= release.version) return@withContext Result.success()
        if (notify(applicationContext, release.name)) seen.edit().putLong(KEY_NOTIFIED, release.version).apply()
        Result.success()
    }

    companion object {
        const val EXTRA_CHECK = "online.shpyn.easy.CHECK_UPDATE"
        private const val WORK = "shpun-easy-app-update"
        private const val CHANNEL = "shpun_easy_updates"
        private const val NOTIFICATION_ID = 4107
        // Written only by this worker's process; the app's own updater state stays in "easy-updates".
        private const val PREFS = "easy-update-notice"
        private const val KEY_NOTIFIED = "notified_version"

        fun updateOrigin(context: Context): String? {
            val origin = context.getString(R.string.easy_update_origin)
            val keys = context.resources.getStringArray(R.array.easy_update_keys)
            return origin.takeIf { it.startsWith("https://") && keys.isNotEmpty() }
        }

        /** About twice a day (first run 10–12 h after the app is opened) on any network; kept across restarts by WorkManager. A build without update keys schedules nothing. */
        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            if (updateOrigin(context) == null) {
                wm.cancelUniqueWork(WORK)
                return
            }
            val request = PeriodicWorkRequestBuilder<EasyUpdateWorker>(12, TimeUnit.HOURS, 2, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        private fun notify(context: Context, version: String): Boolean {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return false // the dialog still appears when the app is opened
            if (Build.VERSION.SDK_INT >= 26) {
                context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                    NotificationChannel(CHANNEL, context.getString(R.string.easy_update_channel), NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
            val open = PendingIntent.getActivity(
                context, NOTIFICATION_ID,
                Intent(context, EasyMainActivity::class.java).putExtra(EXTRA_CHECK, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_name)
                .setContentTitle(context.getString(R.string.easy_update_available, version))
                .setContentText(context.getString(R.string.easy_update_notice))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build()
            return runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n); true }.getOrDefault(false)
        }
    }
}
