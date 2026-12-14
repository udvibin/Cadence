package com.cadence.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.cadence.app.domain.InstalledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class InstalledAppsRepository(private val context: Context) {

    private val pm: PackageManager = context.packageManager
    private val labelCache = LruCache<String, String>(200)
    private val iconCache = LruCache<String, Drawable>(100)
    private val bitmapCache = LruCache<String, ImageBitmap>(120)
    private val widgetBitmapCache = LruCache<String, Bitmap>(24)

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
                    icon = null // Loaded lazily off-main-thread via loadIconBitmap()
                )
            }.sortedBy { it.label.lowercase() }
            cachedApps = list
            cachedLaunchablePkgs = seen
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

    fun getCachedIconBitmap(packageName: String): ImageBitmap? = bitmapCache.get(packageName)

    suspend fun loadIconBitmap(packageName: String): ImageBitmap? {
        bitmapCache.get(packageName)?.let { return it }
        return withContext(Dispatchers.IO) {
            bitmapCache.get(packageName)?.let { return@withContext it }
            val bmp = runCatching {
                val drawable = getAppIcon(packageName) ?: return@runCatching null
                drawable.toBitmap(width = ICON_PX, height = ICON_PX).asImageBitmap()
            }.getOrNull()
            if (bmp != null) {
                bitmapCache.put(packageName, bmp)
            }
            bmp
        }
    }

    suspend fun loadWidgetIconBitmap(packageName: String): Bitmap? {
        widgetBitmapCache.get(packageName)?.takeIf { !it.isRecycled }?.let { return it }
        return withContext(Dispatchers.IO) {
            widgetBitmapCache.get(packageName)?.takeIf { !it.isRecycled }?.let { return@withContext it }
            val bmp = runCatching {
                val drawable = getAppIcon(packageName) ?: return@runCatching null
                drawable.toBitmap(width = WIDGET_ICON_PX, height = WIDGET_ICON_PX)
            }.getOrNull()
            if (bmp != null) {
                widgetBitmapCache.put(packageName, bmp)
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
                    val drawable = getAppIcon(pkg) ?: return@runCatching
                    val bmp = drawable.toBitmap(width = ICON_PX, height = ICON_PX).asImageBitmap()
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
        private const val WIDGET_ICON_PX = 64
    }
}
