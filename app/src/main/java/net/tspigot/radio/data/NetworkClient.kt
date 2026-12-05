package net.tspigot.radio.data

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

internal object NetworkClient {
    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()
}
