package com.a26.goodlockmanager

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.a26.goodlockmanager.data.DownloadStateRepository
import com.a26.goodlockmanager.data.ModuleRuntimeStatus
import com.a26.goodlockmanager.data.ProfilePrefs
import com.a26.goodlockmanager.data.SamsungServerClient
import com.a26.goodlockmanager.databinding.ActivityMainBinding
import com.a26.goodlockmanager.databinding.DialogSettingsBinding
import com.a26.goodlockmanager.installer.AndroidPackageInstaller
import com.a26.goodlockmanager.installer.ModuleLauncher
import com.a26.goodlockmanager.model.DeviceQueryProfile
import com.a26.goodlockmanager.model.DownloadState
import com.a26.goodlockmanager.model.GoodLockModule
import com.a26.goodlockmanager.service.ModuleDownloadService
import com.a26.goodlockmanager.ui.ModuleAdapter
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: ModuleAdapter

    private var rawModules: List<GoodLockModule> = emptyList()
    private var currentFilter: FilterMode = FilterMode.ALL

    private enum class FilterMode {
        ALL, INSTALLED, UPDATES
    }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val legacyStoragePermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updatePermissionBanner()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)

        adapter = ModuleAdapter(
            uiScope = lifecycleScope,
            onDownloadOrInstallClick = { module -> handleDownloadOrInstall(module) },
            onCancelClick = { module -> ModuleDownloadService.cancelDownload(this, module.appId) },
            onOpenClick = { module -> ModuleLauncher.launchModule(this, module.appId, module.productName) },
            onDetailsClick = { module -> showModuleDetailsDialog(module) }
        )

        binding.recyclerModules.layoutManager = LinearLayoutManager(this)
        binding.recyclerModules.adapter = adapter

        binding.btnPermInstall.setOnClickListener { requestUnknownAppsPermission() }
        binding.btnPermStorage.setOnClickListener { requestStorageAccessPermission() }

        binding.swipeRefresh.setOnRefreshListener { loadModulesFromServer() }

        binding.chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            currentFilter = when (checkedIds.firstOrNull()) {
                R.id.chipInstalled -> FilterMode.INSTALLED
                R.id.chipUpdates -> FilterMode.UPDATES
                else -> FilterMode.ALL
            }
            applyFilterAndRender()
        }

        requestNotificationPermissionIfNeeded()
        observeRuntimeStates()
        updatePermissionBanner()
        loadModulesFromServer()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionBanner()
        refreshInstalledPackagesAndRender()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, "Làm mới").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(0, 2, 1, "Cấu hình").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            1 -> {
                loadModulesFromServer()
                true
            }
            2 -> {
                showSettingsDialog()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun observeRuntimeStates() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    DownloadStateRepository.statusMap.collect { statusMap ->
                        applyFilterAndRender(statusMap)
                    }
                }
                launch {
                    DownloadStateRepository.events.collect { event ->
                        Toast.makeText(this@MainActivity, event.message, Toast.LENGTH_LONG).show()
                        if (event.success) {
                            refreshInstalledPackagesAndRender()
                        }
                    }
                }
            }
        }
    }

    private fun updatePermissionBanner() {
        val profile = ProfilePrefs.loadProfile(this)
        val realModel = Build.MODEL ?: "Unknown"
        val realSdk = Build.VERSION.SDK_INT
        val realRelease = Build.VERSION.RELEASE ?: "?"

        binding.toolbar.subtitle = "Máy: $realModel (Android $realRelease / SDK $realSdk) • Không tài khoản Samsung"
        binding.tvDeviceSummary.text =
            "Truy vấn máy chủ Samsung: ${profile.queryDeviceId} | SDK ${profile.sdkVer} | One UI ${profile.oneUiVersion} | CSC ${profile.csc}"

        val dir = ProfilePrefs.getApkStorageDir(this)
        binding.tvStoragePath.text = "Thư mục lưu APK: ${dir.absolutePath}"

        val canInstall = canInstallUnknownApps()
        binding.btnPermInstall.text = if (canInstall) "Cài app ngoài: Đã cấp" else "Cấp quyền cài APK"
        binding.btnPermInstall.setTextColor(
            ContextCompat.getColor(this, if (canInstall) R.color.status_ok else R.color.status_warn)
        )

        val hasStorage = hasStoragePermission()
        binding.btnPermStorage.text = if (hasStorage) "Bộ nhớ máy: Đã cấp" else "Cấp quyền bộ nhớ"
        binding.btnPermStorage.setTextColor(
            ContextCompat.getColor(this, if (hasStorage) R.color.status_ok else R.color.status_warn)
        )
    }

    private fun canInstallUnknownApps(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ProfilePrefs.hasAllFilesAccess()
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestUnknownAppsPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        }
    }

    private fun requestStorageAccessPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            legacyStoragePermLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun loadModulesFromServer() {
        binding.swipeRefresh.isRefreshing = true
        binding.tvEmptyState.visibility = View.GONE
        val profile = ProfilePrefs.loadProfile(this)

        lifecycleScope.launch {
            try {
                val catalog = SamsungServerClient.fetchModuleCatalog(profile)
                rawModules = catalog.modules
                binding.tvCatalogSource.text = catalog.sourceLabel
                refreshInstalledPackagesAndRender()
            } catch (e: Exception) {
                binding.tvEmptyState.visibility = View.VISIBLE
                binding.tvEmptyState.text =
                    "Không tải được danh sách module.\n${e.message}\n\nKéo xuống để thử lại hoặc kiểm tra Cấu hình."
                Toast.makeText(this@MainActivity, e.message, Toast.LENGTH_LONG).show()
            } finally {
                binding.swipeRefresh.isRefreshing = false
            }
        }
    }

    private fun refreshInstalledPackagesAndRender() {
        if (rawModules.isEmpty()) return
        rawModules = rawModules.map { module ->
            val installedInfo = getInstalledInfo(module.appId)
            val cachedApk = findCachedApk(module.appId, module.versionName)
            module.copy(
                installedVersionName = installedInfo?.first,
                installedVersionCode = installedInfo?.second ?: -1L,
                localApkPath = cachedApk?.absolutePath
            )
        }
        applyFilterAndRender()
    }

    private fun applyFilterAndRender(
        statusMap: Map<String, ModuleRuntimeStatus> = DownloadStateRepository.statusMap.value
    ) {
        val merged = rawModules.map { module ->
            val rt = statusMap[module.appId]
            if (rt != null) {
                module.copy(
                    downloadState = rt.state,
                    progress = rt.progress,
                    downloadedBytes = rt.downloadedBytes,
                    totalBytes = rt.totalBytes,
                    localApkPath = rt.localApkPath ?: module.localApkPath
                )
            } else if (module.localApkPath != null && !module.isInstalled) {
                module.copy(downloadState = DownloadState.DOWNLOADED, progress = 100)
            } else {
                module
            }
        }

        val filtered = when (currentFilter) {
            FilterMode.ALL -> merged
            FilterMode.INSTALLED -> merged.filter { it.isInstalled }
            FilterMode.UPDATES -> merged.filter { it.hasUpdate }
        }

        adapter.submitList(filtered)
        binding.tvEmptyState.visibility = if (filtered.isEmpty() && !binding.swipeRefresh.isRefreshing) {
            binding.tvEmptyState.text = "Không có module nào trong mục này."
            View.VISIBLE
        } else {
            View.GONE
        }
    }

    private fun getInstalledInfo(packageName: String): Pair<String, Long>? {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            val verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            (info.versionName ?: verCode.toString()) to verCode
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    private fun findCachedApk(appId: String, versionName: String): File? {
        val dir = ProfilePrefs.getApkStorageDir(this)
        val safeVer = versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val fileName = if (safeVer.isNotEmpty()) "${appId}_${safeVer}.apk" else "${appId}.apk"
        val f = File(dir, fileName)
        return if (f.exists() && f.length() > 0L) f else null
    }

    private fun handleDownloadOrInstall(module: GoodLockModule) {
        if (!canInstallUnknownApps()) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Cần quyền cài ứng dụng không xác định")
                .setMessage("Vui lòng cho phép Good Lock A26 cài đặt ứng dụng không xác định để dùng trình cài đặt Android cài module.")
                .setPositiveButton("Mở cài đặt") { _, _ -> requestUnknownAppsPermission() }
                .setNegativeButton("Hủy", null)
                .show()
            return
        }

        val cached = findCachedApk(module.appId, module.versionName)
        if (cached != null && module.downloadState == DownloadState.DOWNLOADED) {
            AndroidPackageInstaller.installApk(this, cached, module.appId, module.productName)
            return
        }

        ModuleDownloadService.startDownload(
            context = this,
            appId = module.appId,
            appName = module.productName,
            versionName = module.versionName
        )
    }

    private fun showModuleDetailsDialog(module: GoodLockModule) {
        val msg = buildString {
            appendLine("Package: ${module.appId}")
            appendLine("Phiên bản máy chủ: ${module.versionName} (${module.versionCode})")
            if (module.isInstalled) {
                appendLine("Phiên bản đã cài: ${module.installedVersionName} (${module.installedVersionCode})")
            }
            if (!module.localApkPath.isNullOrBlank()) {
                appendLine("File APK đã tải: ${module.localApkPath}")
            }
            if (module.updateDescription.isNotBlank()) {
                appendLine("\nCập nhật mới:\n${module.updateDescription}")
            }
            if (module.description.isNotBlank()) {
                appendLine("\nMô tả:\n${module.description}")
            }
        }

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(module.productName)
            .setMessage(msg)
            .setPositiveButton("Tải & Cài lại") { _, _ ->
                if (!canInstallUnknownApps()) {
                    requestUnknownAppsPermission()
                } else {
                    ModuleDownloadService.startDownload(
                        this,
                        module.appId,
                        module.productName,
                        module.versionName
                    )
                }
            }
            .setNegativeButton("Đóng", null)

        if (module.isInstalled) {
            builder.setNeutralButton("Gỡ cài đặt") { _, _ ->
                ModuleLauncher.uninstallModule(this, module.appId)
            }
        }
        builder.show()
    }

    private fun showSettingsDialog() {
        val dialogBinding = DialogSettingsBinding.inflate(layoutInflater)
        val current = ProfilePrefs.loadProfile(this)

        dialogBinding.etDeviceId.setText(current.queryDeviceId)
        dialogBinding.etSdkVer.setText(current.sdkVer)
        dialogBinding.etOneUiVer.setText(current.oneUiVersion)
        dialogBinding.etCsc.setText(current.csc)
        dialogBinding.switchKeepApk.isChecked = ProfilePrefs.isKeepApk(this)
        dialogBinding.switchIntentInstaller.isChecked = ProfilePrefs.isUseIntentInstaller(this)

        dialogBinding.btnPresetA26OneUi9.setOnClickListener {
            val p = ProfilePrefs.PRESETS[0]
            dialogBinding.etDeviceId.setText(p.queryDeviceId)
            dialogBinding.etSdkVer.setText(p.sdkVer)
            dialogBinding.etOneUiVer.setText(p.oneUiVersion)
            dialogBinding.etCsc.setText(p.csc)
        }

        dialogBinding.btnPresetOneUi85.setOnClickListener {
            val p = ProfilePrefs.PRESETS[1]
            dialogBinding.etDeviceId.setText(p.queryDeviceId)
            dialogBinding.etSdkVer.setText(p.sdkVer)
            dialogBinding.etOneUiVer.setText(p.oneUiVersion)
            dialogBinding.etCsc.setText(p.csc)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Cấu hình Samsung Server & Bộ cài")
            .setView(dialogBinding.root)
            .setPositiveButton("Lưu & Tải lại") { _, _ ->
                val updated = DeviceQueryProfile(
                    label = "Custom",
                    queryDeviceId = dialogBinding.etDeviceId.text?.toString().orEmpty().ifBlank { "SM-S948B" },
                    sdkVer = dialogBinding.etSdkVer.text?.toString().orEmpty().ifBlank { "37" },
                    oneUiVersion = dialogBinding.etOneUiVer.text?.toString().orEmpty().ifBlank { "90500" },
                    csc = dialogBinding.etCsc.text?.toString().orEmpty().ifBlank { "EUX" }
                )
                ProfilePrefs.saveProfile(this, updated)
                ProfilePrefs.setKeepApk(this, dialogBinding.switchKeepApk.isChecked)
                ProfilePrefs.setUseIntentInstaller(this, dialogBinding.switchIntentInstaller.isChecked)
                updatePermissionBanner()
                loadModulesFromServer()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }
}
