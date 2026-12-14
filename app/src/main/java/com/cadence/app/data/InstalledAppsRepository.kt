package com.cadence.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.cadence.app.domain.InstalledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class InstalledAppsRepository(private val context: Context) {

    private val pm: PackageManager = context.packageManager
    private val labelCache = LruCache<String, String>(240)
    // Store only compact 96x96 rasterized bitmaps (avoids retaining heavy AdaptiveIconDrawables in RAM)
    private val bitmapCache = LruCache<String, ImageBitmap>(96)
    private val appsMutex = Mutex()

    @Volatile
    private var cachedApps: List<InstalledAppInfo>? = null

    @Volatile
    private var cachedLaunchablePkgs: Set<String>? = null

    @Volatile
    private var launcherQueried = false

    @Volatile
    private var cachedLauncherPackage: String? = null

    suspend fun getLaunchablePackageSet(): Set<String> {
        cachedLaunchablePkgs?.let { return it }
        getLaunchableApps(forceRefresh = false)
        return cachedLaunchablePkgs ?: emptySet()
    }

    suspend fun getLaunchableApps(forceRefresh: Boolean = false): List<InstalledAppInfo> {
        if (!forceRefresh) {
            cachedApps?.let { return it }
        }
        return withContext(Dispatchers.IO) {
            appsMutex.withLock {
                if (!forceRefresh) {
                    cachedApps?.let { return@withLock it }
                }
                val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val resolved = pm.queryIntentActivities(launcherIntent, 0)
                val seen = HashSet<String>(resolved.size)
                val list = ArrayList<InstalledAppInfo>(resolved.size)
                val selfPkg = context.packageName
                for (info in resolved) {
                    val pkg = info.activityInfo?.packageName ?: continue
                    if (pkg == selfPkg || !seen.add(pkg)) continue
                    val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                    labelCache.put(pkg, label)
                    list.add(
                        InstalledAppInfo(
                            packageName = pkg,
                            label = label,
                            icon = null // Loaded lazily off-main-thread via loadIconBitmap()
                        )
                    )
                }
                list.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
                cachedApps = list
                cachedLaunchablePkgs = seen
                list
            }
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

    fun getCachedIconBitmap(packageName: String): ImageBitmap? = bitmapCache.get(packageName)

    suspend fun loadIconBitmap(packageName: String): ImageBitmap? {
        bitmapCache.get(packageName)?.let { return it }
        return withContext(Dispatchers.IO) {
            bitmapCache.get(packageName)?.let { return@withContext it }
            val bmp = runCatching {
                pm.getApplicationIcon(packageName)
                    .toBitmap(width = ICON_PX, height = ICON_PX)
                    .asImageBitmap()
            }.getOrNull()
            if (bmp != null) {
                bitmapCache.put(packageName, bmp)
            }
            bmp
        }
    }

    suspend fun prefetchIcons(packageNames: Collection<String>) {
        if (packageNames.isEmpty()) return
        withContext(Dispatchers.IO) {
            for (pkg in packageNames) {
                if (bitmapCache.get(pkg) != null) continue
                runCatching {
                    val bmp = pm.getApplicationIcon(pkg)
                        .toBitmap(width = ICON_PX, height = ICON_PX)
                        .asImageBitmap()
                    bitmapCache.put(pkg, bmp)
                }
            }
        }
    }

    fun getDefaultLauncherPackage(): String? {
        if (launcherQueried) return cachedLauncherPackage
        val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME) }
        val resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        cachedLauncherPackage = resolved
        launcherQueried = true
        return resolved
    }

    companion object {
        private const val ICON_PX = 96
    }
}
