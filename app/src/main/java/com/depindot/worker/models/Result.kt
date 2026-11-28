package com.depindot.worker.models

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