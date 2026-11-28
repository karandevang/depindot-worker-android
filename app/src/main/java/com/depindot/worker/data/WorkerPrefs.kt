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
    private const val KEY_WORKER_TOKEN = "worker_token"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getOrCreateDeviceId(context: Context): String {
        prefs(context).getString(KEY_DEVICE_ID, null)?.let { return it }
        return newDeviceId(context)
    }

    /**
     * Replaces the device ID. Used when the backend already has this device
     * registered under a token we no longer hold (e.g. app data restored).
     */
    fun newDeviceId(context: Context): String {
        val id = "DPN-" + List(9) { ('A'..'Z').random() }.joinToString("")
        prefs(context).edit().putString(KEY_DEVICE_ID, id).apply()
        return id
    }

    /**
     * Secret sent as "Authorization: Bearer" on every worker call. Issued once
     * by POST /api/worker/register; the server only keeps a hash of it.
     */
    fun getToken(context: Context): String? =
        prefs(context).getString(KEY_WORKER_TOKEN, null)

    fun saveCredentials(context: Context, workerId: String, token: String) {
        prefs(context).edit()
            .putString(KEY_WORKER_ID, workerId)
            .putString(KEY_WORKER_TOKEN, token)
            .apply()
        com.depindot.worker.api.RetrofitClient.workerToken = token
    }

    /**
     * Logout: leave the dashboard but keep the token, so registering again sends
     * it and gets the same worker (and its earnings) back. There are no user
     * accounts yet, so deleting the token would lose the worker for good.
     */
    fun signOut(context: Context) {
        prefs(context).edit().remove(KEY_WORKER_ID).apply()
    }

    /** The server rejected our token: forget it entirely. Keeps device_id. */
    fun clearCredentials(context: Context) {
        prefs(context).edit().remove(KEY_WORKER_ID).remove(KEY_WORKER_TOKEN).apply()
        com.depindot.worker.api.RetrofitClient.workerToken = null
    }

    fun getWorkerId(context: Context): String? =
        prefs(context).getString(KEY_WORKER_ID, null)

}
