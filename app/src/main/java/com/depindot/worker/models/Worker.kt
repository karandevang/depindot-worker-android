package com.depindot.worker.models

data class RegisterRequest(
    val device_id: String
)

data class RegisterResponse(
    val worker_id: String,
    val device_id: String,
    val reputation_score: Int,
    val is_flagged: Boolean,
    val message: String
)