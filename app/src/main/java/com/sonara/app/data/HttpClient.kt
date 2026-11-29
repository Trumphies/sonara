package com.sonara.app.data

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object SonaraHttp {
    fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}
