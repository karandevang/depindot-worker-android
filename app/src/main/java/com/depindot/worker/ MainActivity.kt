package com.depindot.worker

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Registration) }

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
