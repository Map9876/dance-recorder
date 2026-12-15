package com.dancecam.recorder.comp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

/** 拉普拉斯金字塔 DRC 复刻测试（HDR+ 论文 §6 / Mertens 2007）。 */
class LaplacianDRCTest {

    @Test
    fun fusionWeight_peaksAtMidTone() {
        // 融合权重在 t=0.5 处最大，两端小
        val mid = LaplacianDRC.fusionWeight(0.5f)
        val dark = LaplacianDRC.fusionWeight(0.1f)
        val bright = LaplacianDRC.fusionWeight(0.9f)
        assertTrue("中灰权重最大", mid > dark && mid > bright)
        assertEquals("t=0.5 权重=1", 1f, mid, 1e-3f)
        // exp(-12.5*(0.1-0.5)^2)=exp(-2)=0.135
        assertEquals(0.135f, dark, 0.01f)
    }

    @Test
    fun gaussianBlur_preservesConstant() {
        // 常数图模糊后不变（边界钳制）
        val w = 32; val h = 32
        val img = FloatArray(w * h) { 100f }
        val blurred = LaplacianDRC.blur7(img, w, h)
        for (v in blurred) assertEquals("常数模糊不变", 100f, v, 1e-2f)
    }

    @Test
    fun laplacianPyramid_reconstructsExactly() {
        // 拉普拉斯金字塔 + 最粗层 = 可精确重建原图
        val w = 64; val h = 64
        val rnd = java.util.Random(3)
        val img = FloatArray(w * h) { rnd.nextFloat() * 255f }
        val pyr = LaplacianDRC.buildLaplacianPyramid(img, w, h, levels = 4)
        val recon = LaplacianDRC.reconstruct(pyr, w, h)
        assertEquals("重建尺寸", img.size, recon.size)
        for (i in img.indices) {
            assertTrue("重建误差应极小 idx=$i", kotlin.math.abs(img[i] - recon[i]) < 1f)
        }
    }

    @Test
    fun fuse_twoExposures_preservesLocalContrast() {
        // 短曝光保高光、长曝光保暗部，融合后两者细节都在（局部对比不丢）
        val w = 64; val h = 64
        val short = FloatArray(w * h) { idx ->
            val x = idx % w
            if (x < 32) (x / 32f) else 1f // 暗部被压黑，亮部正常
        }
        val long = FloatArray(w * h) { idx ->
            val x = idx % w
            if (x < 32) 0.3f + x / 64f else (0.3f + x / 128f).coerceAtMost(1f) // 暗部提亮，亮部过曝
        }
        val fused = LaplacianDRC.fuse(short, long, w, h, levels = 3)
        // 暗部(x=8)：短曝光≈0.25(太暗)，长曝光≈0.425，融合应偏亮(长曝光主导)
        val darkIdx = 8
        assertTrue("暗部应更接近长曝光, fused=${fused[darkIdx]}", fused[darkIdx] > short[darkIdx])
    }
}
