package com.dancecam.recorder.comp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * HDR+ 噪声归一化鲁棒权重的复刻测试。
 * 依据：Hasinoff 2016 + wzy2233/raw-camera 的 tileWeight 实现。
 */
class BurstMergeTest {

    private val nm = NoiseModel(a = 0.04f, b = 4f) // σ² = A·x + B

    @Test
    fun pureNoise_tileWeightIsNearOne() {
        // 完全对齐、静止场景：MS ≈ 2σ²，扣掉噪声后 dEff²=0 → 权重≈1（该合并满）
        val meanSig = 100f
        val sg2 = nm.sigma2(meanSig)
        val w = BurstMerge.tileWeight(ms = 2f * sg2, meanSig = meanSig, nm = nm)
        assertTrue("纯噪声区应满权重合并, w=$w", w > 0.95f)
    }

    @Test
    fun trueMisalignment_tileWeightDrops() {
        // 真错位：MS 远大于 2σ² → 权重应显著下降
        val meanSig = 100f
        val w = BurstMerge.tileWeight(ms = 500f, meanSig = meanSig, nm = nm)
        assertTrue("错位区权重应下降, w=$w", w < 0.3f)
    }

    @Test
    fun noiseNotMistakenForMotion() {
        // 关键：高噪声区（B大）即使 MS 较大，只要接近2σ²就仍给高权重
        // 旧写法 exp(-MS/d0²) 会误判；新写法扣 2σ² 后不会
        val bright = 1000f
        val sg2 = nm.sigma2(bright)
        val w = BurstMerge.tileWeight(ms = 2f * sg2, meanSig = bright, nm = nm)
        assertTrue("亮部纯噪声不应被误判为错位, w=$w", w > 0.9f)
    }

    @Test
    fun sentinelMeansNoMatch() {
        // 大 MS 哨兵值 → 权重 0
        val w = BurstMerge.tileWeight(ms = 1e12f, meanSig = 100f, nm = nm)
        assertEquals(0f, w, 0f)
    }

    @Test
    fun sigma2_modelIsLinear() {
        // σ² = A·x + B
        assertEquals(8f, nm.sigma2(100f), 1e-3f)   // 0.04*100+4 = 8
        assertEquals(44f, nm.sigma2(1000f), 1e-3f) // 0.04*1000+4 = 44
    }

    @Test
    fun mergedWeightedAverage() {
        // 3帧合并：参考帧权重1 + 两帧按权重，结果 = (ref + Σw·frame)/(1+Σw)
        val ref = 100f
        val others = listOf(102f, 98f)
        val weights = listOf(1f, 1f)
        val merged = BurstMerge.weightedAverage(ref, others, weights)
        assertEquals(100f, merged, 1e-3f)
    }
}
