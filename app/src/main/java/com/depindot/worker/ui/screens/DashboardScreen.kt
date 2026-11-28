package com.depindot.worker.ui.screens

import android.content.Context
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.util.Base64
import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import com.depindot.worker.api.RetrofitClient
import com.depindot.worker.api.SubmitResultRequest
import com.depindot.worker.inference.InferenceEngine
import com.depindot.worker.inference.InferenceResult
import com.depindot.worker.inference.createSyntheticBitmap
import com.depindot.worker.ui.components.glowEffect
import com.depindot.worker.ui.theme.DepinDotColors
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream

private const val TAG = "DepinDot"

// ─── Screen ──────────────────────────────────────────────────────────────────

@Composable
fun DashboardScreen(onLogout: () -> Unit) {
    val context = LocalContext.current

    // Core state
    var acceptingTasks    by remember { mutableStateOf(false) }
    var tasksProcessed    by remember { mutableStateOf(0) }
    var totalEarnings     by remember { mutableStateOf(0.0) }
    var isProcessingTask  by remember { mutableStateOf(false) }
    var currentTaskId     by remember { mutableStateOf<String?>(null) }

    // Inference result state
    var lastResult        by remember { mutableStateOf<InferenceResult?>(null) }
    var currentTaskType   by remember { mutableStateOf("image_classification") }
    var isDemoMode        by remember { mutableStateOf(false) }

    // Green Zone
    var batteryPercent    by remember { mutableStateOf(0) }
    var isCharging        by remember { mutableStateOf(false) }
    var isWiFiConnected   by remember { mutableStateOf(false) }

    val workerId = remember {
        context.getSharedPreferences("DepinDot", Context.MODE_PRIVATE)
            .getString("worker_id", null) ?: "UNKNOWN"
    }

    // InferenceEngine lifecycle tied to this composable
    val inferenceEngine = remember { InferenceEngine(context) }
    DisposableEffect(Unit) {
        onDispose { inferenceEngine.close() }
    }

    // Pre-load the TFLite model on IO as soon as the screen appears so the
    // first task dispatch has zero model-loading latency.
    LaunchedEffect(Unit) {
        Log.d(TAG, "Dashboard ready — pre-loading TFLite model")
        inferenceEngine.warmup()
        Log.d(TAG, "TFLite model warm, ready to accept tasks")
    }

    // ── Green Zone polling ────────────────────────────────────────────────────
    LaunchedEffect(Unit) {
        while (true) {
            val batteryStatus = context.registerReceiver(
                null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            val level = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            batteryPercent = if (level >= 0 && scale > 0) (level * 100 / scale) else 0

            val status = batteryStatus?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL

            isWiFiConnected = isConnectedToWiFi(context)
            delay(2000)
        }
    }

    // ── Task processing loop ──────────────────────────────────────────────────
    LaunchedEffect(acceptingTasks) {
        if (acceptingTasks) {
            Log.d(TAG, "Task loop: started (worker=$workerId)")
        } else {
            Log.d(TAG, "Task loop: stopped")
        }

        while (acceptingTasks) {
            if (isCharging && isWiFiConnected && !isProcessingTask) {
                isProcessingTask = true
                isDemoMode = false

                try {
                    // 1. Try to fetch a real task from the server
                    Log.d(TAG, "Task fetch: attempting (worker=$workerId)")
                    val taskResp = try {
                        RetrofitClient.apiService.getNextTask(workerId)
                    } catch (e: Exception) {
                        Log.d(TAG, "Task fetch: server unreachable — ${e::class.simpleName}: ${e.message}")
                        null
                    }

                    val taskId: String
                    val imageBytes: ByteArray

                    if (taskResp?.isSuccessful == true && taskResp.body() != null) {
                        val task = taskResp.body()!!
                        taskId = task.task_id
                        currentTaskId = taskId
                        currentTaskType = task.model_type
                        Log.d(TAG, "Task fetch: success — task_id=$taskId type=${task.model_type}")

                        // task_data is Base64-encoded image bytes from the server
                        imageBytes = try {
                            Base64.decode(task.task_data, Base64.DEFAULT).also {
                                Log.d(TAG, "Task fetch: decoded ${it.size} bytes of image data")
                            }
                        } catch (e: Exception) {
                            Log.d(TAG, "Task fetch: Base64 decode failed (${e.message}), using synthetic image")
                            syntheticImageBytes()
                        }
                    } else {
                        val code = taskResp?.code() ?: 0
                        Log.d(TAG, "Task fetch: no task available (HTTP $code) — switching to demo mode")
                        isDemoMode = true
                        taskId = "DEMO-${System.currentTimeMillis() % 100_000}"
                        currentTaskId = taskId
                        currentTaskType = "image_classification"
                        imageBytes = syntheticImageBytes()
                        Log.d(TAG, "Task fetch: demo task_id=$taskId, synthetic image ready")
                    }

                    // 2. Run TFLite inference (model loading: IO, inference: Default — never blocks UI)
                    Log.d(TAG, "Inference: starting for task=$taskId")
                    val result = inferenceEngine.classify(imageBytes)
                    Log.d(TAG, "Inference: done — \"${result.label}\" ${(result.confidence * 100).toInt()}% in ${result.inferenceTimeMs}ms")
                    lastResult = result

                    // 3. Submit result to server (best-effort; never throws to the outer loop)
                    if (!isDemoMode) {
                        Log.d(TAG, "Submit: attempting task=$taskId result=\"${result.label}\"")
                        try {
                            val submitResp = RetrofitClient.apiService.submitResult(
                                SubmitResultRequest(
                                    task_id = taskId,
                                    worker_id = workerId,
                                    result_data = result.label
                                )
                            )
                            if (submitResp.isSuccessful) {
                                Log.d(TAG, "Submit: accepted — result_id=${submitResp.body()?.result_id}")
                            } else {
                                Log.d(TAG, "Submit: rejected — HTTP ${submitResp.code()}")
                            }
                        } catch (e: Exception) {
                            Log.d(TAG, "Submit: failed — ${e::class.simpleName}: ${e.message}")
                        }
                    } else {
                        Log.d(TAG, "Submit: skipped (demo mode)")
                    }

                    // 4. Count the task and update earnings
                    tasksProcessed++
                    totalEarnings += 0.08
                    Log.d(TAG, "Earnings: tasks=$tasksProcessed total=\$${String.format("%.2f", totalEarnings)}")

                    // 5. Keep the result visible for 4 seconds
                    delay(4_000)
                    lastResult = null

                } catch (e: Exception) {
                    Log.e(TAG, "Task error: ${e::class.simpleName}: ${e.message}")
                } finally {
                    isProcessingTask = false
                }

                delay(1_000) // brief pause between tasks
            } else {
                if (!isCharging)      Log.d(TAG, "Task loop: waiting — not charging")
                if (!isWiFiConnected) Log.d(TAG, "Task loop: waiting — no WiFi")
                delay(2_000)
            }
        }

        // Clean up when toggle is turned off
        isProcessingTask = false
        lastResult = null
    }

    val isInGreenZone = isCharging && isWiFiConnected

    // ── UI ────────────────────────────────────────────────────────────────────
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DepinDotColors.Black)
            .padding(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "DepinDot Worker",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = DepinDotColors.White
                    )
                    Text(
                        text = "DPN-${workerId.take(8).uppercase()}",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = DepinDotColors.Gray500,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            brush = Brush.linearGradient(
                                colors = listOf(DepinDotColors.NeumorphLight, DepinDotColors.NeumorphDark)
                            )
                        )
                        .glowEffect(DepinDotColors.NeonGreen, alpha = 0.15f),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.FlashOn,
                        contentDescription = null,
                        tint = DepinDotColors.NeonGreen,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            GreenZoneCard(batteryPercent, isCharging, isWiFiConnected)

            AcceptTasksToggle(
                acceptingTasks = acceptingTasks,
                isInGreenZone = isInGreenZone,
                onToggle = { acceptingTasks = it }
            )

            // Task card — visible while processing or while showing a result
            AnimatedVisibility(
                visible = acceptingTasks && (isProcessingTask || lastResult != null),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                TaskProcessingCard(
                    taskId = currentTaskId,
                    taskType = currentTaskType,
                    inferenceResult = lastResult,
                    isDemoMode = isDemoMode
                )
            }

            Text(
                text = "Earnings",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = DepinDotColors.White
            )

            EarningsStats(
                todayEarnings = totalEarnings,
                weekEarnings = totalEarnings * 7,
                activeTime = "${tasksProcessed / 10}h ${(tasksProcessed % 10) * 6}m"
            )

            TotalEarningsSummary(tasksProcessed, totalEarnings.toFloat())

            OutlinedButton(
                onClick = onLogout,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = DepinDotColors.InsetDark,
                    contentColor = DepinDotColors.Gray400
                )
            ) {
                Icon(Icons.Default.Logout, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Logout", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

// ─── Helpers ─────────────────────────────────────────────────────────────────

fun isConnectedToWiFi(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}

/** Encodes a synthetic bitmap to JPEG bytes for demo inference. */
fun syntheticImageBytes(): ByteArray {
    val bmp = createSyntheticBitmap()
    val stream = ByteArrayOutputStream()
    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, stream)
    return stream.toByteArray()
}

// ─── Components ──────────────────────────────────────────────────────────────

@Composable
fun GreenZoneCard(batteryPercent: Int, isCharging: Boolean, isWiFiConnected: Boolean) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.5f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1000), RepeatMode.Reverse),
        label = "alpha"
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = DepinDotColors.NeumorphLight,
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(DepinDotColors.NeonGreen.copy(alpha = alpha))
                        .glowEffect(DepinDotColors.NeonGreen, alpha = 0.6f, blurRadius = 8.dp)
                )
                Text("Green Zone", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = DepinDotColors.NeonGreen)
            }
            Spacer(modifier = Modifier.height(20.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                MetricItem(Icons.Default.BatteryFull, "$batteryPercent%", "Battery")
                MetricItem(Icons.Default.Wifi, if (isWiFiConnected) "Fast" else "No WiFi", "Connection")
                MetricItem(Icons.Default.Monitor, "Active", "Screen")
            }
        }
    }
}

