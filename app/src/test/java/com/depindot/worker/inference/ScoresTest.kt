package com.depindot.worker.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoresTest {

    @Test
    fun logitsBecomeProbabilitiesThatSumToOne() {
        // The kind of raw scores the bundled model returns (shown as "541%" before)
        val logits = listOf(
            LabelScore("envelope", 5.41f),
            LabelScore("band aid", 4.58f),
            LabelScore("web site", 2.0f),
            LabelScore("ox", -1.0f),
        )
        val all = toTopProbabilities(logits, k = logits.size)
        assertEquals(1.0, all.sumOf { it.score.toDouble() }, 1e-5)
        assertTrue(all.all { it.score in 0f..1f })
        assertEquals("envelope", all.first().label)
        // softmax: e^5.41 / (e^5.41 + e^4.58 + e^2 + e^-1) ≈ 0.6795
        assertEquals(0.6795f, all.first().score, 1e-3f)
    }

    @Test
    fun returnsTopKSortedHighestFirst() {
        val top = toTopProbabilities(
            listOf(LabelScore("a", 1f), LabelScore("b", 3f), LabelScore("c", 2f), LabelScore("d", 0f)),
            k = 3
        )
        assertEquals(listOf("b", "c", "a"), top.map { it.label })
    }

    @Test
    fun probabilitiesAreNotNormalisedTwice() {
        val probs = listOf(LabelScore("cat", 0.7f), LabelScore("dog", 0.2f), LabelScore("fox", 0.1f))
        assertEquals(probs, toTopProbabilities(probs, k = 3))
    }

    @Test
    fun hugeLogitsDoNotOverflow() {
        val top = toTopProbabilities(listOf(LabelScore("x", 1000f), LabelScore("y", 999f)), k = 2)
        assertEquals(0.731f, top[0].score, 1e-3f)
        assertEquals(0.269f, top[1].score, 1e-3f)
    }

    @Test
    fun emptyInputGivesEmptyResult() {
        assertTrue(toTopProbabilities(emptyList()).isEmpty())
    }

    @Test
    fun resultJsonCarriesLabelConfidenceAndTop() {
        val json = resultJson(listOf(LabelScore("envelope", 0.5f), LabelScore("ox", 0.25f)))
        assertTrue(json, json.contains("\"label\":\"envelope\""))
        assertTrue(json, json.contains("\"confidence\":0.5"))
        assertTrue(json, json.contains("\"top\":[{\"label\":\"envelope\",\"score\":0.5},{\"label\":\"ox\",\"score\":0.25}]"))
    }
}
