package com.depindot.worker.worker

import com.depindot.worker.inference.InferenceResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Everything the dashboard shows about the worker. */
data class WorkerUiState(
    /** True while [WorkerService] is running (the "Accept Tasks" toggle). */
    val running: Boolean = false,

    // Green Zone
    val batteryPercent: Int = 0,
    val isCharging: Boolean = false,
    val isWiFiConnected: Boolean = false,

    // Current task
    val isProcessingTask: Boolean = false,
    val currentTaskId: String? = null,
    val currentTaskType: String = "image_classification",
    val lastResult: InferenceResult? = null,
    val isDemoMode: Boolean = false,

    // Session totals
    val tasksProcessed: Int = 0,
    val totalEarnings: Double = 0.0,
) {
    val isInGreenZone: Boolean get() = isCharging && isWiFiConnected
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
