package com.example.storagelens.data

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import android.os.storage.StorageManager
import com.example.storagelens.util.daysAgo
import com.example.storagelens.util.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class AppRepository(private val context: Context) {
    fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        return appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        ) == AppOpsManager.MODE_ALLOWED
    }

    suspend fun loadApps(includeSystem: Boolean): List<AppUsageInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val installed = pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            .filter { it.packageName != context.packageName }
            .filter { includeSystem || it.flags and ApplicationInfo.FLAG_SYSTEM == 0 }

        val granted = hasUsageAccess()
        val usage = if (granted) {
            val usm = context.getSystemService(UsageStatsManager::class.java)
            val now = System.currentTimeMillis()
            runCatching { usm.queryAndAggregateUsageStats(now - 365L * 86_400_000L, now) }.getOrDefault(emptyMap())
        } else emptyMap()
        val ssm = context.getSystemService(StorageStatsManager::class.java)

        installed.map { app ->
            val pkg = runCatching {
                pm.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(0L))
            }.getOrNull()
            val stats = if (granted) runCatching {
                ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, app.packageName, Process.myUserHandle())
            }.getOrNull() else null

            val sourceBytes = runCatching { File(app.sourceDir).length() }.getOrDefault(0L) +
                (app.splitSourceDirs?.sumOf { p -> runCatching { File(p).length() }.getOrDefault(0L) } ?: 0L)
            val total = if (stats != null) stats.appBytes + stats.dataBytes else sourceBytes
            val last = usage[app.packageName]?.lastTimeUsed ?: 0L
            val score = if (app.flags and ApplicationInfo.FLAG_SYSTEM != 0) 0 else cleanupScore(if (last > 0) last else pkg?.firstInstallTime ?: 0L, total, granted)
            val reason = if (app.flags and ApplicationInfo.FLAG_SYSTEM != 0) "System app"
                else cleanupReason(last, total, granted)

            AppUsageInfo(
                packageName = app.packageName,
                label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(app.packageName),
                isSystem = app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                firstInstallTime = pkg?.firstInstallTime ?: 0L,
                lastTimeUsed = last,
                appBytes = stats?.appBytes ?: sourceBytes,
                dataBytes = stats?.dataBytes,
                cacheBytes = stats?.cacheBytes,
                cleanupScore = score,
                cleanupReason = reason
            )
        }
    }

    private fun cleanupScore(lastUsed: Long, total: Long, usageGranted: Boolean): Int {
        if (!usageGranted) return 0
        val days = daysAgo(lastUsed)
        var score = when {
            days == Long.MAX_VALUE -> 55
            days >= 365 -> 55
            days >= 180 -> 45
            days >= 90 -> 30
            days >= 30 -> 15
            else -> 0
        }
        score += when {
            total >= 2L * 1024 * 1024 * 1024 -> 40
            total >= 1L * 1024 * 1024 * 1024 -> 30
            total >= 500L * 1024 * 1024 -> 22
            total >= 200L * 1024 * 1024 -> 12
            else -> 0
        }
        return score.coerceIn(0, 100)
    }

    private fun cleanupReason(lastUsed: Long, total: Long, usageGranted: Boolean): String {
        if (!usageGranted) return "Enable Usage Access for a cleanup score"
        val days = daysAgo(lastUsed)
        val use = if (days == Long.MAX_VALUE) "no usage record in available history" else "last used ${days}d ago"
        return "$use • ${formatBytes(total)}"
    }
}
