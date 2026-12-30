package com.a26.goodlockmanager.installer

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.a26.goodlockmanager.data.DownloadStateRepository
import com.a26.goodlockmanager.data.ProfilePrefs
import com.a26.goodlockmanager.model.DownloadState
import java.io.File
import java.io.FileInputStream

object AndroidPackageInstaller {

    const val ACTION_INSTALL_STATUS = "com.a26.goodlockmanager.INSTALL_STATUS"
    const val EXTRA_APP_ID = "extra_app_id"
    const val EXTRA_APP_NAME = "extra_app_name"
    const val EXTRA_APK_PATH = "extra_apk_path"

    fun installApk(context: Context, apkFile: File, appId: String, appName: String) {
        if (!apkFile.exists() || apkFile.length() == 0L) {
            DownloadStateRepository.updateStatus(appId, DownloadState.IDLE)
            DownloadStateRepository.emitEvent(appId, false, "Không tìm thấy tệp APK hợp lệ cho $appName")
            return
        }

        if (ProfilePrefs.isUseIntentInstaller(context)) {
            installViaSystemIntent(context, apkFile, appId, appName)
            return
        }

        installViaPackageInstallerSession(context, apkFile, appId, appName)
    }

    private fun installViaPackageInstallerSession(
        context: Context,
        apkFile: File,
        appId: String,
        appName: String
    ) {
        DownloadStateRepository.updateStatus(
            appId = appId,
            state = DownloadState.INSTALLING,
            progress = 100,
            localApkPath = apkFile.absolutePath
        )

        val packageInstaller = context.packageManager.packageInstaller
        var session: PackageInstaller.Session? = null
        try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(appId)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }
            val sessionId = packageInstaller.createSession(params)
            session = packageInstaller.openSession(sessionId)

            val fileLength = apkFile.length()
            FileInputStream(apkFile).use { input ->
                session.openWrite("$appId.apk", 0, fileLength).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                    }
                    session.fsync(output)
                }
            }

            val callbackIntent = Intent(context, InstallResultReceiver::class.java).apply {
                action = ACTION_INSTALL_STATUS
                putExtra(EXTRA_APP_ID, appId)
                putExtra(EXTRA_APP_NAME, appName)
                putExtra(EXTRA_APK_PATH, apkFile.absolutePath)
            }

            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }

            val pendingIntent = PendingIntent.getBroadcast(
                context,
                appId.hashCode(),
                callbackIntent,
                flags
            )

            session.commit(pendingIntent.intentSender)
        } catch (e: Exception) {
            try {
                session?.abandon()
            } catch (_: Exception) {
            }
            // Fallback to standard system APK installer intent if session creation fails
            installViaSystemIntent(context, apkFile, appId, appName)
        }
    }

    fun installViaSystemIntent(context: Context, apkFile: File, appId: String, appName: String) {
        try {
            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            DownloadStateRepository.updateStatus(
                appId = appId,
                state = DownloadState.DOWNLOADED,
                progress = 100,
                localApkPath = apkFile.absolutePath
            )
        } catch (e: Exception) {
            DownloadStateRepository.updateStatus(
                appId = appId,
                state = DownloadState.DOWNLOADED,
                progress = 100,
                localApkPath = apkFile.absolutePath
            )
            DownloadStateRepository.emitEvent(
                appId,
                false,
                "Không thể mở trình cài đặt cho $appName: ${e.message}"
            )
        }
    }
}
