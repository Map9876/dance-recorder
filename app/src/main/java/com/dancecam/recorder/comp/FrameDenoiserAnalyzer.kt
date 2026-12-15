package com.dancecam.recorder.comp

import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong

/**
 * 接入 CameraX ImageAnalysis 的时域降噪分析器。
 *
 * 抓每一帧的 Y（亮度）平面 → 运动自适应时域降噪 → 把降噪结果写回 Y 平面。
 *
 * 注意：ImageAnalysis 的 ImageProxy 是只读的（planes 的 buffer 通常不可写回显示），
 * 所以这个类有两个作用：
 *  1. 实践验证降噪算法在真机帧流上运行（统计噪声抑制量，真机可看日志）
 *  2. 作为后续"自定义 MediaCodec 编码管线"的帧来源——那时降噪帧会被送进编码器
 *
 * 当前预览的闪烁已由 CameraController 的 AE_LOCK + 固定帧率 + 50Hz 防频闪解决；
 * 本分析器处理的是剩余的"帧间颗粒抖动"，是锦上添花的第二层。
 */
class FrameDenoiserAnalyzer(
    private val onStats: ((noiseReductionPct: Int) -> Unit)? = null,
) : ImageAnalysis.Analyzer {

    private var denoiser: YPlaneDenoiser? = null
    private val frameCount = AtomicLong(0)
    private var lastLogMs = 0L

    @Volatile
    var enabled = true

    override fun analyze(image: ImageProxy) {
        try {
            if (enabled && image.format == android.graphics.ImageFormat.YUV_420_888 && image.planes.isNotEmpty()) {
                val yPlane = image.planes[0]
                val buf = yPlane.buffer
                val w = yPlane.rowStride
                val h = image.height

                // 初始化/尺寸变化时重建降噪器
                val d = denoiser
                if (d == null || d.width != w) {
                    denoiser = YPlaneDenoiser(w, h)
                }

                val bytes = ByteArray(buf.remaining())
                buf.get(bytes)
                val before = bytes.clone()

                denoiser?.processInPlace(bytes)

                // 统计降噪量（供真机验证）
                if (frameCount.incrementAndGet() % 30L == 0L) {
                    val diff = meanAbsDiff(before, bytes)
                    val now = System.currentTimeMillis()
                    if (now - lastLogMs > 1000L) {
                        lastLogMs = now
                        val pct = ((diff / 255f) * 100f).toInt().coerceIn(0, 100)
                        Log.d(TAG, "帧${frameCount.get()}: 平均降噪幅度 ${pct}%")
                        onStats?.invoke(pct)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "analyze error: ${e.message}")
        } finally {
            image.close() // 必须关闭，否则帧流阻塞
        }
    }

    fun reset() { denoiser?.reset() }

    private fun meanAbsDiff(a: ByteArray, b: ByteArray): Float {
        val n = minOf(a.size, b.size)
        if (n == 0) return 0f
        var sum = 0L
        for (i in 0 until n) sum += kotlin.math.abs((a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF))
        return sum.toFloat() / n
    }

    companion object { private const val TAG = "FrameDenoiser" }
}
