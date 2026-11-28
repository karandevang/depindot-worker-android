package com.depindot.worker.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import com.depindot.worker.api.RegisterRequest
import com.depindot.worker.api.RetrofitClient
import com.depindot.worker.data.WorkerPrefs
import com.depindot.worker.ui.components.glowEffect
import com.depindot.worker.ui.theme.DepinDotColors
import kotlinx.coroutines.launch

private const val TAG = "DepinDot"
private val ErrorRed = Color(0xFFFF5252)

@Composable
fun RegistrationScreen(
    onStartEarning: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Generated once per install and reused, so the backend recognises this phone
    val deviceId = remember { WorkerPrefs.getOrCreateDeviceId(context) }
    var isRegistering by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun register() {
        if (isRegistering) return
        isRegistering = true
        errorText = null
        scope.launch {
            try {
                Log.d(TAG, "Register: device_id=$deviceId server=${RetrofitClient.BASE_URL}")
                val resp = RetrofitClient.apiService.registerWorker(RegisterRequest(deviceId))
                val workerId = resp.body()?.worker_id
                if (resp.isSuccessful && !workerId.isNullOrBlank()) {
                    WorkerPrefs.saveWorkerId(context, workerId)
                    Log.d(TAG, "Register: success worker_id=$workerId (HTTP ${resp.code()})")
                    onStartEarning()
                } else {
                    Log.d(TAG, "Register: rejected HTTP ${resp.code()}")
                    errorText = "Registration failed (HTTP ${resp.code()}). Try again."
                }
            } catch (e: Exception) {
                Log.d(TAG, "Register: failed ${e::class.simpleName}: ${e.message}")
                errorText = "Can't reach server at ${RetrofitClient.BASE_URL}\n" +
                    "Check the backend is running and on the same WiFi."
            } finally {
                isRegistering = false
            }
        }
    }

    // Animations
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DepinDotColors.Black)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Logo Section
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .scale(scale)
                    .clip(CircleShape)
                    .background(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                DepinDotColors.NeumorphLight,
                                DepinDotColors.NeumorphDark
                            )
                        )
                    )
                    .glowEffect(DepinDotColors.NeonGreen, alpha = 0.2f),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Memory,
                    contentDescription = "Logo",
                    modifier = Modifier.size(40.dp),
                    tint = DepinDotColors.NeonGreen
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Title
            Text(
                text = "DepinDot Worker",
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold,
                color = DepinDotColors.White
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Turn your idle device into earnings",
                fontSize = 14.sp,
                color = DepinDotColors.Gray400
            )

            Spacer(modifier = Modifier.height(48.dp))

            // Device ID Card
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(16.dp),
                color = DepinDotColors.InsetDark,
                shadowElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier.padding(24.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stars,
                            contentDescription = null,
                            tint = DepinDotColors.NeonGreen,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "YOUR DEVICE ID",
                            fontSize = 12.sp,
                            color = DepinDotColors.Gray400,
                            letterSpacing = 1.5.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = deviceId,
                        fontSize = 20.sp,
                        fontFamily = FontFamily.Monospace,
                        color = DepinDotColors.White,
                        letterSpacing = 1.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(40.dp))

            // Features List
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                FeatureItem("Earn while you sleep")
                FeatureItem("Secure & private")
                FeatureItem("Instant withdrawals")
            }

            Spacer(modifier = Modifier.height(40.dp))

            // Start Earning Button
            errorText?.let {
                Text(
                    text = it,
                    fontSize = 13.sp,
                    color = ErrorRed,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                )
            }

            Button(
                onClick = { register() },
                enabled = !isRegistering,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .glowEffect(DepinDotColors.NeonGreen, alpha = 0.5f),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DepinDotColors.NeonGreen,
                    contentColor = DepinDotColors.Black,
                    disabledContainerColor = DepinDotColors.NeonGreenDark,
                    disabledContentColor = DepinDotColors.Black
                )
            ) {
                Text(
                    text = if (isRegistering) "Connecting…" else "Start Earning",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Footer
            Text(
                text = "By continuing, you agree to our Terms of Service",
                fontSize = 12.sp,
                color = DepinDotColors.Gray500
            )
        }
    }
}

@Composable
fun FeatureItem(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(DepinDotColors.NeonGreen)
                .glowEffect(DepinDotColors.NeonGreen, alpha = 0.6f, blurRadius = 8.dp)
        )
        Text(
            text = text,
            fontSize = 16.sp,
            color = DepinDotColors.Gray300
        )
    }
}
