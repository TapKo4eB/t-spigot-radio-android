package net.tspigot.radio

import android.os.Build

object AppConfig {
    val androidVersion: String = Build.VERSION.RELEASE
    val userAgent = "tSpigotRadioAndroid/${BuildConfig.VERSION_NAME} (Android $androidVersion) (https://github.com/TapKo4eB/t-spigot-radio-android)"
}