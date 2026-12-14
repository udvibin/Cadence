package com.cadence.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.util.LruCache
import com.cadence.app.domain.InstalledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class InstalledAppsRepository(private val context: Context) {

    private val pm: PackageManager = context.packageManager
    private val labelCache = LruCache<String, String>(200)
    private val iconCache = LruCache<String, Drawable>(100)

    @Volatile
    private var cachedApps: List<InstalledAppInfo>? = null

    suspend fun getLaunchableApps(forceRefresh: Boolean = false): List<InstalledAppInfo> {
        if (!forceRefresh) {
            cachedApps?.let { return it }
        }
        return withContext(Dispatchers.IO) {
            val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(launcherIntent, 0)
            val seen = HashSet<String>()
            val list = resolved.mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName || !seen.add(pkg)) return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                labelCache.put(pkg, label)
                InstalledAppInfo(
                    packageName = pkg,
                    label = label,
                    icon = null // Loaded lazily on demand to keep memory tiny
                )
            }.sortedBy { it.label.lowercase() }
            cachedApps = list
            list
        }
    }

    fun getAppLabel(packageName: String): String {
        labelCache.get(packageName)?.let { return it }
        val resolved = runCatching {
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        }.getOrDefault(packageName)
        labelCache.put(packageName, resolved)
        return resolved
    }

    fun getAppIcon(packageName: String): Drawable? {
        iconCache.get(packageName)?.let { return it }
        val drawable = runCatching { pm.getApplicationIcon(packageName) }.getOrNull()
        if (drawable != null) {
            iconCache.put(packageName, drawable)
        }
        return drawable
    }

    fun getDefaultLauncherPackage(): String? {
        val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME) }
        return pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }
}