@Composable
fun MetricItem(icon: ImageVector, value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(modifier = Modifier.size(80.dp), shape = RoundedCornerShape(16.dp), color = DepinDotColors.InsetDark, shadowElevation = 4.dp) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = DepinDotColors.NeonGreen, modifier = Modifier.size(28.dp))
            }
        }
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = DepinDotColors.White)
        Text(label, fontSize = 12.sp, color = DepinDotColors.Gray500)
    }
}

@Composable
fun AcceptTasksToggle(acceptingTasks: Boolean, isInGreenZone: Boolean, onToggle: (Boolean) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = DepinDotColors.NeumorphLight,
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(28.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Accept Tasks", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = DepinDotColors.White)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when {
                        !acceptingTasks  -> "Start accepting tasks to earn"
                        !isInGreenZone   -> "Waiting for Green Zone (charging + WiFi)"
                        else             -> "Your device is actively earning"
                    },
                    fontSize = 14.sp, color = DepinDotColors.Gray400
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            CustomSwitch(checked = acceptingTasks, onCheckedChange = onToggle)
        }
    }
}

@Composable
fun CustomSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 36.dp else 4.dp,
        animationSpec = tween(300), label = "thumb"
    )
    Box(
        modifier = Modifier
            .width(68.dp).height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (checked) Brush.linearGradient(colors = listOf(DepinDotColors.NeonGreen, DepinDotColors.NeonGreenDark))
                else Brush.linearGradient(colors = listOf(DepinDotColors.InsetDark, DepinDotColors.InsetLight))
            )
            .glowEffect(
                glowColor = if (checked) DepinDotColors.NeonGreen else DepinDotColors.Black,
                alpha = if (checked) 0.5f else 0f
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset).size(28.dp)
                .clip(CircleShape)
                .background(if (checked) DepinDotColors.SwitchThumbWhite else DepinDotColors.SwitchThumbLight)
        ) {
            Switch(
                checked = checked, onCheckedChange = onCheckedChange,
                modifier = Modifier.size(28.dp).offset(x = -thumbOffset),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = androidx.compose.ui.graphics.Color.Transparent,
                    uncheckedThumbColor = androidx.compose.ui.graphics.Color.Transparent,
                    checkedTrackColor = androidx.compose.ui.graphics.Color.Transparent,
                    uncheckedTrackColor = androidx.compose.ui.graphics.Color.Transparent
                )
            )
        }
    }
}

