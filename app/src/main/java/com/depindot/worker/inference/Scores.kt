package com.depindot.worker.inference

import com.google.gson.Gson
import kotlin.math.exp

/** One class and its probability (0..1). */
data class LabelScore(val label: String, val score: Float)

/**
 * Turns a model's raw class scores into probabilities and returns the top [k].
 *
 * The bundled MobileNetV3-Small outputs logits (raw scores like 5.41, which the
 * app used to show as "541%"). Softmax over *all* classes converts them to
 * probabilities that sum to 1. If the scores already look like probabilities
 * (all in 0..1 and summing to ~1), they are kept as-is, so swapping in a model
 * with a softmax layer doesn't get normalised twice.
 */
fun toTopProbabilities(scores: List<LabelScore>, k: Int = 3): List<LabelScore> {
    if (scores.isEmpty() || k <= 0) return emptyList()

    val sum = scores.sumOf { it.score.toDouble() }
    val alreadyProbabilities = scores.all { it.score in 0f..1f } && sum in 0.98..1.02

    val probs = if (alreadyProbabilities) {
        scores
    } else {
        // Numerically stable softmax: subtract the max before exponentiating
        val max = scores.maxOf { it.score }
        val exps = scores.map { exp((it.score - max).toDouble()) }
        val total = exps.sum()
        scores.mapIndexed { i, s -> LabelScore(s.label, (exps[i] / total).toFloat()) }
    }
    return probs.sortedByDescending { it.score }.take(k)
}

private val gson = Gson()

/**
 * The result_data sent to the backend:
 * {"label":"envelope","confidence":0.41,"top":[{"label":"envelope","score":0.41},...]}
 */
fun resultJson(top: List<LabelScore>): String = gson.toJson(
    mapOf(
        "label" to (top.firstOrNull()?.label ?: ""),
        "confidence" to (top.firstOrNull()?.score ?: 0f),
        "top" to top,
    )
)
