package com.dancecam.recorder.comp

/**
 * 鬼影剔除（HDR+ 噪声归一化多帧合并）。
 *
 * 原理：对每个 tile/像素，计算参考帧与其余各帧的均方差 MS，
 * 用 burstMerge 的噪声归一化权重 w = exp(-max(0,MS-2σ²)/d0²)：
 *  - 静止区域（MS≈噪声底）→ w≈1 → 多帧平均压噪
 *  - 运动物体（MS≫噪声底）→ w≈0 → 该帧被剔除，不产生鬼影
 *
 * 有效帧数 = 1(参考帧) + Σw_k，反映实际参与合并的帧数（信噪比提升的度量）。
 */
data class MergeResult(val value: Float, val effectiveFrames: Float)

object GhostRejection {
    fun merge(
        ref: Float,
        others: List<Float>,
        meanSqDiffs: List<Float>,
        meanSig: Float,
        nm: NoiseModel,
    ): MergeResult {
        var sum = ref
        var wsum = 1f // 参考帧权重恒为1
        for (i in others.indices) {
            val ms = meanSqDiffs.getOrElse(i) { 1e12f }
            val w = BurstMerge.tileWeight(ms, meanSig, nm)
            sum += w * others[i]
            wsum += w
        }
        return MergeResult(sum / wsum, wsum)
    }
}
