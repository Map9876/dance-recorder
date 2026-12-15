package com.dancecam.recorder.comp

import kotlin.math.exp
import kotlin.math.max

/**
 * 噪声模型 σ² = A·x + B（x=信号强度，A=散粒噪声系数，B=读出噪声系数）。
 * 来自 HDR+ / raw-camera 的 estimateNoise 实测标定模型。
 */
data class NoiseModel(val a: Float, val b: Float) {
    fun sigma2(signal: Float): Float = a * signal + b
}

/**
 * HDR+ 多帧合并 · 噪声归一化鲁棒权重。
 *
 * 依据论文：Hasinoff et al., "Burst photography for HDR and low-light imaging",
 * SIGGRAPH Asia 2016；以及开源实现 wzy2233/raw-camera 的 tileWeight。
 *
 * 核心思想（复刻要点）：
 *  - 直接对 MS（两帧均方差）算权重会把噪声误判成运动：即使完全对齐静止，
 *    MS 也等于两帧噪声之差（随亮度增大 10 倍），导致亮部被误判"对不上"。
 *  - 先扣掉噪声项：dEff² = max(0, MS − 2σ²)，只把"超出噪声的部分"算作错位。
 *  - 权重 w = exp(−dEff² / d0²)，d0 = kTrustDist（对齐信任距离）。
 *  - 纯噪声区 dEff²=0 → w=1（合并满）；真错位 MS≫2σ² → 噪声项可忽略 → w 与旧式一致。
 *
 * 这是"只增不减"的改进：不会因放宽而引入重影。
 */
object BurstMerge {
    /** 对齐信任距离（raw-camera 实测取 10；Google 参考实现取 d/8-10/8）。 */
    const val kTrustDist = 10f

    /** 哨兵值：tile 完全对不上时由对齐阶段写入，权重为 0。 */
    private const val NO_MATCH_SENTINEL = 1e11f

    /**
     * 计算一个 tile 的合并权重。
     * @param ms 两帧该 tile 的均方差（mean squared difference）
     * @param meanSig 该 tile 的平均信号强度（用于估噪声）
     * @param nm 噪声模型
     * @return [0,1] 权重
     */
    fun tileWeight(ms: Float, meanSig: Float, nm: NoiseModel): Float {
        if (ms >= NO_MATCH_SENTINEL) return 0f
        val sg2 = max(0.05f, nm.sigma2(meanSig))   // 噪声方差下限，防 0
        val vd = 2f * sg2                           // 两帧之差的噪声方差
        var dEff2 = ms - vd                         // 扣掉噪声
        if (dEff2 < 0f) dEff2 = 0f                  // 只增不减
        return exp(-dEff2 / (kTrustDist * kTrustDist))
    }

    /**
     * 加权平均合并：merged = (ref + Σ w_k·other_k) / (1 + Σ w_k)。
     * 参考帧权重恒为 1，其余帧按 tileWeight 给出的权重。
     */
    fun weightedAverage(ref: Float, others: List<Float>, weights: List<Float>): Float {
        var sum = ref
        var wsum = 1f
        for (i in others.indices) {
            val w = weights.getOrElse(i) { 0f }
            sum += w * others[i]
            wsum += w
        }
        return sum / wsum
    }
}
