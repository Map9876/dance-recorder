package com.dancecam.recorder

import kotlin.math.roundToInt

/**
 * 预烘焙形变动画：缓动曲线在 companion init 中一次性烘焙为 61 个常量，
 * 运行期方法（easeAt/lerp/interpolate）只做查表与线性插值，不含 pow/sin/cos。
 */
data class MorphSpec(
    val width: Float,
    val height: Float,
    val corner: Float,
    val alpha: Float,
)

object MorphAnimation {
    const val FRAME_COUNT = 61
    const val DURATION_MS = 600L

    val baked: FloatArray = FloatArray(FRAME_COUNT) { i ->
        val t = i / (FRAME_COUNT - 1).toFloat()
        1f - (1f - t) * (1f - t) * (1f - t) // easeOutCubic：乘法，非 pow
    }

    val capsule = MorphSpec(width = 120f, height = 56f, corner = 28f, alpha = 0.88f)
    val expanded = MorphSpec(width = 280f, height = 420f, corner = 20f, alpha = 0.96f)

    fun frameIndexFor(t: Float): Int =
        (t.coerceIn(0f, 1f) * (FRAME_COUNT - 1)).roundToInt().coerceIn(0, FRAME_COUNT - 1)

    fun easeAt(t: Float): Float = baked[frameIndexFor(t)]

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * easeAt(t)

    fun interpolate(from: MorphSpec, to: MorphSpec, t: Float): MorphSpec = MorphSpec(
        width = lerp(from.width, to.width, t),
        height = lerp(from.height, to.height, t),
        corner = lerp(from.corner, to.corner, t),
        alpha = lerp(from.alpha, to.alpha, t),
    )
}
