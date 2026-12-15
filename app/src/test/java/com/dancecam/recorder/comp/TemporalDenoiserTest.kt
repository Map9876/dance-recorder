package com.dancecam.recorder.comp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 运动自适应时域降噪器测试。
 * 核心：IIR 递归平滑 out = α·cur + (1-α)·prev，
 * α 由帧间差异决定：静止(差异小)→α小→强平滑压噪；运动(差异大)→α大→跟当前帧不拖影。
 */
class TemporalDenoiserTest {

    @Test
    fun firstFrame_passesThrough() {
        val d = TemporalDenoiser(alphaMin = 0.1f, alphaMax = 1f, motionThreshold = 30f)
        val out = d.process(cur = 100f)
        assertEquals(100f, out, 1e-3f)
    }

    @Test
    fun staticScene_convergesToAverage() {
        // 静止场景：真实值100，噪声在 95~105 波动，多帧后应收敛到接近100（噪声被压）
        val d = TemporalDenoiser(alphaMin = 0.1f, alphaMax = 1f, motionThreshold = 30f)
        d.process(100f)
        repeat(20) { d.process(if (it % 2 == 0) 105f else 95f) }
        val out = d.process(100f)
        assertTrue("静止场景应压噪收敛, out=$out", out in 98f..102f)
    }

    @Test
    fun motion_followsCurrentFrame() {
        // 运动：当前帧突变（如 100→200，差异100 > 阈值30），α应≈1，输出紧跟当前帧
        val d = TemporalDenoiser(alphaMin = 0.1f, alphaMax = 1f, motionThreshold = 30f)
        d.process(100f)
        d.process(100f)
        val out = d.process(200f)
        assertTrue("运动帧应紧跟当前, out=$out", out > 190f)
    }

    @Test
    fun alphaClampsToRange() {
        // α 永远在 [alphaMin, alphaMax]
        val d = TemporalDenoiser(alphaMin = 0.1f, alphaMax = 1f, motionThreshold = 30f)
        assertEquals(0.1f, d.alphaForDiff(0f), 1e-3f)      // 完全静止 → α最小
        assertEquals(1f, d.alphaForDiff(1000f), 1e-3f)      // 剧烈运动 → α最大
        assertEquals(0.55f, d.alphaForDiff(15f), 1e-3f)     // 阈值一半 → 中间
    }

    @Test
    fun noiseReduction_betterThanRaw() {
        // 统计验证：对带噪静止信号，降噪后的方差应显著小于原始方差
        val d = TemporalDenoiser(alphaMin = 0.1f, alphaMax = 1f, motionThreshold = 30f)
        val rnd = java.util.Random(7)
        var prev = 100f
        var rawVar = 0f; var denVar = 0f; var n = 0
        repeat(100) {
            val noisy = 100f + (rnd.nextFloat() - 0.5f) * 30f // ±15 噪声
            val denoised = d.process(noisy)
            rawVar += (noisy - 100f) * (noisy - 100f)
            denVar += (denoised - 100f) * (denoised - 100f)
            prev = noisy; n++
        }
        rawVar /= n; denVar /= n
        assertTrue("降噪后方差应更小: raw=$rawVar den=$denVar", denVar < rawVar * 0.5f)
    }
}
