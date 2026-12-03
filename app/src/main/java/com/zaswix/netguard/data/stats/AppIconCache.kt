package com.zaswix.netguard.data.stats

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Bounded LRU bitmap cache for installed application icons.
 *
 * Caps decoded icons to 96x96px (~36 KB each) and at most 96 entries (~3.5 MB ceiling)
 * to prevent main-thread Drawable rasterization jank and keep memory footprint minimal
 * on 6 GB RAM devices during fast LazyColumn flings.
 */
class AppIconCache(private val context: Context) {

    private val packageManager = context.packageManager

    private val cache = object : LruCache<String, ImageBitmap>(MAX_CACHED_ICONS) {}

    fun getCached(packageName: String): ImageBitmap? = cache.get(packageName)

    suspend fun loadIcon(packageName: String): ImageBitmap? {
        cache.get(packageName)?.let { return it }

        return withContext(Dispatchers.IO) {
            cache.get(packageName)?.let { return@withContext it }
            runCatching {
                val drawable = packageManager.getApplicationIcon(packageName)
                val bitmap = Bitmap.createBitmap(
                    ICON_SIZE_PX,
                    ICON_SIZE_PX,
                    Bitmap.Config.ARGB_8888,
                )
                val canvas = Canvas(bitmap)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
                bitmap.asImageBitmap().also { imageBitmap ->
                    cache.put(packageName, imageBitmap)
                }
            }.getOrNull()
        }
    }

    fun clear() {
        cache.evictAll()
    }

    private companion object {
        const val MAX_CACHED_ICONS = 96
        const val ICON_SIZE_PX = 96
    }
}
