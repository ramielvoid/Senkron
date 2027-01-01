package com.example

import android.app.Application
import android.os.Process

import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import okhttp3.OkHttpClient

class SenkronApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        org.schabi.newpipe.extractor.NewPipe.init(com.example.Net.NewPipeDownloader.instance)
        org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamExtractor.setFetchIosClient(false)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            android.util.Log.e("Senkron", "Uncaught exception on $thread", throwable)
            android.util.Log.e("Senkron", android.util.Log.getStackTraceString(throwable))
            // Keep the app alive when possible instead of crashing outright.
            runCatching {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(
                        this@SenkronApplication,
                        "Beklenmeyen bir hata oluştu.",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
            // Do not propagate: keep the process alive and show a safe message.
        }
    }
    override fun attachBaseContext(base: android.content.Context) {
        val processName = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            null
        }
        val packageName = base.packageName
        if (processName != null && processName != packageName) {
            // Running in the :potoken (or any secondary) process: keep startup light.
            super.attachBaseContext(base)
            return
        }
        super.attachBaseContext(base)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.2)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.05)
                    .build()
            }
            .crossfade(false)
            .okHttpClient {
                OkHttpClient.Builder()
                    .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
            }
            .build()
    }
}
