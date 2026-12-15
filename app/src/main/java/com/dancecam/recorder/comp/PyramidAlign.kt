package com.dancecam.recorder.comp

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 单层图像：灰度 float 数组。 */
data class GrayLevel(val w: Int, val h: Int, val data: FloatArray)

/** 最佳位移。 */
data class Shift(val dx: Int, val dy: Int)

/**
 * HDR+ 金字塔分级块匹配对齐（复刻）。
 *
 * 依据 Hasinoff 2016 补充材料 §1-2 与 wzy2233/raw-camera 的 hdr_align.cpp：
 *  - 4 层金字塔，逐层由粗到细
 *  - tile 尺寸 {16,16,16,8}，搜索半径 {±1,±4,±4,±4}，降采样倍数 {1,2,4,4}
 *  - 总覆盖 = 1 + 4·2 + 4·8 + 4·32 = 169 px（论文最大位移）
 *  - 2×2 Bayer 盒式平均 → 半分辨率灰度（在 3MP 而非 12MP 上对齐）
 */
object PyramidAlign {
    val TILE = intArrayOf(16, 16, 16, 8)
    val RADIUS = intArrayOf(1, 4, 4, 4)
    val DECIM = intArrayOf(1, 2, 4, 4)
    const val LEVELS = 4

    /** 最大位移覆盖 = 1 + Σ(radius_i · decim累积_i)。 */
    fun maxCoverage(): Int {
        var accum = 1
        var total = 1
        for (i in 1 until LEVELS) {
            accum *= DECIM[i]
            total += RADIUS[i] * accum
        }
        return total // 1 + 4*2 + 4*8 + 4*32 = 169
    }

    /** 2×2 Bayer 盒式平均 → 半分辨率灰度（减去黑电平）。 */
    fun grayHalf(bayer: IntArray, w: Int, h: Int, black: Int): GrayLevel {
        val gw = max(1, w / 2)
        val gh = max(1, h / 2)
        val data = FloatArray(gw * gh)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                var sum = 0
                for (j in 0..1) {
                    val sy = min(h - 1, 2 * y + j)
                    for (i in 0..1) {
                        val sx = min(w - 1, 2 * x + i)
                        sum += bayer[sy * w + sx] - black
                    }
                }
                data[y * gw + x] = (sum / 4).toFloat()
            }
        }
        return GrayLevel(gw, gh, data)
    }

    /** factor×factor 盒式降采样。 */
    private fun decimate(src: GrayLevel, factor: Int): GrayLevel {
        val w = max(1, src.w / factor)
        val h = max(1, src.h / factor)
        val data = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0f
                for (j in 0 until factor) {
                    val sy = min(src.h - 1, y * factor + j)
                    for (i in 0 until factor) {
                        val sx = min(src.w - 1, x * factor + i)
                        sum += src.data[sy * src.w + sx]
                    }
                }
                data[y * w + x] = sum / (factor * factor)
            }
        }
        return GrayLevel(w, h, data)
    }

    /** 构建 4 层金字塔（由细到粗）。 */
    fun buildPyramid(base: FloatArray, w: Int, h: Int): List<GrayLevel> {
        val levels = mutableListOf(GrayLevel(w, h, base))
        for (i in 1 until LEVELS) {
            levels.add(decimate(levels[i - 1], DECIM[i]))
        }
        return levels
    }

    /** 在 ±radius 内用 L1 距离找最佳位移（dx,dy 使 other 对齐到 ref）。 */
    fun findBestShift(ref: FloatArray, other: FloatArray, w: Int, h: Int, radius: Int): Shift {
        var bestDx = 0; var bestDy = 0; var bestCost = Float.MAX_VALUE
        for (dy in -radius..radius) {
            for (dx in -radius..radius) {
                var cost = 0f
                var n = 0
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val ox = x + dx; val oy = y + dy
                        if (ox in 0 until w && oy in 0 until h) {
                            cost += abs(ref[y * w + x] - other[oy * w + ox])
                            n++
                        }
                    }
                }
                if (n > 0) {
                    cost /= n
                    if (cost < bestCost) { bestCost = cost; bestDx = dx; bestDy = dy }
                }
            }
        }
        return Shift(bestDx, bestDy)
    }
}
