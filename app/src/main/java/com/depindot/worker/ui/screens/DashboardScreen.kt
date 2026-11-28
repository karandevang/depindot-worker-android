package com.depindot.worker.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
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
import androidx.core.content.ContextCompat
import com.depindot.worker.api.RetrofitClient
import com.depindot.worker.data.WorkerAuth
import com.depindot.worker.data.WorkerPrefs
import com.depindot.worker.inference.InferenceResult
import com.depindot.worker.ui.components.glowEffect
import com.depindot.worker.ui.theme.DepinDotColors
import com.depindot.worker.worker.DeviceStatus
import com.depindot.worker.worker.WorkerService
import com.depindot.worker.worker.WorkerState
import com.depindot.worker.worker.formatUsd
import com.depindot.worker.worker.with
import kotlinx.coroutines.delay

// ─── Screen ──────────────────────────────────────────────────────────────────

/**
 * Shows the worker's state and starts/stops [WorkerService]. The task loop itself
 * runs in the service, so it keeps going with the screen off or the app closed;
 * this screen only observes [WorkerState].
 */
@Composable
fun DashboardScreen(onLogout: () -> Unit) {
    val context = LocalContext.current
    val state by WorkerState.state.collectAsState()

    val workerId = remember { WorkerPrefs.getWorkerId(context) ?: "UNKNOWN" }

    // Android 13+: ask to show the status notification, then start either way
    // (the service still runs if the user says no; the notification is just hidden).
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { WorkerService.start(context) }

    fun startWorker() {
        val needsAsk = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsAsk) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else WorkerService.start(context)
    }

    // Keep the Green Zone card live even while the service is stopped
    // (when it runs, the service updates the same fields).
    LaunchedEffect(Unit) {
        while (true) {
            WorkerState.update { it.with(DeviceStatus.read(context)) }
            delay(2_000)
        }
    }

    // Load earnings from the server's ledger on open, even when the worker is
    // stopped (while it runs, each accepted submit refreshes them).
    LaunchedEffect(workerId) {
        try {
            // Older installs have no token yet; stats need one
            if (!WorkerAuth.ensureToken(context)) return@LaunchedEffect
            RetrofitClient.apiService.getWorkerStats(workerId).body()?.earnings
                ?.let { e -> WorkerState.update { it.withEarnings(e) } }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.d("DepinDot", "Dashboard: earnings load failed — ${e.message}")
        }
    }

    val acceptingTasks = state.running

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

            GreenZoneCard(state.batteryPercent, state.isCharging, state.isWiFiConnected)

            AcceptTasksToggle(
                acceptingTasks = acceptingTasks,
                isInGreenZone = state.isInGreenZone,
                onToggle = { on -> if (on) startWorker() else WorkerService.stop(context) }
            )

            // Task card — visible while processing or while showing a result
            AnimatedVisibility(
                visible = acceptingTasks && (state.isProcessingTask || state.lastResult != null),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                TaskProcessingCard(
                    taskId = state.currentTaskId,
                    taskType = state.currentTaskType,
                    inferenceResult = state.lastResult,
                    rewardPerTask = state.rewardPerTask
                )
            }

            Text(
                text = "Earnings",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = DepinDotColors.White
            )

            // All figures come from the server's ledger (see WorkerState.withEarnings)
            EarningsStats(
                last24h = state.earningsLast24h,
                last7d = state.earningsLast7d,
                tasksLast24h = state.tasksLast24h,
                pending = state.pendingEarnings,
                pendingTasks = state.pendingTasks,
                rejectedTasks = state.rejectedTasks
            )

            TotalEarningsSummary(state.tasksProcessed, state.totalEarnings)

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
    rewardPerTask: Double?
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
            TaskDetailRow("Reward", rewardPerTask?.let { "+${formatUsd(it)}" } ?: "--", isReward = true)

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
                                // Runners-up from the top-3 probabilities
                                result.top.drop(1).forEach { alt ->
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(alt.label, fontSize = 13.sp, color = DepinDotColors.Gray300, modifier = Modifier.weight(1f))
                                        Text(
                                            "${(alt.score * 100).toInt()}%",
                                            fontSize = 13.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = DepinDotColors.Gray400
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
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
fun EarningsStats(
    last24h: Double,
    last7d: Double,
    tasksLast24h: Int,
    pending: Double,
    pendingTasks: Int,
    rejectedTasks: Int
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        EarningStatCard(Icons.Default.AttachMoney, "Last 24 hours", formatUsd(last24h), null)
        EarningStatCard(Icons.AutoMirrored.Filled.TrendingUp, "Last 7 days", formatUsd(last7d), null)
        EarningStatCard(Icons.Default.TaskAlt, "Paid tasks (24h)", tasksLast24h.toString(), null)
        // Paid only once other phones agree with the answer
        EarningStatCard(
            Icons.Default.HourglassTop, "Pending verification", formatUsd(pending),
            "$pendingTasks task${if (pendingTasks == 1) "" else "s"}"
        )
        if (rejectedTasks > 0) {
            EarningStatCard(Icons.Default.Close, "Not paid (didn't match)", rejectedTasks.toString(), null)
        }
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
fun TotalEarningsSummary(tasksProcessed: Int, earnings: Double) {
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
            Text("Total Paid Tasks", fontSize = 14.sp, color = DepinDotColors.Gray400)
            Spacer(modifier = Modifier.height(8.dp))
            Text(tasksProcessed.toString(), fontSize = 48.sp, fontWeight = FontWeight.Bold, color = DepinDotColors.White)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${formatUsd(earnings)} Earned",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = DepinDotColors.NeonGreen
            )
        }
    }
}