/**
 * Shows the live inference task card.
 *
 * While [inferenceResult] is null the animated progress bar runs (inference in flight).
 * Once [inferenceResult] is set the result label + confidence + timing are shown.
 */
@Composable
fun TaskProcessingCard(
    taskId: String?,
    taskType: String,
    inferenceResult: InferenceResult?,
    isDemoMode: Boolean
) {
    val infiniteTransition = rememberInfiniteTransition(label = "progress")
    val progress by infiniteTransition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing), RepeatMode.Restart),
        label = "progress"
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = DepinDotColors.InsetDark,
        shadowElevation = 4.dp
    ) {
        Column(modifier = Modifier.padding(24.dp)) {

            // Header row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Processing Task", fontSize = 14.sp, color = DepinDotColors.Gray400)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isDemoMode) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = DepinDotColors.NeonGreen.copy(alpha = 0.15f)
                        ) {
                            Text(
                                text = "DEMO",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = DepinDotColors.NeonGreen,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = "ACTIVE",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = DepinDotColors.NeonGreen
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            TaskDetailRow("Task ID", "#${taskId?.take(8)?.uppercase() ?: "--------"}")
            Spacer(modifier = Modifier.height(12.dp))
            TaskDetailRow(
                "Type",
                taskType.replace("_", " ").split(" ")
                    .joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
            )
            Spacer(modifier = Modifier.height(12.dp))
            TaskDetailRow("Reward", "+\$0.08", isReward = true)

            Spacer(modifier = Modifier.height(20.dp))

            // Inference result panel — animates in when inference completes
            AnimatedVisibility(
                visible = inferenceResult != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                inferenceResult?.let { result ->
                    Column {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = DepinDotColors.NeonGreen.copy(alpha = 0.08f)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = result.label,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = DepinDotColors.NeonGreen,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${(result.confidence * 100).toInt()}%",
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = DepinDotColors.NeonGreen
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${result.inferenceTimeMs}ms · MobileNetV3-Small · on-device",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = DepinDotColors.Gray500
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }

            // Progress bar: animates while inference runs, fills solid when done
            Box(
                modifier = Modifier
                    .fillMaxWidth().height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(DepinDotColors.Gray800)
            ) {
                val barFraction = if (inferenceResult != null) 1f else progress
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(barFraction)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(DepinDotColors.NeonGreen, DepinDotColors.NeonGreenDark)
                            )
                        )
                        .glowEffect(DepinDotColors.NeonGreen, alpha = 0.3f, blurRadius = 6.dp)
                )
            }
        }
    }
}

