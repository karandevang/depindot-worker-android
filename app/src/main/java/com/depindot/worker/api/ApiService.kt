package com.depindot.worker.api

import retrofit2.Response
import retrofit2.http.*

// Request/Response Models
data class RegisterRequest(
    val device_id: String
)

data class RegisterResponse(
    val worker_id: String,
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
    val message: String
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
}