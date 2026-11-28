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
import com.depindot.worker.ui.components.glowEffect
import com.depindot.worker.ui.theme.DepinDotColors

@Composable
fun RegistrationScreen(
    onStartEarning: () -> Unit
) {
    val deviceId = remember {
        "DPN-" + List(9) {
            ('A'..'Z').random()
        }.joinToString("")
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
            Button(
                onClick = onStartEarning,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .glowEffect(DepinDotColors.NeonGreen, alpha = 0.5f),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DepinDotColors.NeonGreen,
                    contentColor = DepinDotColors.Black
                )
            ) {
                Text(
                    text = "Start Earning",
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
