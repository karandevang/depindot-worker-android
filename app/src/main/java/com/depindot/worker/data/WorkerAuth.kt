package com.depindot.worker.data

import android.content.Context
import android.util.Log
import com.depindot.worker.api.RegisterRequest
import com.depindot.worker.api.RetrofitClient

private const val TAG = "DepinDot"

/** Registration and token handling shared by the registration screen and the service. */
object WorkerAuth {

    sealed class Outcome {
        data class Registered(val workerId: String) : Outcome()
        /** Server reachable but refused (HTTP code), e.g. 409 device taken. */
        data class Rejected(val code: Int) : Outcome()
        data class Unreachable(val error: Exception) : Outcome()
    }

    /**
     * Registers this device and saves the worker ID and token. If the server
     * says the device ID is already registered under a token we don't have
     * (409), picks a fresh device ID and tries once more.
     */
    suspend fun register(context: Context): Outcome {
        var deviceId = WorkerPrefs.getOrCreateDeviceId(context)
        repeat(2) { attempt ->
            val resp = try {
                RetrofitClient.apiService.registerWorker(RegisterRequest(deviceId))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "Register: failed ${e::class.simpleName}: ${e.message}")
                return Outcome.Unreachable(e)
            }
            val body = resp.body()
            if (resp.isSuccessful && body != null && !body.worker_token.isNullOrBlank()) {
                WorkerPrefs.saveCredentials(context, body.worker_id, body.worker_token)
                Log.d(TAG, "Register: success worker_id=${body.worker_id} (HTTP ${resp.code()})")
                return Outcome.Registered(body.worker_id)
            }
            if (resp.code() == 409 && attempt == 0) {
                Log.d(TAG, "Register: device_id $deviceId already registered elsewhere — using a new one")
                deviceId = WorkerPrefs.newDeviceId(context)
            } else {
                Log.d(TAG, "Register: rejected HTTP ${resp.code()}")
                return Outcome.Rejected(resp.code())
            }
        }
        return Outcome.Rejected(409)
    }

    /**
     * Installs from before worker tokens have a worker ID but no token. Re-register
     * once to get one (the server allows this for workers that never had a token).
     * Returns true if we hold a token afterwards.
     */
    suspend fun ensureToken(context: Context): Boolean {
        if (WorkerPrefs.getToken(context) != null) return true
        if (WorkerPrefs.getWorkerId(context) == null) return false
        Log.d(TAG, "Auth: saved worker has no token yet — re-registering to get one")
        return when (val outcome = register(context)) {
            is Outcome.Registered -> true
            is Outcome.Rejected -> {
                // The old worker can't be recovered; start fresh on next registration
                WorkerPrefs.clearCredentials(context)
                false
            }
            is Outcome.Unreachable -> false.also { Log.d(TAG, "Auth: will retry token upgrade (${outcome.error.message})") }
        }
    }
}
