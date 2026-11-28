package com.depindot.worker.models

data class Task(
    val task_id: String,
    val task_data: String,
    val model_type: String
)

data class TaskResponse(
    val task_id: String,
    val task_data: String,
    val model_type: String,
    val message: String
)