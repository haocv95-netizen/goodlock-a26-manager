package com.a26.goodlockmanager.installer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast

object ModuleLauncher {

    private val KNOWN_ACTIVITIES = mapOf(
        "com.samsung.android.app.homestar" to listOf(
            "com.samsung.android.app.homestar.SettingActivity",
            "com.samsung.android.app.homestar.MainActivity"
        ),
        "com.samsung.android.qstuner" to listOf(
            "com.samsung.android.qstuner.QsTunerActivity",
            "com.samsung.android.qstuner.MainActivity"
        ),
        "com.samsung.android.multistar" to listOf(
            "com.samsung.android.multistar.MultiStarActivity",
            "com.samsung.android.multistar.MainActivity"
        ),
        "com.samsung.systemui.navillera" to listOf(
            "com.samsung.systemui.navillera.MainActivity",
            "com.samsung.systemui.navillera.NavilleraActivity"
        ),
        "com.samsung.systemui.notilus" to listOf(
            "com.samsung.systemui.notilus.MainActivity",
            "com.samsung.systemui.notilus.NotiStarActivity"
        ),
        "com.samsung.systemui.lockstar" to listOf(
            "com.samsung.systemui.lockstar.MainActivity",
            "com.samsung.systemui.lockstar.LockStarActivity"
        )
    )

    fun launchModule(context: Context, packageName: String, displayName: String): Boolean {
        val pm = context.packageManager

        // 1. Standard launcher intent
        pm.getLaunchIntentForPackage(packageName)?.let { launchIntent ->
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return tryStart(context, launchIntent)
        }

        // 2. Known Good Lock module entry points
        KNOWN_ACTIVITIES[packageName]?.forEach { className ->
            val intent = Intent().apply {
                component = ComponentName(packageName, className)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStart(context, intent)) return true
        }

        // 3. Inspect exported activities dynamically
        try {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_ACTIVITIES)
            }

            val exported = pkgInfo.activities
                ?.filter { it.exported && it.enabled && it.permission == null }
                ?.sortedByDescending { info ->
                    val n = info.name.lowercase()
                    when {
                        "main" in n -> 5
                        "setting" in n -> 4
                        "home" in n -> 3
                        "intro" in n || "start" in n -> 2
                        else -> 1
                    }
                }
                .orEmpty()

            for (act in exported) {
                val intent = Intent().apply {
                    component = ComponentName(packageName, act.name)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (tryStart(context, intent)) return true
            }
        } catch (_: Exception) {
        }

        Toast.makeText(
            context,
            "Không tìm thấy màn hình mở trực tiếp cho $displayName (đã mở thông tin ứng dụng).",
            Toast.LENGTH_LONG
        ).show()
        openAppInfo(context, packageName)
        return false
    }

    fun openAppInfo(context: Context, packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        tryStart(context, intent)
    }

    fun uninstallModule(context: Context, packageName: String) {
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        tryStart(context, intent)
    }

    private fun tryStart(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
