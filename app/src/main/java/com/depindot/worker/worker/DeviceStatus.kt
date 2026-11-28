package com.depindot.worker.worker

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager

/** Snapshot of the conditions that decide whether the device is in the Green Zone. */
data class DeviceStatus(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val isWiFiConnected: Boolean,
) {
    val isInGreenZone: Boolean get() = isCharging && isWiFiConnected

    companion object {
        fun read(context: Context): DeviceStatus {
            // Sticky broadcast: returns the latest battery state without registering a receiver
            val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            return DeviceStatus(
                batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else 0,
                isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL,
                isWiFiConnected = isConnectedToWiFi(context),
            )
        }
    }
}

/** Copies a [DeviceStatus] reading into the shared UI state. */
fun WorkerUiState.with(status: DeviceStatus) = copy(
    batteryPercent = status.batteryPercent,
    isCharging = status.isCharging,
    isWiFiConnected = status.isWiFiConnected,
)

fun isConnectedToWiFi(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}
