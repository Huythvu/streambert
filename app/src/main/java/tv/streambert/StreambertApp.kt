package tv.streambert

import android.app.ActivityManager
import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache

// Leave headroom for the embedded browser and video decoder on older TVs.
internal fun artworkBudget(heapMb: Int, lowRam: Boolean): Int =
    (heapMb / if (lowRam) 8 else 6).coerceIn(4, if (lowRam) 16 else 40) * 1024 * 1024

class StreambertApp : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader {
        val manager = getSystemService(ActivityManager::class.java)
        val budget = artworkBudget(manager.memoryClass,manager.isLowRamDevice)
        // Coil's shared loader also handles system trim-memory notifications.
        return ImageLoader.Builder(this)
            .memoryCache { MemoryCache.Builder(this).maxSizeBytes(budget).build() }
            .build()
    }
}
