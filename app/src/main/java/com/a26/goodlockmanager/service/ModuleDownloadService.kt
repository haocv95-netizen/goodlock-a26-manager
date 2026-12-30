package com.a26.goodlockmanager.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.a26.goodlockmanager.MainActivity
import com.a26.goodlockmanager.data.DownloadStateRepository
import com.a26.goodlockmanager.data.ProfilePrefs
import com.a26.goodlockmanager.data.SamsungServerClient
import com.a26.goodlockmanager.installer.AndroidPackageInstaller
import com.a26.goodlockmanager.model.DownloadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

class ModuleDownloadService : Service() {

    companion object {
        const val ACTION_DOWNLOAD_AND_INSTALL = "ACTION_DOWNLOAD_AND_INSTALL"
        const val ACTION_CANCEL = "ACTION_CANCEL"
        const val EXTRA_APP_ID = "extra_app_id"
        const val EXTRA_APP_NAME = "extra_app_name"
        const val EXTRA_VERSION_NAME = "extra_version_name"

        private const val CHANNEL_ID = "goodlock_a26_downloads"
        private const val CHANNEL_NAME = "Tải xuống module Good Lock"

        fun startDownload(context: Context, appId: String, appName: String, versionName: String) {
            val intent = Intent(context, ModuleDownloadService::class.java).apply {
                action = ACTION_DOWNLOAD_AND_INSTALL
                putExtra(EXTRA_APP_ID, appId)
                putExtra(EXTRA_APP_NAME, appName)
                putExtra(EXTRA_VERSION_NAME, versionName)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancelDownload(context: Context, appId: String) {
            val intent = Intent(context, ModuleDownloadService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_APP_ID, appId)
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private lateinit var notificationManager: NotificationManager

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_NOT_STICKY
        val appId = intent.getStringExtra(EXTRA_APP_ID) ?: return START_NOT_STICKY
        val appName = intent.getStringExtra(EXTRA_APP_NAME) ?: appId
        val versionName = intent.getStringExtra(EXTRA_VERSION_NAME) ?: ""

        when (action) {
            ACTION_DOWNLOAD_AND_INSTALL -> {
                if (!activeJobs.containsKey(appId)) {
                    val notifId = notifIdFor(appId)
                    val notification = buildNotification(appId, appName, 0, "Đang lấy liên kết từ máy chủ Samsung...")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                    } else {
                        startForeground(notifId, notification)
                    }
                    val job = serviceScope.launch {
                        runDownloadAndInstall(appId, appName, versionName)
                    }
                    activeJobs[appId] = job
                }
            }

            ACTION_CANCEL -> {
                activeJobs.remove(appId)?.cancel()
                DownloadStateRepository.updateStatus(appId, DownloadState.IDLE)
                notificationManager.cancel(notifIdFor(appId))
                stopIfNoActiveJobs()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun runDownloadAndInstall(appId: String, appName: String, versionName: String) {
        val notifId = notifIdFor(appId)
        val storageDir = ProfilePrefs.getApkStorageDir(this)
        val safeVer = versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val fileName = if (safeVer.isNotEmpty()) "${appId}_${safeVer}.apk" else "${appId}.apk"
        val tempFile = File(storageDir, "$fileName.part")
        val targetFile = File(storageDir, fileName)

        try {
            DownloadStateRepository.updateStatus(appId, DownloadState.DOWNLOADING, 0)
            val profile = ProfilePrefs.loadProfile(this)
            val stubInfo = SamsungServerClient.fetchStubDownloadInfo(appId, profile)

            val url = URL(stubInfo.downloadUri)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 25_000
                readTimeout = 25_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "SamsungApps/1.0")
            }

            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code khi tải APK")
                }

                val totalBytes = if (conn.contentLengthLong > 0) conn.contentLengthLong else stubInfo.contentSize
                var downloaded = 0L
                var lastProgress = -1

                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (currentCoroutineContext().isActive) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val progress = if (totalBytes > 0) {
                                ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            if (progress != lastProgress) {
                                lastProgress = progress
                                DownloadStateRepository.updateStatus(
                                    appId = appId,
                                    state = DownloadState.DOWNLOADING,
                                    progress = progress,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes
                                )
                                notificationManager.notify(
                                    notifId,
                                    buildNotification(appId, appName, progress, "Đang tải xuống $progress%")
                                )
                            }
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            DownloadStateRepository.updateStatus(
                appId = appId,
                state = DownloadState.DOWNLOADED,
                progress = 100,
                downloadedBytes = targetFile.length(),
                totalBytes = targetFile.length(),
                localApkPath = targetFile.absolutePath
            )

            notificationManager.cancel(notifId)
            AndroidPackageInstaller.installApk(this, targetFile, appId, appName)
        } catch (e: CancellationException) {
            tempFile.delete()
            DownloadStateRepository.updateStatus(appId, DownloadState.IDLE)
        } catch (e: Exception) {
            tempFile.delete()
            DownloadStateRepository.updateStatus(appId, DownloadState.IDLE)
            DownloadStateRepository.emitEvent(appId, false, "Lỗi tải $appName: ${e.message}")
        } finally {
            activeJobs.remove(appId)
            notificationManager.cancel(notifId)
            stopIfNoActiveJobs()
        }
    }

    private fun stopIfNoActiveJobs() {
        if (activeJobs.isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun notifIdFor(appId: String): Int = 10_000 + (appId.hashCode() and 0x7FFF)

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            )
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        appId: String,
        appName: String,
        progress: Int,
        statusText: String
    ) = run {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val flagImmutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val contentPi = PendingIntent.getActivity(this, 0, openAppIntent, flagImmutable)

        val cancelIntent = Intent(this, ModuleDownloadService::class.java).apply {
            action = ACTION_CANCEL
            putExtra(EXTRA_APP_ID, appId)
        }
        val cancelPi = PendingIntent.getService(
            this,
            notifIdFor(appId),
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or flagImmutable
        )

        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(appName)
            .setContentText(statusText)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress, progress == 0)
            .setContentIntent(contentPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Hủy", cancelPi)
            .build()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
