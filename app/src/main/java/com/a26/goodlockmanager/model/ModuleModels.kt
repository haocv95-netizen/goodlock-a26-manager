package com.a26.goodlockmanager.model

enum class DownloadState {
    IDLE,
    DOWNLOADING,
    DOWNLOADED,
    INSTALLING
}

data class DeviceQueryProfile(
    val label: String,
    val queryDeviceId: String,
    val sdkVer: String,
    val oneUiVersion: String,
    val csc: String,
    val mcc: String = "262",
    val mnc: String = "01"
)

data class GoodLockModule(
    val productId: String,
    val productName: String,
    val appId: String,
    val iconUrl: String,
    val versionName: String,
    val versionCode: Long,
    val realContentSize: Long,
    val updateDescription: String,
    val description: String,
    val installedVersionName: String? = null,
    val installedVersionCode: Long = -1L,
    val downloadState: DownloadState = DownloadState.IDLE,
    val progress: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val localApkPath: String? = null
) {
    val isInstalled: Boolean
        get() = installedVersionCode >= 0L

    val hasUpdate: Boolean
        get() = isInstalled && versionCode > installedVersionCode
}

data class StubDownloadInfo(
    val appId: String,
    val productName: String,
    val versionName: String,
    val versionCode: Long,
    val downloadUri: String,
    val contentSize: Long
)

data class CatalogResult(
    val modules: List<GoodLockModule>,
    val sourceLabel: String
)
