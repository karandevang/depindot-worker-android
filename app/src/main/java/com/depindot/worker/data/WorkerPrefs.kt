package com.depindot.worker.data

import android.content.Context

/**
 * Stores this device's identity in SharedPreferences ("DepinDot").
 *
 * - device_id: generated once (DPN-XXXXXXXXX) and kept for the life of the install,
 *   so re-registering returns the same worker on the backend.
 * - worker_id: the UUID the backend returns from POST /api/worker/register.
 *   Present = registered; cleared on logout.
 */
object WorkerPrefs {
    private const val PREFS = "DepinDot"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_WORKER_ID = "worker_id"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getOrCreateDeviceId(context: Context): String {
        prefs(context).getString(KEY_DEVICE_ID, null)?.let { return it }
        val id = "DPN-" + List(9) { ('A'..'Z').random() }.joinToString("")
        prefs(context).edit().putString(KEY_DEVICE_ID, id).apply()
        return id
    }

    fun getWorkerId(context: Context): String? =
        prefs(context).getString(KEY_WORKER_ID, null)

    fun saveWorkerId(context: Context, workerId: String) {
        prefs(context).edit().putString(KEY_WORKER_ID, workerId).apply()
    }

    fun clearWorkerId(context: Context) {
        prefs(context).edit().remove(KEY_WORKER_ID).apply()
    }
}
