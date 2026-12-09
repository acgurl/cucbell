package com.acgurl.cucbell.parsing

/**
 * 畅课单课成绩预估（纯函数）。
 *
 * 输入是 `/api/courses/{id}/score-items` 归一化后的成绩项：`percentage` 是该成绩项占课程总分的百分比
 * （30 表示 30%），`scored` 为假表示还没有出分。已知当前总分时，就能回答最常见的两个问题：
 * 「还剩多少权重没出」「想拿目标分，剩下的项平均要得多少」。
 *
 * 只做算术估计：不猜老师四舍五入、不补算加分项，也不把没出分的项当作满分。
 */
object LmsScoreCalculator {

    data class Forecast(
        val totalWeightPercent: Double,
        val remainingWeightPercent: Double,
        val currentScore: Double,
        val targetScore: Double,
        /** 剩下的项平均要考到多少分（百分比口径）；没有剩余项时为 null。 */
        val requiredAveragePercent: Double?,
        /** 若剩余项全部满分，最终可达到的分数。 */
        val maxReachableScore: Double,
    ) {
        val targetReached: Boolean get() = currentScore >= targetScore
        val maxReachable: Boolean get() = maxReachableScore >= targetScore
    }

    fun forecast(
        items: List<LmsScoreItem>,
        currentScore: Double?,
        targetScore: Double,
    ): Forecast? {
        val weighted = items.mapNotNull { item ->
            item.percentage?.takeIf { it > 0.0 }?.let { it to item.scored }
        }
        val totalWeight = weighted.sumOf { it.first }
        if (totalWeight <= 0.0) return null

        val remainingWeight = weighted.filterNot { it.second }.sumOf { it.first }
        val current = currentScore?.coerceAtLeast(0.0) ?: 0.0
        val required = if (remainingWeight > 0.0) {
            (targetScore - current) / remainingWeight * 100.0
        } else {
            null
        }
        return Forecast(
            totalWeightPercent = totalWeight,
            remainingWeightPercent = remainingWeight,
            currentScore = current,
            targetScore = targetScore,
            requiredAveragePercent = required,
            maxReachableScore = current + remainingWeight,
        )
    }
}