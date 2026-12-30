package com.a26.goodlockmanager.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.a26.goodlockmanager.databinding.ItemModuleBinding
import com.a26.goodlockmanager.model.DownloadState
import com.a26.goodlockmanager.model.GoodLockModule
import kotlinx.coroutines.CoroutineScope
import java.util.Locale

class ModuleAdapter(
    private val uiScope: CoroutineScope,
    private val onDownloadOrInstallClick: (GoodLockModule) -> Unit,
    private val onCancelClick: (GoodLockModule) -> Unit,
    private val onOpenClick: (GoodLockModule) -> Unit,
    private val onDetailsClick: (GoodLockModule) -> Unit
) : ListAdapter<GoodLockModule, ModuleAdapter.ModuleViewHolder>(DiffCallback) {

    object DiffCallback : DiffUtil.ItemCallback<GoodLockModule>() {
        override fun areItemsTheSame(oldItem: GoodLockModule, newItem: GoodLockModule): Boolean {
            return oldItem.appId == newItem.appId
        }

        override fun areContentsTheSame(oldItem: GoodLockModule, newItem: GoodLockModule): Boolean {
            return oldItem == newItem
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ModuleViewHolder {
        val binding = ItemModuleBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ModuleViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ModuleViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ModuleViewHolder(
        private val binding: ItemModuleBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: GoodLockModule) {
            binding.tvName.text = item.productName
            binding.tvPackage.text = "${item.appId} • ${formatSize(item.realContentSize)}"
            ModuleIconLoader.load(binding.ivIcon, item.iconUrl, uiScope)

            val versionSummary = buildString {
                append("Mới nhất: ").append(item.versionName.ifEmpty { item.versionCode.toString() })
                if (item.isInstalled) {
                    append("  |  Đã cài: ").append(item.installedVersionName ?: item.installedVersionCode)
                    if (item.hasUpdate) append(" (Có bản mới)")
                }
            }
            binding.tvVersionInfo.text = versionSummary

            when (item.downloadState) {
                DownloadState.DOWNLOADING -> {
                    binding.progressDownload.visibility = View.VISIBLE
                    binding.progressDownload.isIndeterminate = item.progress == 0
                    binding.progressDownload.progress = item.progress
                    binding.tvProgressText.visibility = View.VISIBLE
                    binding.tvProgressText.text = if (item.totalBytes > 0) {
                        "Đang tải: ${item.progress}% (${formatSize(item.downloadedBytes)} / ${formatSize(item.totalBytes)})"
                    } else {
                        "Đang tải từ máy chủ Samsung..."
                    }
                    binding.btnPrimary.text = "Hủy"
                    binding.btnPrimary.isEnabled = true
                    binding.btnPrimary.setOnClickListener { onCancelClick(item) }
                }

                DownloadState.INSTALLING -> {
                    binding.progressDownload.visibility = View.VISIBLE
                    binding.progressDownload.isIndeterminate = true
                    binding.tvProgressText.visibility = View.VISIBLE
                    binding.tvProgressText.text = "Đang chuyển cho trình cài đặt Android..."
                    binding.btnPrimary.text = "Đang cài..."
                    binding.btnPrimary.isEnabled = false
                    binding.btnPrimary.setOnClickListener(null)
                }

                DownloadState.DOWNLOADED -> {
                    binding.progressDownload.visibility = View.GONE
                    binding.tvProgressText.visibility = View.VISIBLE
                    binding.tvProgressText.text = "Đã tải xong APK: ${item.localApkPath.orEmpty()}"
                    binding.btnPrimary.isEnabled = true
                    binding.btnPrimary.text = "Cài đặt"
                    binding.btnPrimary.setOnClickListener { onDownloadOrInstallClick(item) }
                }

                DownloadState.IDLE -> {
                    binding.progressDownload.visibility = View.GONE
                    binding.tvProgressText.visibility = View.GONE
                    binding.btnPrimary.isEnabled = true
                    when {
                        item.hasUpdate -> {
                            binding.btnPrimary.text = "Cập nhật"
                            binding.btnPrimary.setOnClickListener { onDownloadOrInstallClick(item) }
                        }
                        item.isInstalled -> {
                            binding.btnPrimary.text = "Mở"
                            binding.btnPrimary.setOnClickListener { onOpenClick(item) }
                        }
                        else -> {
                            binding.btnPrimary.text = "Tải & Cài"
                            binding.btnPrimary.setOnClickListener { onDownloadOrInstallClick(item) }
                        }
                    }
                }
            }

            if (item.isInstalled && (item.hasUpdate || item.downloadState != DownloadState.IDLE)) {
                binding.btnSecondary.text = "Mở"
                binding.btnSecondary.setOnClickListener { onOpenClick(item) }
            } else {
                binding.btnSecondary.text = "Chi tiết"
                binding.btnSecondary.setOnClickListener { onDetailsClick(item) }
            }

            binding.root.setOnClickListener { onDetailsClick(item) }
        }

        private fun formatSize(bytes: Long): String {
            if (bytes <= 0L) return "N/A"
            val mb = bytes / (1024.0 * 1024.0)
            return String.format(Locale.US, "%.1f MB", mb)
        }
    }
}
