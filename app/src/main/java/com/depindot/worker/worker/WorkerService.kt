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
import com.depindot.worker.data.WorkerAuth
import com.depindot.worker.data.WorkerPrefs
import com.depindot.worker.inference.InferenceEngine
import com.depindot.worker.inference.resultJson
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
        private const val ALERT_NOTIFICATION_ID = 2
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L // re-armed every loop
        private const val MIN_IDLE_BACKOFF_MS = 2_000L
        private const val MAX_IDLE_BACKOFF_MS = 30_000L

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
        var earningsLoaded = false

        while (scope.isActive) {
            val status = DeviceStatus.read(this)
            WorkerState.update { it.with(status) }

            val workerId = WorkerPrefs.getWorkerId(this)
            if (workerId == null) {
                Log.d(TAG, "Task loop: no worker_id saved — stopping service")
                stopSelf()
                return
            }

            // Every worker call needs a token. Installs from before tokens get one here.
            if (!WorkerAuth.ensureToken(this)) {
                if (WorkerPrefs.getWorkerId(this) == null) {
                    stopWithAlert("Please open DepinDot and register again")
                    return
                }
                notify("Can't reach the server — retrying")
                delay(idleBackoffMs)
                idleBackoffMs = (idleBackoffMs * 2).coerceAtMost(MAX_IDLE_BACKOFF_MS)
                continue
            }
            if (!earningsLoaded) earningsLoaded = refreshEarnings(workerId)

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
            when (processOneTask(workerId)) {
                // Work available: go straight to the next task, no pause
                Outcome.WORKED -> idleBackoffMs = MIN_IDLE_BACKOFF_MS
                // Nothing to do (or server down): wait, doubling up to 30 s, instead of
                // burning battery on demo inference every second
                Outcome.NO_TASK, Outcome.UNREACHABLE -> {
                    delay(idleBackoffMs)
                    idleBackoffMs = (idleBackoffMs * 2).coerceAtMost(MAX_IDLE_BACKOFF_MS)
                }
                // The server no longer accepts our token: forget it and stop
                Outcome.UNAUTHORIZED -> {
                    WorkerPrefs.clearCredentials(this)
                    stopWithAlert("Signed out by the server — open DepinDot to register again")
                    return
                }
                // Reputation fell too low (results kept disagreeing with other phones)
                Outcome.FLAGGED -> {
                    stopWithAlert("Paused: too many results didn't match other phones")
                    return
                }
            }
        }
    }

    private enum class Outcome { WORKED, NO_TASK, UNREACHABLE, UNAUTHORIZED, FLAGGED }

    /** Stops the service and leaves a dismissible notification saying why. */
    private fun stopWithAlert(text: String) {
        Log.d(TAG, "Service: $text")
        val alert = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_worker)
            .setContentTitle("DepinDot stopped")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 2, Intent(this, MainActivity::class.java),
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
                )
            )
            .setAutoCancel(true)
            .build()
        notificationManager.notify(ALERT_NOTIFICATION_ID, alert)
        stopSelf()
    }

    private var idleBackoffMs = MIN_IDLE_BACKOFF_MS

    private suspend fun processOneTask(workerId: String): Outcome {
        // 1. Fetch a task
        val taskResp = try {
            RetrofitClient.apiService.getNextTask(workerId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Task fetch: server unreachable — ${e::class.simpleName}: ${e.message}")
            notify("Can't reach the server — retrying")
            return Outcome.UNREACHABLE
        }
        when (taskResp.code()) {
            401 -> return Outcome.UNAUTHORIZED
            403 -> return Outcome.FLAGGED
        }
        val task = taskResp.body()
        if (!taskResp.isSuccessful || task == null) {
            if (idleBackoffMs == MIN_IDLE_BACKOFF_MS) Log.d(TAG, "Task fetch: no task available (HTTP ${taskResp.code()})")
            notify(earningsNotice("Waiting for tasks"))
            return Outcome.NO_TASK
        }

        Log.d(TAG, "Task fetch: success — task_id=${task.task_id} type=${task.model_type}")
        WorkerState.update {
            it.copy(isProcessingTask = true, currentTaskId = task.task_id, currentTaskType = task.model_type)
        }
        try {
            val imageBytes = try {
                Base64.decode(task.task_data, Base64.DEFAULT)
            } catch (e: IllegalArgumentException) {
                null
            }

            // 2. On-device inference (InferenceEngine keeps it off the main thread)
            val result = imageBytes?.let { engine.classify(it) }
            if (result == null || !result.validInput) {
                // Don't submit a guess. The lease expires and the backend requeues the
                // task. TODO: report bad input so the task can be failed, not retried.
                Log.d(TAG, "Task ${task.task_id}: task_data is not a decodable image — skipping")
                return Outcome.WORKED
            }
            Log.d(TAG, "Inference: done — \"${result.label}\" ${(result.confidence * 100).toInt()}% in ${result.inferenceTimeMs}ms")
            WorkerState.update { it.copy(lastResult = result) }

            // 3. Submit label + top-3 probabilities; the server credits earnings
            val submitResp = try {
                RetrofitClient.apiService.submitResult(
                    SubmitResultRequest(task_id = task.task_id, worker_id = workerId, result_data = resultJson(result.top))
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "Submit: failed — ${e::class.simpleName}: ${e.message}")
                return Outcome.UNREACHABLE
            }
            if (submitResp.code() == 401) return Outcome.UNAUTHORIZED
            if (submitResp.isSuccessful) {
                val body = submitResp.body()
                Log.d(TAG, "Submit: accepted — result_id=${body?.result_id} verification=${body?.verification}")
                body?.earnings?.let { e -> WorkerState.update { it.withEarnings(e) } }
            } else {
                // e.g. 409: the lease expired and the task went to someone else — not paid
                Log.d(TAG, "Submit: rejected — HTTP ${submitResp.code()}")
            }
            notify(earningsNotice("Working"))
            return Outcome.WORKED
        } finally {
            WorkerState.update { it.copy(isProcessingTask = false) }
        }
    }

    /** Pulls the worker's earnings from the server so the dashboard shows the ledger. */
    private suspend fun refreshEarnings(workerId: String): Boolean {
        return try {
            val e = RetrofitClient.apiService.getWorkerStats(workerId).body()?.earnings ?: return false
            WorkerState.update { it.withEarnings(e) }
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Earnings refresh failed — ${e::class.simpleName}: ${e.message}")
            false
        }
    }

    private fun earningsNotice(prefix: String): String {
        val s = WorkerState.state.value
        val tasks = s.tasksProcessed
        return "$prefix · $tasks paid task${if (tasks == 1) "" else "s"} · ${formatUsd(s.totalEarnings)} earned"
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
