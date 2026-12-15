package com.dancecam.recorder.comp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 鬼影剔除测试（HDR+ 噪声归一化多帧合并的自然延伸）。
 * 静止区域多帧平均压噪；运动区域（参考帧外的帧差异大）被降权剔除。
 */
class GhostRejectionTest {

    private val nm = NoiseModel(a = 0.04f, b = 4f)

    @Test
    fun staticScene_averagesAllFrames() {
        // 5帧静止场景，值在100±小噪声 → 合并后接近100，有效帧数≈5
        val ref = 100f
        val others = listOf(101f, 99f, 100f, 102f)
        val ms = others.map { (it - ref) * (it - ref) + 2f * nm.sigma2(100f) } // MS含噪声底
        val r = GhostRejection.merge(ref, others, ms, 100f, nm)
        assertTrue("静止合并值接近100, v=${r.value}", r.value in 99f..101f)
        assertTrue("有效帧数应多, n=${r.effectiveFrames}", r.effectiveFrames >= 3f)
    }

    @Test
    fun movingObject_isRejected() {
        // 参考帧100，某帧出现运动物体值200（差异大）→ 该帧被降权，合并值接近静止帧
        val ref = 100f
        val others = listOf(100f, 200f, 101f, 99f)
        val ms = others.map { (it - ref) * (it - ref) + 2f * nm.sigma2(100f) }
        val r = GhostRejection.merge(ref, others, ms, 100f, nm)
        assertTrue("运动帧被剔除, v=${r.value}", r.value in 98f..103f)
    }

    @Test
    fun allFramesMoving_fallsBackToReference() {
        // 全部帧都在动（MS极大）→ 权重全0，退化为参考帧，不产生鬼影
        val ref = 100f
        val others = listOf(200f, 210f, 190f)
        val ms = listOf(1e12f, 1e12f, 1e12f) // 哨兵：完全对不上
        val r = GhostRejection.merge(ref, others, ms, 100f, nm)
        assertEquals("全动时退化为参考帧", 100f, r.value, 1e-3f)
        assertEquals("有效帧数=1(仅参考)", 1f, r.effectiveFrames, 1e-3f)
    }

    @Test
    fun effectiveFrames_reflectWeights() {
        val ref = 0f
        val others = listOf(0f, 0f)
        val ms = listOf(0f, 0f) // 完全对齐 → 权重都1
        val r = GhostRejection.merge(ref, others, ms, 100f, nm)
        assertEquals("两帧满权重+参考 = 3", 3f, r.effectiveFrames, 1e-3f)
        assertEquals(0f, r.value, 1e-3f)
    }
}
