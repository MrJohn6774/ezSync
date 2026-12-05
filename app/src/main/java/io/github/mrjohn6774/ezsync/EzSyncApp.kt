package io.github.mrjohn6774.ezsync

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import io.github.mrjohn6774.ezsync.service.Notifications
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.IOException

class EzSyncApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifications.createChannels(this)
    }

    /**
     * Coil loads card thumbnails through the active card's network-bound client only. With no
     * card connected, remote loads fail instead of leaking onto another network.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val noCard = OkHttpClient.Builder()
            .addInterceptor { throw IOException("No card connected") }
            .build()
        val cardCalls = Call.Factory { request ->
            (container.connection.activeCard.value?.http ?: noCard).newCall(request)
        }
        val cacheMb = runBlocking { container.settings.current().thumbnailCacheMb }
        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { cardCalls })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("thumbnails").toOkioPath())
                    .maxSizeBytes(cacheMb * 1024L * 1024L)
                    .build()
            }
            .build()
    }
}

val Context.container: AppContainer get() = (applicationContext as EzSyncApp).container
