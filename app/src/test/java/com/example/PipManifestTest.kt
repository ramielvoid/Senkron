package com.example

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PipManifestTest {

    @Test
    fun mainActivityDeclaresPictureInPictureAndConfigChanges() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getActivityInfo(
            ComponentName(context, MainActivity::class.java),
            0
        )
        val pipFlag = ActivityInfo::class.java
            .getField("FLAG_SUPPORTS_PICTURE_IN_PICTURE")
            .getInt(null)
        assertTrue(
            "MainActivity must declare android:supportsPictureInPicture=\"true\" (flags=${info.flags})",
            info.flags and pipFlag != 0
        )
        assertTrue(info.configChanges and ActivityInfo.CONFIG_SCREEN_SIZE != 0)
        assertTrue(info.configChanges and ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE != 0)
        assertTrue(info.configChanges and ActivityInfo.CONFIG_ORIENTATION != 0)
        assertTrue(info.configChanges and ActivityInfo.CONFIG_LAYOUT_DIRECTION != 0)
    }
}
