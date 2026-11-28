package com.depindot.worker.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

fun Modifier.neumorphicBox(
    glowColor: Color = Color.Transparent,
    glowRadius: Dp = 0.dp
) = this.drawBehind {
    drawIntoCanvas { canvas ->
        if (glowColor != Color.Transparent && glowRadius > 0.dp) {
            val paint = Paint().asFrameworkPaint()
            paint.color = glowColor.copy(alpha = 0.15f).toArgb()
            paint.setShadowLayer(
                glowRadius.toPx(),
                0f,
                0f,
                glowColor.copy(alpha = 0.3f).toArgb()
            )
            canvas.nativeCanvas.drawRoundRect(
                0f, 0f, size.width, size.height,
                24.dp.toPx(), 24.dp.toPx(),
                paint
            )
        }
    }
}

fun Modifier.neumorphicInset() = this.drawBehind {
    // Inset shadow effect - placeholder
}

fun Modifier.glowEffect(
    glowColor: Color,
    alpha: Float = 0.3f,
    blurRadius: Dp = 20.dp
) = this.drawBehind {
    drawIntoCanvas { canvas ->
        val paint = Paint().asFrameworkPaint()
        // FIXED: Clamp alpha to max 1.0
        val clampedAlpha = alpha.coerceIn(0f, 1f)
        val shadowAlpha = (alpha * 1.5f).coerceIn(0f, 1f)  // Changed from alpha * 2

        paint.color = glowColor.copy(alpha = clampedAlpha).toArgb()
        paint.setShadowLayer(
            blurRadius.toPx(),
            0f,
            0f,
            glowColor.copy(alpha = shadowAlpha).toArgb()
        )
        canvas.nativeCanvas.drawRoundRect(
            0f, 0f, size.width, size.height,
            size.minDimension / 2, size.minDimension / 2,
            paint
        )
    }
}