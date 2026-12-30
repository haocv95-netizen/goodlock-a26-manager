package com.a26.goodlockmanager.data

import android.content.Context
import android.os.Build
import android.os.Environment
import com.a26.goodlockmanager.model.DeviceQueryProfile
import java.io.File

object ProfilePrefs {
    private const val PREFS_NAME = "goodlock_a26_prefs"
    private const val KEY_DEVICE_ID = "query_device_id"
    private const val KEY_SDK_VER = "query_sdk_ver"
    private const val KEY_ONE_UI = "query_one_ui"
    private const val KEY_CSC = "query_csc"
    private const val KEY_KEEP_APK = "keep_downloaded_apk"
    private const val KEY_USE_INTENT_INSTALLER = "use_intent_installer"

    val PRESETS = listOf(
        DeviceQueryProfile(
            label = "Galaxy A26 5G (SM-A266B) -> One UI 9 / Android 17 (SDK 37)",
            queryDeviceId = "SM-S948B",
            sdkVer = "37",
            oneUiVersion = "90500",
            csc = "EUX"
        ),
        DeviceQueryProfile(
            label = "One UI 8.5 / Android 16 (SDK 36)",
            queryDeviceId = "SM-S948B",
            sdkVer = "36",
            oneUiVersion = "80500",
            csc = "EUX"
        ),
        DeviceQueryProfile(
            label = "One UI 7 / Android 15 (SDK 35)",
            queryDeviceId = "SM-S928B",
            sdkVer = "35",
            oneUiVersion = "70000",
            csc = "EUX"
        )
    )

    fun loadProfile(context: Context): DeviceQueryProfile {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val defaultProfile = PRESETS.first()
        val deviceId = prefs.getString(KEY_DEVICE_ID, defaultProfile.queryDeviceId) ?: defaultProfile.queryDeviceId
        val sdkVer = prefs.getString(KEY_SDK_VER, defaultProfile.sdkVer) ?: defaultProfile.sdkVer
        val oneUi = prefs.getString(KEY_ONE_UI, defaultProfile.oneUiVersion) ?: defaultProfile.oneUiVersion
        val csc = prefs.getString(KEY_CSC, defaultProfile.csc) ?: defaultProfile.csc
        return DeviceQueryProfile(
            label = "Custom ($deviceId / SDK $sdkVer)",
            queryDeviceId = deviceId,
            sdkVer = sdkVer,
            oneUiVersion = oneUi,
            csc = csc
        )
    }

    fun saveProfile(context: Context, profile: DeviceQueryProfile) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DEVICE_ID, profile.queryDeviceId.trim())
            .putString(KEY_SDK_VER, profile.sdkVer.trim())
            .putString(KEY_ONE_UI, profile.oneUiVersion.trim())
            .putString(KEY_CSC, profile.csc.trim().uppercase())
            .apply()
    }

    fun isKeepApk(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_KEEP_APK, true)
    }

    fun setKeepApk(context: Context, keep: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_KEEP_APK, keep)
            .apply()
    }

    fun isUseIntentInstaller(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_USE_INTENT_INSTALLER, false)
    }

    fun setUseIntentInstaller(context: Context, useIntent: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_USE_INTENT_INSTALLER, useIntent)
            .apply()
    }

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    fun getApkStorageDir(context: Context): File {
        if (hasAllFilesAccess()) {
            val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val dir = File(publicDownloads, "GoodLockA26")
            if (dir.exists() || dir.mkdirs()) {
                return dir
            }
        }
        val appDir = context.getExternalFilesDir("apks") ?: File(context.filesDir, "apks")
        if (!appDir.exists()) {
            appDir.mkdirs()
        }
        return appDir
    }
}
