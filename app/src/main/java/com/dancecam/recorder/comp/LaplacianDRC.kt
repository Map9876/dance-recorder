package com.dancecam.recorder.comp

import kotlin.math.exp

/**
 * 拉普拉斯金字塔动态范围压缩（复刻 HDR+ 论文 §6 / Mertens 2007 变体）。
 *
 * 论文步骤：
 *  1. 从合并后的线性图派生两个合成曝光（短/长）
 *  2. 只做灰度、只做两档
 *  3. 用金字塔把"各自曝光正确的地方"融合（局部对比被显式保住）
 *  4. 融合后色度按逐像素比例回填（本模块只做亮度/灰度部分）
 *
 * 金字塔是关键：没有它，融合退化成全局曲线，亮部暗部只能二选一。
 */
/** 金字塔层：数据与尺寸。 */
data class PyramidLevel(val data: FloatArray, val w: Int, val h: Int)

private typealias Level = PyramidLevel

object LaplacianDRC {
    private val K7 = floatArrayOf(1f / 64, 6f / 64, 15f / 64, 20f / 64, 15f / 64, 6f / 64, 1f / 64)

    /** 融合权重：偏好中等亮度，exp(-12.5·(t-0.5)²)（σ≈0.2）。 */
    fun fusionWeight(t: Float): Float {
        val d = t - 0.5f
        return exp(-12.5f * d * d)
    }

    /** 可分离 7 抽头高斯模糊（边界钳制）。 */
    fun blur7(src: FloatArray, w: Int, h: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)
        // 横向
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var s = 0f
                for (i in 0..6) s += K7[i] * src[row + clamp(x + i - 3, 0, w - 1)]
                tmp[row + x] = s
            }
        }
        // 纵向
        for (y in 0 until h) {
            for (x in 0 until w) {
                var s = 0f
                for (i in 0..6) s += K7[i] * tmp[clamp(y + i - 3, 0, h - 1) * w + x]
                out[y * w + x] = s
            }
        }
        return out
    }

    private fun clamp(v: Int, lo: Int, hi: Int) = v.coerceIn(lo, hi)

    /** 下采样 2×（2×2 平均）。 */
    private fun downsample(src: FloatArray, w: Int, h: Int): Pair<FloatArray, IntArray> {
        val nw = maxOf(1, w / 2); val nh = maxOf(1, h / 2)
        val out = FloatArray(nw * nh)
        for (y in 0 until nh) for (x in 0 until nw) {
            var s = 0f; var c = 0
            for (j in 0..1) for (i in 0..1) {
                val sx = minOf(w - 1, 2 * x + i); val sy = minOf(h - 1, 2 * y + j)
                s += src[sy * w + sx]; c++
            }
            out[y * nw + x] = s / c
        }
        return out to intArrayOf(nw, nh)
    }

    /** 上采样 2×（双线性）。 */
    private fun upsample(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
        val out = FloatArray(dw * dh)
        for (y in 0 until dh) for (x in 0 until dw) {
            val fx = x * (sw - 1).toFloat() / maxOf(1, dw - 1)
            val fy = y * (sh - 1).toFloat() / maxOf(1, dh - 1)
            val x0 = fx.toInt(); val y0 = fy.toInt()
            val x1 = minOf(sw - 1, x0 + 1); val y1 = minOf(sh - 1, y0 + 1)
            val tx = fx - x0; val ty = fy - y0
            val a = src[y0 * sw + x0] * (1 - tx) + src[y0 * sw + x1] * tx
            val b = src[y1 * sw + x0] * (1 - tx) + src[y1 * sw + x1] * tx
            out[y * dw + x] = a * (1 - ty) + b * ty
        }
        return out
    }

    /**
     * 构建拉普拉斯金字塔：L_0..L_{n-2} 是各层高斯差，最后一项是最粗层高斯图。
     * 每个元素含数据与尺寸，便于重建。
     */
    fun buildLaplacianPyramid(src: FloatArray, w: Int, h: Int, levels: Int): List<Level> {
        val gauss = mutableListOf(PyramidLevel(src.copyOf(), w, h))
        repeat(levels - 1) {
            val last = gauss.last()
            val (d, dims) = downsample(last.data, last.w, last.h)
            gauss.add(PyramidLevel(d, dims[0], dims[1]))
        }
        val lap = mutableListOf<Level>()
        for (i in 0 until gauss.size - 1) {
            val g = gauss[i]
            val up = upsample(gauss[i + 1].data, gauss[i + 1].w, gauss[i + 1].h, g.w, g.h)
            lap.add(PyramidLevel(FloatArray(g.data.size) { k -> g.data[k] - up[k] }, g.w, g.h))
        }
        lap.add(gauss.last()) // 最粗层
        return lap
    }

    /** 从拉普拉斯金字塔精确重建原图。 */
    fun reconstruct(pyr: List<Level>, w: Int, h: Int): FloatArray {
        var cur = pyr.last().data
        var cw = pyr.last().w; var ch = pyr.last().h
        for (i in pyr.size - 2 downTo 0) {
            val lvl = pyr[i]
            val up = upsample(cur, cw, ch, lvl.w, lvl.h)
            cur = FloatArray(lvl.data.size) { k -> lvl.data[k] + up[k] }
            cw = lvl.w; ch = lvl.h
        }
        return cur
    }

    /** 融合两个曝光：各自拉普拉斯金字塔按"中等亮度权重"融合后重建。 */
    fun fuse(short: FloatArray, long: FloatArray, w: Int, h: Int, levels: Int): FloatArray {
        val ps = buildLaplacianPyramid(short, w, h, levels)
        val pl = buildLaplacianPyramid(long, w, h, levels)
        val fused = mutableListOf<Level>()
        for (i in ps.indices) {
            val a = ps[i]; val b = pl[i]
            // 用该层的平均亮度决定权重（暗部偏长曝光、亮部偏短曝光）
            val meanA = a.data.average().toFloat()
            val meanB = b.data.average().toFloat()
            val wa = fusionWeight(meanA)
            val wb = fusionWeight(meanB)
            val norm = wa + wb + 1e-6f
            fused.add(PyramidLevel(
                FloatArray(a.data.size) { k -> (wa * a.data[k] + wb * b.data[k]) / norm },
                a.w, a.h,
            ))
        }
        return reconstruct(fused, w, h)
    }
}
