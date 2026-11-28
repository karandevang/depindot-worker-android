package com.depindot.worker.worker

import com.depindot.worker.api.EarningsDto
import com.depindot.worker.inference.InferenceResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

/** Everything the dashboard shows about the worker. */
data class WorkerUiState(
    /** True while [WorkerService] is running (the "Accept Tasks" toggle). */
    val running: Boolean = false,

    // Green Zone
    val batteryPercent: Int = 0,
    val isCharging: Boolean = false,
    val isWiFiConnected: Boolean = false,

    // Current / last task (lastResult stays visible until the next one replaces it)
    val isProcessingTask: Boolean = false,
    val currentTaskId: String? = null,
    val currentTaskType: String = "image_classification",
    val lastResult: InferenceResult? = null,

    // Earnings — always the server's ledger, never counted on the phone
    val tasksProcessed: Int = 0,       // paid tasks, all time
    val tasksLast24h: Int = 0,
    val totalEarnings: Double = 0.0,
    val earningsLast24h: Double = 0.0,
    val earningsLast7d: Double = 0.0,
    val pendingEarnings: Double = 0.0, // waiting for other phones to verify
    val pendingTasks: Int = 0,
    val rejectedTasks: Int = 0,        // didn't match the agreed answer — not paid
    val rewardPerTask: Double? = null, // null until the server has told us
) {
    val isInGreenZone: Boolean get() = isCharging && isWiFiConnected

    fun withEarnings(e: EarningsDto) = copy(
        tasksProcessed = e.paid_tasks,
        tasksLast24h = e.paid_tasks_24h,
        totalEarnings = e.total,
        earningsLast24h = e.last_24h,
        earningsLast7d = e.last_7d,
        pendingEarnings = e.pending,
        pendingTasks = e.pending_tasks,
        rejectedTasks = e.rejected_tasks,
        rewardPerTask = e.reward_per_task,
    )
}

/**
 * Process-wide worker state. [WorkerService] writes it; the dashboard collects it.
 * Living outside any Activity means it survives rotation and the app being
 * closed and reopened while the service keeps running.
 */
object WorkerState {
    private val _state = MutableStateFlow(WorkerUiState())
    val state: StateFlow<WorkerUiState> = _state.asStateFlow()

    fun update(transform: (WorkerUiState) -> WorkerUiState) = _state.update(transform)
}

/**
 * "$0.08", or more decimals for sub-cent amounts ("$0.0015") so small rewards
 * don't display as $0.00.
 */
fun formatUsd(amount: Double): String {
    val abs = kotlin.math.abs(amount)
    val decimals = when {
        abs == 0.0 || abs >= 0.01 -> 2
        abs >= 0.0001 -> 4
        else -> 6
    }
    return "$" + String.format(Locale.US, "%.${decimals}f", amount)
}
