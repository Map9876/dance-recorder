package com.dancecam.recorder.comp

import kotlin.math.abs
import kotlin.math.max

/**
 * 噪声估计 σ² = A·x + B（复刻 raw-camera / HDR+ 的 estimateNoise）。
 *
 * 算法（经典 MAD 噪声估计）：
 *  1. 把图分成 16×16 块，对每块算拉普拉斯响应 |4c - left - right - up - down|
 *  2. 取拉普拉斯绝对值的中位数，除以 0.6745 得到 √20·σ，再除以 √20≈4.472 得像素噪声 σ
 *     （原理：对高斯白噪声，拉普拉斯响应的标准差是 σ 的 √20 倍；MAD/0.6745 估标准差）
 *  3. 记录每块的平均信号 mv 和噪声方差 vv
 *  4. 按信号亮度分箱（0,1,2,4,8,...,65536），每箱取中位数（抗纹理干扰）
 *  5. 对所有箱做最小二乘拟合 vv = A·mv + B，A 钳制≥0，B 钳制≥0.05
 *
 * 为什么按亮度分箱：真实传感器噪声随信号增长（shot noise），全图一个 σ 不准；
 * 分箱后拟合出直线 σ²=A·x+B，A 是散粒噪声系数，B 是读出噪声。
 */
object NoiseEstimator {
    private const val BS = 16
    private val EDGES = floatArrayOf(0f, 1f, 2f, 4f, 8f, 16f, 32f, 64f, 128f, 256f, 512f, 1024f, 4096f, 65536f)

    /** 从单通道灰度图（Float）估计噪声模型。 */
    fun estimate(img: FloatArray, w: Int, h: Int): NoiseModel {
        val bx = w / BS
        val by = h / BS
        if (bx < 8 || by < 8) return NoiseModel(0f, 0.05f) // 图太小无法估计

        val mv = FloatArray(bx * by) { -1f }
        val vv = FloatArray(bx * by)

        for (ty in 0 until by) {
            for (tx in 0 until bx) {
                val x0 = tx * BS
                val y0 = ty * BS
                val lap = ArrayList<Float>(BS * BS)
                var sum = 0.0
                var cnt = 0
                for (y in y0 + 1 until y0 + BS - 1) {
                    for (x in x0 + 1 until x0 + BS - 1) {
                        val idx = y * w + x
                        val c = img[idx]
                        val d = 4f * c - img[idx - 1] - img[idx + 1] - img[idx - w] - img[idx + w]
                        lap.add(abs(d))
                        sum += c
                        cnt++
                    }
                }
                if (cnt < 32) continue
                val sig = median(lap) / 0.6745f  // = √20·σ
                val sp = sig / 4.4721f            // 像素噪声 σ
                val i = ty * bx + tx
                mv[i] = (sum / cnt).toFloat()
                vv[i] = sp * sp
            }
        }

        // 按信号分箱取中位数
        val bm = ArrayList<Float>()
        val bv = ArrayList<Float>()
        for (e in 0 until EDGES.size - 1) {
            val ms = ArrayList<Float>()
            val vs = ArrayList<Float>()
            for (i in mv.indices) {
                if (mv[i] < 0f) continue
                if (mv[i] >= EDGES[e] && mv[i] < EDGES[e + 1]) {
                    ms.add(mv[i]); vs.add(vv[i])
                }
            }
            if (ms.size < 6) continue
            bm.add(median(ms)); bv.add(median(vs))
        }
        if (bm.size < 2) return NoiseModel(0f, 0.05f)

        // 最小二乘拟合 vv = A·mv + B
        var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0
        val n = bm.size.toDouble()
        for (i in bm.indices) {
            sx += bm[i]; sy += bv[i]
            sxx += bm[i].toDouble() * bm[i]
            sxy += bm[i].toDouble() * bv[i]
        }
        val den = n * sxx - sx * sx
        if (kotlin.math.abs(den) < 1e-6) return NoiseModel(0f, 0.05f)
        var a = ((n * sxy - sx * sy) / den).toFloat()
        var b = ((sy - a * sx) / n).toFloat()
        if (a < 0f) a = 0f
        if (b < 0.05f) b = 0.05f
        return NoiseModel(a, b)
    }

    private fun median(list: ArrayList<Float>): Float {
        if (list.isEmpty()) return 0f
        val s = list.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 0) (s[mid - 1] + s[mid]) / 2f else s[mid]
    }
}