@Composable
fun TaskDetailRow(label: String, value: String, isReward: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 14.sp, color = DepinDotColors.Gray400)
        Text(
            text = value,
            fontSize = 14.sp,
            fontFamily = if (label == "Task ID") FontFamily.Monospace else FontFamily.Default,
            fontWeight = if (isReward) FontWeight.Bold else FontWeight.Normal,
            color = if (isReward) DepinDotColors.NeonGreen else DepinDotColors.White
        )
    }
}

@Composable
fun EarningsStats(todayEarnings: Double, weekEarnings: Double, activeTime: String) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        EarningStatCard(Icons.Default.AttachMoney, "Today", "${"%.2f".format(todayEarnings)}", "+8.2%")
        EarningStatCard(Icons.Default.TrendingUp, "This Week", "${"%.2f".format(weekEarnings)}", "+15.3%")
        EarningStatCard(Icons.Default.Schedule, "Active Time", activeTime, null)
    }
}

@Composable
fun EarningStatCard(icon: ImageVector, label: String, value: String, change: String?) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = DepinDotColors.NeumorphLight,
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(modifier = Modifier.size(48.dp), shape = RoundedCornerShape(12.dp), color = DepinDotColors.InsetDark) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = DepinDotColors.NeonGreen, modifier = Modifier.size(20.dp))
                    }
                }
                Column {
                    Text(label, fontSize = 14.sp, color = DepinDotColors.Gray400)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = DepinDotColors.White)
                }
            }
            if (change != null) {
                Text(change, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = DepinDotColors.NeonGreen)
            }
        }
    }
}

@Composable
fun TotalEarningsSummary(tasksProcessed: Int, earnings: Float) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = DepinDotColors.NeumorphLight,
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Total Tasks Processed", fontSize = 14.sp, color = DepinDotColors.Gray400)
            Spacer(modifier = Modifier.height(8.dp))
            Text(tasksProcessed.toString(), fontSize = 48.sp, fontWeight = FontWeight.Bold, color = DepinDotColors.White)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "\$${String.format("%.2f", earnings)} Earned",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = DepinDotColors.NeonGreen
            )
        }
    }
}
