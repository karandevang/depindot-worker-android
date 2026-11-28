package com.depindot.worker.inference

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.tensorflow.lite.support.image.TensorImage
import org.tensorflow.lite.task.vision.classifier.ImageClassifier
import org.tensorflow.lite.task.vision.classifier.ImageClassifier.ImageClassifierOptions

private const val TAG = "DepinDot"
private const val MODEL_FILE = "mobilenet_v3_small.tflite"

data class InferenceResult(
    val label: String,
    val confidence: Float,   // 0..1
    val inferenceTimeMs: Long
)

class InferenceEngine(private val context: Context) {

    private var classifier: ImageClassifier? = null

    /**
     * Loads the classifier on [Dispatchers.IO] (disk read of a ~10 MB model file).
     * Keeping this on IO — not Default — is what prevents the 245+ frame jank:
     * the Default pool is small (≈ CPU count) and shares threads with Compose's
     * animation work; IO has an elastic pool that never starves the renderer.
     */
    private suspend fun getOrCreateClassifier(): ImageClassifier? {
        if (classifier != null) return classifier
        return withContext(Dispatchers.IO) {
            if (classifier != null) return@withContext classifier   // double-check after dispatch
            try {
                Log.d(TAG, "Model loading start: assets/$MODEL_FILE")
                val startMs = System.currentTimeMillis()
                val options = ImageClassifierOptions.builder()
                    .setMaxResults(3)
                    .setScoreThreshold(0.0f)
                    .build()
                ImageClassifier.createFromFileAndOptions(context, MODEL_FILE, options).also {
                    classifier = it
                    Log.d(TAG, "Model loading finish: ${System.currentTimeMillis() - startMs}ms")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Model loading failed: ${e::class.simpleName}: ${e.message}")
                null
            }
        }
    }

    /**
     * Pre-loads the TFLite model on [Dispatchers.IO] so the first [classify] call has
     * zero loading overhead. Call this from a [LaunchedEffect] when the screen appears.
     */
    suspend fun warmup() {
        Log.d(TAG, "Warmup: pre-loading model on IO thread")
        getOrCreateClassifier()
        // getOrCreateClassifier already logs start/finish; nothing else needed here
    }

    /**
     * Runs MobileNetV3-Small image classification on [imageBytes].
     *
     * Loading (if not already warmed up) runs on [Dispatchers.IO].
     * Inference computation runs on [Dispatchers.Default] (CPU-bound).
     * Neither dispatcher touches the main thread — safe to call from any coroutine.
     */
    suspend fun classify(imageBytes: ByteArray): InferenceResult {
        // Model loading is IO-bound; nested withContext switches dispatcher as needed.
        val cls = getOrCreateClassifier()
            ?: return InferenceResult("model unavailable", 0f, 0L)

        return withContext(Dispatchers.Default) {
            // Decode bytes → Bitmap; fall back to synthetic image on failure
            val bitmap: Bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                ?: run {
                    Log.d(TAG, "Inference: image decode failed, using synthetic bitmap")
                    createSyntheticBitmap()
                }

            Log.d(TAG, "Inference start: ${bitmap.width}x${bitmap.height} px")
            val tensorImage = TensorImage.fromBitmap(bitmap)

            val startMs = System.currentTimeMillis()
            val results = cls.classify(tensorImage)
            val inferenceTimeMs = System.currentTimeMillis() - startMs

            if (results.isEmpty() || results[0].categories.isEmpty()) {
                Log.d(TAG, "Inference finish: no results in ${inferenceTimeMs}ms")
                return@withContext InferenceResult("no result", 0f, inferenceTimeMs)
            }

            val top = results[0].categories[0]
            val label = top.displayName.ifBlank { top.label }.trim()
            Log.d(TAG, "Inference finish: \"$label\" ${(top.score * 100).toInt()}% in ${inferenceTimeMs}ms")

            InferenceResult(label, top.score, inferenceTimeMs)
        }
    }

    fun close() {
        classifier?.close()
        classifier = null
        Log.d(TAG, "InferenceEngine closed")
    }
}

/**
 * Generates a 224×224 bitmap with coloured shapes — gives the model a non-trivial input
 * when no real image is available, while still exercising the full inference path.
 */
fun createSyntheticBitmap(): Bitmap {
    val size = 224
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Background gradient blocks
    paint.color = android.graphics.Color.rgb(34, 85, 170)
    canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)

    paint.color = android.graphics.Color.rgb(220, 180, 60)
    canvas.drawOval(
        android.graphics.RectF(30f, 30f, 130f, 130f), paint
    )

    paint.color = android.graphics.Color.rgb(60, 200, 80)
    canvas.drawRect(110f, 110f, 200f, 200f, paint)

    paint.color = android.graphics.Color.rgb(200, 60, 60)
    canvas.drawCircle(170f, 50f, 40f, paint)

    return bmp
}
