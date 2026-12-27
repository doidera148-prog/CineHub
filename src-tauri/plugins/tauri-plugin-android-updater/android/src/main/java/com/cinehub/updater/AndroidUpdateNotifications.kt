package com.cinehub.updater

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

internal object AndroidUpdateNotifications {
    const val PREFS = "cinehub_update_notifications"
    const val CHANNEL_ID = "cinehub_updates"
    const val UNIQUE_WORK = "cinehub_periodic_update_check"
    private const val INITIAL_WORK = "cinehub_initial_update_check"
    private const val CHANNEL_KEY = "channel"
    private const val LAST_NOTIFIED_PREFIX = "last_notified_version:"
    private const val CHECK_INTERVAL_HOURS = 24L
    internal const val MAX_RELEASE_JSON_BYTES = 2 * 1024 * 1024

    fun schedule(context: Context, channel: String) {
        val normalized = if (channel == "beta") "beta" else "stable"
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(CHANNEL_KEY, normalized).apply()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val periodic = PeriodicWorkRequestBuilder<AndroidUpdateNotificationWorker>(
            CHECK_INTERVAL_HOURS,
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .setInputData(workDataOf(CHANNEL_KEY to normalized))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic
        )
        val workManager = WorkManager.getInstance(context)
        val previousChannel = if (normalized == "beta") "stable" else "beta"
        workManager.cancelUniqueWork("$INITIAL_WORK:$previousChannel")
        val initial = OneTimeWorkRequestBuilder<AndroidUpdateNotificationWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(CHANNEL_KEY to normalized))
            .build()
        workManager.enqueueUniqueWork(
            "$INITIAL_WORK:$normalized",
            ExistingWorkPolicy.KEEP,
            initial
        )
    }

    fun hasPermission(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    internal fun notificationKey(channel: String) = "$LAST_NOTIFIED_PREFIX$channel"
}

internal class AndroidUpdateNotificationWorker(
    context: Context,
    parameters: WorkerParameters
) : Worker(context, parameters) {
    override fun doWork(): Result {
        val channel = inputData.getString("channel")
            ?: applicationContext.getSharedPreferences(
                AndroidUpdateNotifications.PREFS,
                Context.MODE_PRIVATE
            )
                .getString("channel", "stable")
            ?: "stable"
        if (channel != "stable" && channel != "beta") return Result.failure()
        return try {
            val currentVersion = currentVersionCode()
            val release = fetchRelease(channel) ?: return Result.success()
            val versionCode = AndroidUpdatePolicy.versionCodeFromTag(release.first)
                ?: return Result.success()
            if (!hasCompatibleApk(release.second)) return Result.success()

            val preferences = applicationContext.getSharedPreferences(
                AndroidUpdateNotifications.PREFS,
                Context.MODE_PRIVATE
            )
            val key = AndroidUpdateNotifications.notificationKey(channel)
            if (!AndroidUpdatePolicy.shouldNotifyUpdate(
                    currentVersion,
                    versionCode,
                    preferences.getLong(key, 0L)
                )
            ) {
                return Result.success()
            }
            if (!AndroidUpdateNotifications.hasPermission(applicationContext)) {
                return Result.success()
            }

            showNotification(
                channel,
                release.first,
                release.second.optString("name", "Nova versão"),
                versionCode
            )
            preferences.edit().putLong(key, versionCode).apply()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun currentVersionCode(): Long {
        val info = applicationContext.packageManager.getPackageInfo(
            applicationContext.packageName,
            0
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    private fun fetchRelease(channel: String): Pair<String, JSONObject>? {
        val endpoint = if (channel == "stable") {
            "https://api.github.com/repos/doidera148-prog/CineHub/releases/latest"
        } else {
            "https://api.github.com/repos/doidera148-prog/CineHub/releases?per_page=100"
        }
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 45_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "CineHub-Android-Updater")
        }
        try {
            val body = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > AndroidUpdateNotifications.MAX_RELEASE_JSON_BYTES) {
                        throw IOException("Release metadata exceeds the size limit.")
                    }
                    output.write(buffer, 0, count)
                }
                output.toString(Charsets.UTF_8.name())
            }
            if (channel == "stable") {
                val json = JSONObject(body)
                val tag = json.optString("tag_name")
                return if (AndroidUpdatePolicy.isTagForChannel(tag, channel)) tag to json else null
            }
            val releases = JSONArray(body)
            var selected: JSONObject? = null
            var selectedCode = -1L
            for (index in 0 until releases.length()) {
                val candidate = releases.optJSONObject(index) ?: continue
                if (!candidate.optBoolean("prerelease", false)) continue
                val tag = candidate.optString("tag_name")
                if (!AndroidUpdatePolicy.isTagForChannel(tag, channel)) continue
                val code = AndroidUpdatePolicy.versionCodeFromTag(tag) ?: continue
                if (code > selectedCode) {
                    selected = candidate
                    selectedCode = code
                }
            }
            val result = selected ?: return null
            return result.optString("tag_name") to result
        } finally {
            connection.disconnect()
        }
    }

    private fun hasCompatibleApk(release: JSONObject): Boolean {
        val expected = AndroidUpdatePolicy.apkNameForSupportedAbis(
            Build.SUPPORTED_ABIS.toList()
        ) ?: return false
        val assets = release.optJSONArray("assets") ?: return false
        for (index in 0 until assets.length()) {
            if (assets.optJSONObject(index)?.optString("name") == expected) return true
        }
        return false
    }

    private fun showNotification(
        channel: String,
        tag: String,
        releaseName: String,
        versionCode: Long
    ) {
        val manager = applicationContext.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    AndroidUpdateNotifications.CHANNEL_ID,
                    "Atualizações do CineHub",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
                    .apply {
                        description = "Avisos quando uma nova versão do CineHub estiver disponível."
                    }
            )
        }
        val launchIntent = applicationContext.packageManager
            .getLaunchIntentForPackage(applicationContext.packageName)
            ?: return
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            4102,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val channelLabel = if (channel == "beta") "Beta" else "Estável"
        val notification = NotificationCompat.Builder(
            applicationContext,
            AndroidUpdateNotifications.CHANNEL_ID
        )
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Nova versão do CineHub")
            .setContentText("$releaseName · $channelLabel")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "A versão $tag está disponível. Abra o CineHub e acesse Configurações → " +
                        "Atualizações para revisar e instalar."
                )
            )
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        NotificationManagerCompat.from(applicationContext).notify(
            (if (channel == "beta") 4200 else 4100) + (versionCode % 100).toInt(),
            notification
        )
    }
}
