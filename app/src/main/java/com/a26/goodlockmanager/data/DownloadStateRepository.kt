package com.a26.goodlockmanager.data

import com.a26.goodlockmanager.model.DownloadState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ModuleRuntimeStatus(
    val state: DownloadState = DownloadState.IDLE,
    val progress: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val localApkPath: String? = null
)

data class InstallMessageEvent(
    val appId: String,
    val success: Boolean,
    val message: String
)

object DownloadStateRepository {
    private val _statusMap = MutableStateFlow<Map<String, ModuleRuntimeStatus>>(emptyMap())
    val statusMap: StateFlow<Map<String, ModuleRuntimeStatus>> = _statusMap.asStateFlow()

    private val _events = MutableSharedFlow<InstallMessageEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<InstallMessageEvent> = _events.asSharedFlow()

    fun updateStatus(
        appId: String,
        state: DownloadState,
        progress: Int = 0,
        downloadedBytes: Long = 0L,
        totalBytes: Long = 0L,
        localApkPath: String? = null
    ) {
        _statusMap.update { current ->
            val prev = current[appId]
            current + (
                appId to ModuleRuntimeStatus(
                    state = state,
                    progress = progress,
                    downloadedBytes = downloadedBytes,
                    totalBytes = totalBytes,
                    localApkPath = localApkPath ?: prev?.localApkPath
                )
            )
        }
    }

    fun clearStatus(appId: String) {
        _statusMap.update { it - appId }
    }

    fun emitEvent(appId: String, success: Boolean, message: String) {
        _events.tryEmit(InstallMessageEvent(appId, success, message))
    }
}
