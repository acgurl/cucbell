package com.acgurl.cucbell.parsing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 畅课成绩预估测试：剩余权重、所需平均分与可达上限。
 */
class LmsScoreCalculatorTest {

    private fun item(percent: Double?, scored: Boolean, inProgress: Boolean = false) =
        LmsScoreItem(name = "项", percentage = percent, scored = scored, inProgress = inProgress)

    @Test
    fun `reports remaining weight and the average needed for the target`() {
        val forecast = LmsScoreCalculator.forecast(
            items = listOf(
                item(30.0, scored = true),
                item(40.0, scored = false),
                item(30.0, scored = false, inProgress = true),
            ),
            currentScore = 24.0,
            targetScore = 60.0,
        )

        assertEquals(100.0, forecast?.totalWeightPercent ?: 0.0, 0.001)
        assertEquals(70.0, forecast?.remainingWeightPercent ?: 0.0, 0.001)
        // (60 - 24) / 70 * 100
        assertEquals(51.4285, forecast?.requiredAveragePercent ?: 0.0, 0.001)
        assertEquals(94.0, forecast?.maxReachableScore ?: 0.0, 0.001)
        assertTrue(forecast?.maxReachable == true)
        assertFalse(forecast?.targetReached == true)
    }

    @Test
    fun `target already met needs no further work`() {
        val forecast = LmsScoreCalculator.forecast(
            items = listOf(item(50.0, scored = true), item(50.0, scored = false)),
            currentScore = 80.0,
            targetScore = 75.0,
        )

        assertTrue(forecast?.targetReached == true)
        assertTrue((forecast?.requiredAveragePercent ?: 100.0) < 0.0)
    }

    @Test
    fun `fully graded course has no remaining average`() {
        val forecast = LmsScoreCalculator.forecast(
            items = listOf(item(100.0, scored = true)),
            currentScore = 88.0,
            targetScore = 90.0,
        )

        assertEquals(0.0, forecast?.remainingWeightPercent ?: -1.0, 0.001)
        assertNull(forecast?.requiredAveragePercent)
        assertEquals(88.0, forecast?.maxReachableScore ?: 0.0, 0.001)
        assertFalse(forecast?.maxReachable == true)
    }

    @Test
    fun `missing or invalid weights make an estimate impossible`() {
        assertNull(LmsScoreCalculator.forecast(emptyList(), 10.0, 60.0))
        assertNull(
            LmsScoreCalculator.forecast(
                listOf(item(null, false), item(0.0, false), item(-5.0, true)),
                currentScore = 10.0,
                targetScore = 60.0,
            ),
        )
    }

    @Test
    fun `unknown current score counts as zero`() {
        val forecast = LmsScoreCalculator.forecast(
            items = listOf(item(50.0, scored = false)),
            currentScore = null,
            targetScore = 60.0,
        )

        assertEquals(0.0, forecast?.currentScore ?: -1.0, 0.001)
        assertEquals(120.0, forecast?.requiredAveragePercent ?: 0.0, 0.001)
        assertFalse(forecast?.maxReachable == true)
    }
}