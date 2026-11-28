package com.depindot.worker.api

import com.depindot.worker.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object RetrofitClient {

    // Set per machine in local.properties: depindot.serverUrl=http://<laptop-ip>:8080/
    // Defaults to http://10.0.2.2:8080/ (the emulator's alias for the host).
    val BASE_URL: String = BuildConfig.SERVER_URL

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        // Task payloads are Base64 images; logging full bodies floods logcat.
        level = HttpLoggingInterceptor.Level.BASIC
    }

    private val okHttpClient = OkHttpClient.Builder()
        .addInterceptor(loggingInterceptor)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val retrofit = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    val apiService: ApiService = retrofit.create(ApiService::class.java)
}