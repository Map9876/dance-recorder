package com.dancecam.recorder.comp

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** 噪声估计 σ²=A·x+B 的复刻测试（依据 raw-camera / HDR+）。 */
class NoiseEstimatorTest {

    @Test
    fun constantNoise_estimatesPositiveB() {
        // 恒定加性噪声（不随信号变化）：A应≈0，B≈noiseVar。
        // 需亮度跨多个箱才能拟合直线（单箱无法拟合，算法固有）。
        val w = 128; val h = 128
        val noiseSigma = 5f
        val rnd = java.util.Random(1)
        val img = FloatArray(w * h) { idx ->
            val x = idx % w
            (20f + x * 2f) + rnd.nextGaussian().toFloat() * noiseSigma // 亮度渐变 20..274
        }
        val nm = NoiseEstimator.estimate(img, w, h)
        assertTrue("B应接近噪声方差25, B=${nm.b}", nm.b in 10f..50f)
        assertTrue("A应接近0, A=${nm.a}", nm.a < 2f)
    }

    @Test
    fun signalDependentNoise_estimatesPositiveA() {
        // 信号相关噪声（shot noise）：方差随信号增长 → A>0
        val w = 128; val h = 128
        val rnd = java.util.Random(2)
        val img = FloatArray(w * h) { idx ->
            val x = idx % w
            val base = 20f + x * 2f  // 横向亮度渐变 20..274
            val sigma = sqrt(0.05 * base + 4.0)
            base + rnd.nextGaussian().toFloat() * sigma.toFloat()
        }
        val nm = NoiseEstimator.estimate(img, w, h)
        assertTrue("信号相关噪声A应>0, A=${nm.a}", nm.a > 0f)
        assertTrue("B应非负, B=${nm.b}", nm.b >= 0f)
    }

    @Test
    fun cleanImage_lowNoise() {
        // 几乎无噪声：估出的整体噪声应很小
        val w = 128; val h = 128
        val img = FloatArray(w * h) { 100f }
        val nm = NoiseEstimator.estimate(img, w, h)
        val sigma2 = nm.sigma2(100f)
        assertTrue("干净图像噪声应很小, σ²=$sigma2", sigma2 < 1f)
    }

    @Test
    fun sigma2_modelMatchesFittedParams() {
        val nm = NoiseModel(a = 0.04f, b = 4f)
        assertTrue(nm.sigma2(100f) in 7.9f..8.1f)
        assertTrue(nm.sigma2(1000f) in 43.9f..44.1f)
    }
}
