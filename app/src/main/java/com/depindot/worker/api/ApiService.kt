package com.depindot.worker.api

import retrofit2.Response
import retrofit2.http.*

// Request/Response Models
data class RegisterRequest(
    val device_id: String
)

data class RegisterResponse(
    val worker_id: String,
    /** Secret for "Authorization: Bearer"; returned only by register. */
    val worker_token: String?,
    val device_id: String,
    val reputation_score: Int,
    val message: String
)

data class TaskResponse(
    val task_id: String,
    val task_data: String,
    val model_type: String,
    val message: String
)

data class SubmitResultRequest(
    val task_id: String,
    val worker_id: String,
    val result_data: String
)

data class SubmitResultResponse(
    val result_id: String,
    val task_id: String,
    val worker_id: String,
    val results_count: Int,
    val required: Int,
    val message: String,
    val reward: Double? = null,           // offered for this result, USD (paid once verified correct)
    val verification: String? = null,     // pending | correct | incorrect | unresolved
    val earnings: EarningsDto? = null     // worker's updated totals
)

/** Server-side earnings ledger (USD). Same block in submit-result and worker stats. */
data class EarningsDto(
    val total: Double,                  // verified correct results only
    val pending: Double = 0.0,          // waiting for other workers to verify
    val pending_tasks: Int = 0,
    val rejected_tasks: Int = 0,        // didn't match the agreed answer
    val last_24h: Double,
    val last_7d: Double,
    val paid_tasks: Int,
    val paid_tasks_24h: Int,
    val reward_per_task: Double,
    val currency: String = "USD"
)

data class WorkerStatsResponse(
    val worker_id: String,
    val earnings: EarningsDto? = null
)

// API Interface
interface ApiService {

    @POST("api/worker/register")
    suspend fun registerWorker(
        @Body request: RegisterRequest
    ): Response<RegisterResponse>

    @GET("api/worker/next-task")
    suspend fun getNextTask(
        @Query("worker_id") workerId: String,
        // Only ask for task types InferenceEngine can run
        @Query("model_types") modelTypes: String = "image_classification"
    ): Response<TaskResponse>

    @POST("api/worker/submit-result")
    suspend fun submitResult(
        @Body request: SubmitResultRequest
    ): Response<SubmitResultResponse>

    @GET("api/worker/{id}/stats")
    suspend fun getWorkerStats(
        @Path("id") workerId: String
    ): Response<WorkerStatsResponse>
}