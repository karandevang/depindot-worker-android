package com.depindot.worker

import android.app.Application
import com.depindot.worker.api.RetrofitClient
import com.depindot.worker.data.WorkerPrefs

/**
 * Loads the worker token into the HTTP client at process start, so every
 * request is authenticated — including when Android restarts WorkerService
 * on its own with no Activity running.
 */
class DepinDotApp : Application() {
    override fun onCreate() {
        super.onCreate()
        RetrofitClient.workerToken = WorkerPrefs.getToken(this)
    }
}
