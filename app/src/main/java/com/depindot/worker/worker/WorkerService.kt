package com.depindot.worker.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Base64
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.depindot.worker.MainActivity
import com.depindot.worker.R
import com.depindot.worker.api.RetrofitClient
import com.depindot.worker.api.SubmitResultRequest
import com.depindot.worker.data.WorkerPrefs
import com.depindot.worker.inference.InferenceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "DepinDot"

/**
 * Foreground service that runs the task loop, so the phone keeps working with
 * the screen off or the app closed. Shows a persistent notification with a
 * Stop action. Writes progress to [WorkerState] for the dashboard.
 *
 * The loop only takes tasks in the Green Zone (charging + WiFi). While in the
 * Green Zone it holds a partial wake lock so the CPU doesn't sleep between
 * tasks; outside it, the lock is released and the loop just polls.
 */
class WorkerService : Service() {

    companion object {
        private const val ACTION_STOP = "com.depindot.worker.action.STOP"
        private const val CHANNEL_ID = "depindot_worker"
        private const val NOTIFICATION_ID = 1
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L // re-armed every loop
        const val REWARD_PER_TASK = 0.08

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, WorkerService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WorkerService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loopJob: Job? = null
    private lateinit var engine: InferenceEngine
    private lateinit var wakeLock: PowerManager.WakeLock
    private lateinit var notificationManager: NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        engine = InferenceEngine(applicationContext)
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DepinDot:worker")
            .apply { setReferenceCounted(false) }
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Log.d(TAG, "Service: stop requested from notification")
            stopSelf()
            return START_NOT_STICKY
        }

        // Must be called promptly after startForegroundService()
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification("Starting…"),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            )
        } catch (e: Exception) {
            // e.g. a sticky restart while the app is in the background on Android 12+
            Log.e(TAG, "Service: could not enter foreground — ${e::class.simpleName}: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }

        if (loopJob == null) {
            Log.d(TAG, "Service: started")
            WorkerState.update { it.copy(running = true) }
            loopJob = scope.launch { runLoop() }
        }
        // If the system kills the process, restart the service and resume work
        return START_STICKY
    }

    override fun onDestroy() {
        Log.d(TAG, "Service: stopping")
        val job = loopJob
        loopJob = null
        // Let any in-flight inference finish before freeing the native model
        CoroutineScope(Dispatchers.Default).launch {
            job?.cancelAndJoin()
            engine.close()
        }
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        WorkerState.update {
            it.copy(running = false, isProcessingTask = false, lastResult = null, currentTaskId = null)
        }
        super.onDestroy()
    }

    // ── Task loop ────────────────────────────────────────────────────────────

    private suspend fun runLoop() {
        engine.warmup()
        Log.d(TAG, "Task loop: started")
        var lastNotice = ""

        while (scope.isActive) {
            val status = DeviceStatus.read(this)
            WorkerState.update { it.with(status) }

            val workerId = WorkerPrefs.getWorkerId(this)
            if (workerId == null) {
                Log.d(TAG, "Task loop: no worker_id saved — stopping service")
                stopSelf()
                return
            }

            if (!status.isInGreenZone) {
                if (wakeLock.isHeld) wakeLock.release()
                val notice = when {
                    !status.isCharging && !status.isWiFiConnected -> "Waiting: plug in and connect to WiFi"
                    !status.isCharging -> "Waiting: plug in to charge"
                    else -> "Waiting: connect to WiFi"
                }
                if (notice != lastNotice) {
                    Log.d(TAG, "Task loop: $notice")
                    notify(notice)
                    lastNotice = notice
                }
                delay(2_000)
                continue
            }

            wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS)
            lastNotice = ""
            processOneTask(workerId)
            delay(1_000) // brief pause between tasks
        }
    }

    private suspend fun processOneTask(workerId: String) {
        WorkerState.update { it.copy(isProcessingTask = true, isDemoMode = false) }
        try {
            // 1. Fetch a real task, or fall back to a demo task
            Log.d(TAG, "Task fetch: attempting (worker=$workerId)")
            val taskResp = try {
                RetrofitClient.apiService.getNextTask(workerId)
            } catch (e: Exception) {
                Log.d(TAG, "Task fetch: server unreachable — ${e::class.simpleName}: ${e.message}")
                null
            }

            val taskId: String
            val taskType: String
            val imageBytes: ByteArray
            val task = taskResp?.body()
            val isDemo = !(taskResp?.isSuccessful == true && task != null)

            if (!isDemo && task != null) {
                taskId = task.task_id
                taskType = task.model_type
                Log.d(TAG, "Task fetch: success — task_id=$taskId type=$taskType")
                imageBytes = try {
                    Base64.decode(task.task_data, Base64.DEFAULT)
                } catch (e: Exception) {
                    Log.d(TAG, "Task fetch: Base64 decode failed (${e.message}), using synthetic image")
                    syntheticImageBytes()
                }
            } else {
                Log.d(TAG, "Task fetch: no task available (HTTP ${taskResp?.code() ?: 0}) — demo mode")
                taskId = "DEMO-${System.currentTimeMillis() % 100_000}"
                taskType = "image_classification"
                imageBytes = syntheticImageBytes()
            }
            WorkerState.update {
                it.copy(currentTaskId = taskId, currentTaskType = taskType, isDemoMode = isDemo)
            }
            notify(if (isDemo) "No tasks queued — running demo inference" else "Processing task ${taskId.take(8)}…")

            // 2. On-device inference (InferenceEngine keeps it off the main thread)
            val result = engine.classify(imageBytes)
            Log.d(TAG, "Inference: done — \"${result.label}\" in ${result.inferenceTimeMs}ms")
            WorkerState.update { it.copy(lastResult = result) }

            // 3. Submit the result (real tasks only; never throws to the loop)
            if (!isDemo) {
                try {
                    val submitResp = RetrofitClient.apiService.submitResult(
                        SubmitResultRequest(task_id = taskId, worker_id = workerId, result_data = result.label)
                    )
                    if (submitResp.isSuccessful) {
                        Log.d(TAG, "Submit: accepted — result_id=${submitResp.body()?.result_id}")
                    } else {
                        Log.d(TAG, "Submit: rejected — HTTP ${submitResp.code()}")
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "Submit: failed — ${e::class.simpleName}: ${e.message}")
                }
            }

            // 4. Count the task and update earnings
            val state = WorkerState.state.value
            val tasks = state.tasksProcessed + 1
            val earnings = state.totalEarnings + REWARD_PER_TASK
            WorkerState.update { it.copy(tasksProcessed = tasks, totalEarnings = earnings) }
            Log.d(TAG, "Earnings: tasks=$tasks total=\$${String.format("%.2f", earnings)}")
            notify("$tasks task${if (tasks == 1) "" else "s"} done · \$${String.format("%.2f", earnings)} earned")

            // 5. Keep the result visible on the dashboard for a moment
            delay(4_000)
            WorkerState.update { it.copy(lastResult = null) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Task error: ${e::class.simpleName}: ${e.message}")
        } finally {
            WorkerState.update { it.copy(isProcessingTask = false) }
        }
    }

    // ── Notification ─────────────────────────────────────────────────────────

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Worker status", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Shows while DepinDot is accepting AI tasks" }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun notify(text: String) {
        notificationManager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val immutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            immutable
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, WorkerService::class.java).setAction(ACTION_STOP),
            immutable
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_worker)
            .setContentTitle("DepinDot is accepting tasks")
            .setContentText(text)
            .setContentIntent(openApp)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
