package com.example

import android.app.Application
import android.os.Process

class SenkronApplication : Application() {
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
}
