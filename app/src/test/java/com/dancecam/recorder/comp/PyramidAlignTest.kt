package com.dancecam.recorder.comp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** HDR+ 金字塔分级对齐的复刻测试（依据补充材料 §1-2 + raw-camera）。 */
class PyramidAlignTest {

    @Test
    fun bayerBoxDown2_averages2x2() {
        // 2×2 Bayer [R,G;G,B] 盒式平均 → 半分辨率灰度 = (R+2G+B)/4
        val w = 4; val h = 4
        val bayer = IntArray(w * h) { 100 } // 全 100
        val gray = PyramidAlign.grayHalf(bayer, w, h, black = 0)
        assertEquals(2, gray.w); assertEquals(2, gray.h)
        assertEquals(100f, gray.data[0], 1e-3f)
    }

    @Test
    fun bayerBoxDown2_respectsBlackLevel() {
        // 减去黑电平后再平均
        val bayer = intArrayOf(
            110, 110, 110, 110,
            110, 110, 110, 110,
            110, 110, 110, 110,
            110, 110, 110, 110,
        )
        val gray = PyramidAlign.grayHalf(bayer, 4, 4, black = 10)
        assertEquals(100f, gray.data[0], 1e-3f)
    }

    @Test
    fun pyramid_hasFourLevels() {
        val base = FloatArray(64 * 64) { it.toFloat() }
        val pyr = PyramidAlign.buildPyramid(base, 64, 64)
        assertEquals(4, pyr.size)
        // 降采样 kDecim = {1,2,4,4}
        assertEquals(64, pyr[0].w)
        assertEquals(32, pyr[1].w)
        assertEquals(8, pyr[2].w)
        assertEquals(2, pyr[3].w)
    }

    @Test
    fun tileParams_matchPaper() {
        // HDR+ 补充材料：tile={16,16,16,8}, radius={1,4,4,4}, decim={1,2,4,4}
        assertEquals(16, PyramidAlign.TILE[0])
        assertEquals(8, PyramidAlign.TILE[3])
        assertEquals(1, PyramidAlign.RADIUS[0])
        assertEquals(4, PyramidAlign.RADIUS[3])
        // 覆盖 = 1 + 4·2 + 4·8 + 4·32 = 169
        assertEquals(169, PyramidAlign.maxCoverage())
    }

    @Test
    fun l1Distance_findsHorizontalShift() {
        // 伪随机固定图案（避免周期性图案的位移歧义），右移2且不 wrap
        val rnd = java.util.Random(42)
        val ref = FloatArray(16 * 16) { rnd.nextInt(256).toFloat() }
        val shifted = FloatArray(16 * 16) { idx ->
            val x = idx % 16; val y = idx / 16
            if (x - 2 >= 0) ref[y * 16 + (x - 2)] else 0f
        }
        // findBestShift 取 other[x+dx]；dx=+2 时 shifted[x+2]=ref[x]，对齐
        val best = PyramidAlign.findBestShift(ref, shifted, 16, 16, 4)
        assertEquals(2, best.dx)
        assertEquals(0, best.dy)
    }
}
