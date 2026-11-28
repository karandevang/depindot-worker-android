package com.depindot.worker.inference

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
    val confidence: Float,   // probability 0..1 of the top label
    val inferenceTimeMs: Long,
    val top: List<LabelScore> = emptyList(),  // top 3 labels with probabilities
    /** False when the input couldn't be decoded as an image — don't submit it. */
    val validInput: Boolean = true,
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
                // All classes (maxResults -1, no threshold): softmax needs every
                // score to turn the model's logits into real probabilities.
                val options = ImageClassifierOptions.builder()
                    .setMaxResults(-1)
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
            // Decode bytes → Bitmap. A real task with an undecodable image must not get
            // a made-up answer, so report invalid input instead of guessing.
            val bitmap: Bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                ?: run {
                    Log.d(TAG, "Inference: image decode failed")
                    return@withContext InferenceResult("invalid image", 0f, 0L, validInput = false)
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

            val top = toTopProbabilities(
                results[0].categories.map { LabelScore(it.displayName.ifBlank { it.label }.trim(), it.score) },
                k = 3
            )
            val best = top.first()
            Log.d(TAG, "Inference finish: \"${best.label}\" ${(best.score * 100).toInt()}% in ${inferenceTimeMs}ms " +
                "(top 3: ${top.joinToString { "${it.label} ${(it.score * 100).toInt()}%" }})")

            InferenceResult(best.label, best.score, inferenceTimeMs, top)
        }
    }

    fun close() {
        classifier?.close()
        classifier = null
        Log.d(TAG, "InferenceEngine closed")
    }
}

