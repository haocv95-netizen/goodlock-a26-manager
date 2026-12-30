package com.a26.goodlockmanager.installer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.app.NotificationCompat
import com.a26.goodlockmanager.data.DownloadStateRepository
import com.a26.goodlockmanager.data.ProfilePrefs
import com.a26.goodlockmanager.model.DownloadState
import java.io.File

class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appId = intent.getStringExtra(AndroidPackageInstaller.EXTRA_APP_ID) ?: return
        val appName = intent.getStringExtra(AndroidPackageInstaller.EXTRA_APP_NAME) ?: appId
        val apkPath = intent.getStringExtra(AndroidPackageInstaller.EXTRA_APK_PATH)

        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val statusMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }

                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(confirmIntent)
                    } catch (_: Exception) {
                        // On Android 10+ background restrictions, show tap-to-install notification
                        showTapToInstallNotification(context, appId, appName, confirmIntent)
                    }
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                if (!ProfilePrefs.isKeepApk(context) && !apkPath.isNullOrBlank()) {
                    try {
                        File(apkPath).delete()
                    } catch (_: Exception) {
                    }
                }
                DownloadStateRepository.updateStatus(
                    appId = appId,
                    state = DownloadState.IDLE,
                    progress = 0,
                    localApkPath = if (ProfilePrefs.isKeepApk(context)) apkPath else null
                )
                DownloadStateRepository.emitEvent(appId, true, "Đã cài đặt thành công: $appName")
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                DownloadStateRepository.updateStatus(
                    appId = appId,
                    state = DownloadState.DOWNLOADED,
                    progress = 100,
                    localApkPath = apkPath
                )
                DownloadStateRepository.emitEvent(appId, false, "Đã hủy cài đặt $appName")
            }

            else -> {
                DownloadStateRepository.updateStatus(
                    appId = appId,
                    state = DownloadState.DOWNLOADED,
                    progress = 100,
                    localApkPath = apkPath
                )
                val detail = statusMsg ?: "Mã lỗi $status"
                DownloadStateRepository.emitEvent(appId, false, "Cài đặt $appName thất bại: $detail")
            }
        }
    }

    private fun showTapToInstallNotification(
        context: Context,
        appId: String,
        appName: String,
        confirmIntent: Intent
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "goodlock_install_prompt"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Xác nhận cài đặt module",
                NotificationManager.IMPORTANCE_HIGH
            )
            manager.createNotificationChannel(channel)
        }

        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            appId.hashCode() + 1000,
            confirmIntent,
            flags
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Cài đặt $appName")
            .setContentText("Nhấn để mở trình cài đặt Android")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify(appId.hashCode() + 2000, notification)
    }
}
