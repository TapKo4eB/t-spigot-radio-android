package net.tspigot.radio

import android.os.Build

object AppConfig {
    val androidVersion: String = Build.VERSION.RELEASE
    val userAgent = "tSpigotRadioAndroid/${BuildConfig.VERSION_NAME} (Android $androidVersion) (https://github.com/TapKo4eB/t-spigot-radio-android)"
    const val songApiUserAgent =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
}