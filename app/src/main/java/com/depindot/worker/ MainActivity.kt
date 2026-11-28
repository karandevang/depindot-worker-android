package com.depindot.worker

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.depindot.worker.data.WorkerPrefs
import com.depindot.worker.worker.WorkerService
import com.depindot.worker.ui.screens.DashboardScreen
import com.depindot.worker.ui.screens.RegistrationScreen
import com.depindot.worker.ui.theme.DepinDotColors
import com.depindot.worker.ui.theme.DepinDotWorkerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d("DepinDot", "App start: DepinDot Worker")
        setContent {
            DepinDotWorkerTheme {
                DepinDotWorkerApp()
            }
        }
    }
}

@Composable
fun DepinDotWorkerApp() {
    val context = LocalContext.current
    // Already registered on a previous launch? Go straight to the dashboard.
    var currentScreen by remember {
        mutableStateOf<Screen>(
            if (WorkerPrefs.getWorkerId(context) != null) Screen.Dashboard else Screen.Registration
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = DepinDotColors.Black
    ) {
        when (currentScreen) {
            Screen.Registration -> {
                RegistrationScreen(
                    onStartEarning = {
                        currentScreen = Screen.Dashboard
                    }
                )
            }
            Screen.Dashboard -> {
                DashboardScreen(
                    onLogout = {
                        // Stop background work, then forget the worker. Keep device_id
                        // so re-registering maps back to the same worker.
                        WorkerService.stop(context)
                        WorkerPrefs.clearWorkerId(context)
                        currentScreen = Screen.Registration
                    }
                )
            }
        }
    }
}

sealed class Screen {
    object Registration : Screen()
    object Dashboard : Screen()
}
