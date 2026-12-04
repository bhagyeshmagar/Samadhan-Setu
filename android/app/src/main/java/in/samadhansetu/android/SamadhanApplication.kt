package `in`.samadhansetu.android

import android.app.Application
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import `in`.samadhansetu.android.data.api.RetrofitClient
import `in`.samadhansetu.android.util.NotificationHelper
import java.io.File

/**
 * Memory- and battery-optimized Application class for Samadhan Setu.
 * - Caps Coil memory cache at 15% of app heap and disk cache at 25 MB.
 * - Uses RGB_565 bitmap decoding by default (50% lower bitmap RAM) and disables
 *   per-frame crossfade animations during list scrolling.
 * - Proactively trims image caches when Android signals memory pressure.
 */
class SamadhanApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        RetrofitClient.initCache(cacheDir)
        NotificationHelper.ensureChannel(this)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "samadhan_image_cache"))
                    .maxSizeBytes(25L * 1024L * 1024L)
                    .build()
            }
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(false)
            .respectCacheHeaders(false)
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            Coil.imageLoader(this).memoryCache?.clear()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        Coil.imageLoader(this).memoryCache?.clear()
    }
}
