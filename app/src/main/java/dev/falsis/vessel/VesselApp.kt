package dev.falsis.vessel

import android.content.Context
import android.util.Log

object VesselApp {
    private var tlsInitialized = false

    @JvmStatic
    external fun nativeInitTls(context: Context)

    fun initNativeTls(context: Context) {
        if (tlsInitialized) return
        runCatching {
            System.loadLibrary("vessel_ffi")
            nativeInitTls(context.applicationContext)
            tlsInitialized = true
            Log.i("VesselApp", "Vessel native TLS platform verifier initialized")
        }.onFailure { err ->
            Log.w("VesselApp", "nativeInitTls not initialized (JVM/mock or missing ABI): ${err.message}")
        }
    }
}
