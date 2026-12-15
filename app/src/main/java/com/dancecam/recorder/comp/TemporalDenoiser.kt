package com.dancecam.recorder.comp

import kotlin.math.abs
import kotlin.math.min

/**
 * 运动自适应时域降噪器（IIR 递归平滑）。
 *
 * 原理（对应 HDR+ / Night Sight 的"时域多帧"思想，但用递归实现以适应实时视频）：
 *   out = α·cur + (1-α)·prev
 *   α 由当前帧与上一输出帧的差异决定：
 *     - 静止（diff≈0）→ α=alphaMin（小）→ 强平滑，多帧平均压噪声 → 消除昏暗灯光的颗粒闪烁
 *     - 运动（diff≥threshold）→ α=alphaMax（大，通常1）→ 紧跟当前帧，不产生拖影/鬼影
 *
 * 这解决了"固定帧率+AE锁定"之后剩下的"帧间噪声抖动"问题，且不会产生多帧合成的运动拖影。
 *
 * 单像素版本；实际视频对 Y 平面每个像素独立调用（或用 SIMD/RenderScript 批量）。
 */
class TemporalDenoiser(
    private val alphaMin: Float = 0.1f,      // 静止时的平滑系数（越小越平滑）
    private val alphaMax: Float = 1f,        // 运动时的跟随系数（1=完全用当前帧）
    private val motionThreshold: Float = 30f, // 判定为运动的差异阈值（Y 值 0-255）
) {
    private var prevOut: Float? = null

    /** 根据帧间差异计算 α，钳制在 [alphaMin, alphaMax]。 */
    fun alphaForDiff(diff: Float): Float {
        val t = min(1f, diff / motionThreshold) // 0..1
        return alphaMin + (alphaMax - alphaMin) * t
    }

    /** 处理一个像素的新帧值，返回平滑后输出。 */
    fun process(cur: Float): Float {
        val prev = prevOut
        val out = if (prev == null) {
            cur // 第一帧直接通过
        } else {
            val diff = abs(cur - prev)
            val alpha = alphaForDiff(diff)
            alpha * cur + (1f - alpha) * prev
        }
        prevOut = out
        return out
    }

    /** 切镜头/新会话时复位，避免残影。 */
    fun reset() { prevOut = null }
}

/**
 * Y 平面（亮度）批量时域降噪。
 * @param y 当前帧 Y 平面（会被原地更新为降噪结果）
 * @param width 宽
 * @param height 高
 * @param denoiser 复用的降噪器状态（每个像素独立维护 prev，这里用数组状态避免对象开销）
 */
class YPlaneDenoiser(
    val width: Int,
    val height: Int,
    private val alphaMin: Float = 0.1f,
    private val alphaMax: Float = 1f,
    private val motionThreshold: Float = 30f,
) {
    private val prev = FloatArray(width * height) { -1f } // -1 表示未初始化

    fun processInPlace(y: ByteArray) {
        val n = min(y.size, width * height)
        for (i in 0 until n) {
            val cur = (y[i].toInt() and 0xFF).toFloat()
            val p = prev[i]
            val out = if (p < 0f) {
                cur
            } else {
                val diff = kotlin.math.abs(cur - p)
                val t = min(1f, diff / motionThreshold)
                val alpha = alphaMin + (alphaMax - alphaMin) * t
                alpha * cur + (1f - alpha) * p
            }
            prev[i] = out
            y[i] = out.toInt().coerceIn(0, 255).toByte()
        }
    }

    fun reset() { prev.fill(-1f) }
}
