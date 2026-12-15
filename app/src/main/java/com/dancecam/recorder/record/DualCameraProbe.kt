package com.dancecam.recorder.record

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log

/**
 * 相机能力探测（只读，不改任何相机状态）。
 * 探测：前后并发能力 + 后置逻辑相机的变焦范围/物理镜头数。
 * 是否可用取决于机型 HAL，必须真机探测，不能假设。
 */
data class DualCameraInfo(
    val featureConcurrent: Boolean,
    val combos: List<String>,
    val hasFrontBackPair: Boolean,
    val zoomRangeBack: String = "未知",
    val physicalLensCount: Int = 0,
    val lensDetails: List<String> = emptyList(),
) {
    val supported: Boolean get() = hasFrontBackPair
    val wideZoom: Boolean get() = try {
        zoomRangeBack.substringBefore("..").toFloat() < 1.0f
    } catch (e: Exception) { false }
    val multiLens: Boolean get() = physicalLensCount > 1 || wideZoom

    val summary: String get() = buildString {
        appendLine("【后置多摄】")
        if (physicalLensCount > 1) appendLine("物理镜头数: $physicalLensCount")
        appendLine("变焦范围: $zoomRangeBack")
        if (wideZoom) appendLine("→ 支持超广角(缩小<1x)")
        if (lensDetails.isNotEmpty()) appendLine("镜头: ${lensDetails.joinToString(" / ")}")
        appendLine()
        appendLine("【前后并发双摄】")
        if (hasFrontBackPair) appendLine("支持: ${combos.joinToString(" / ")}")
        else appendLine(if (featureConcurrent) "声明支持但无前后组合" else "不支持")
    }
}

object DualCameraProbe {
    private const val TAG = "CameraProbe"

    fun probe(context: Context): DualCameraInfo {
        val concurrency = if (android.os.Build.VERSION.SDK_INT >= 30) {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT)
        } else false

        var combos = listOf<String>()
        var hasFB = false
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            try {
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val raw = mutableListOf<String>()
                for (combo in cm.concurrentCameraIds) {
                    var front = false
                    var back = false
                    val names = combo.map { id ->
                        val c = cm.getCameraCharacteristics(id)
                        when (c.get(CameraCharacteristics.LENS_FACING)) {
                            CameraCharacteristics.LENS_FACING_FRONT -> { front = true; "前" }
                            CameraCharacteristics.LENS_FACING_BACK -> { back = true; "后" }
                            else -> "外"
                        }
                    }
                    if (front && back) hasFB = true
                    raw.add(names.joinToString("+"))
                }
                combos = raw
            } catch (e: Exception) { Log.e(TAG, "concurrent probe failed", e) }
        }

        var zoomRange = "未知"
        var physicalCount = 0
        val lensDetails = mutableListOf<String>()
        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            for (id in cm.cameraIdList) {
                val c = cm.getCameraCharacteristics(id)
                if (c.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) continue
                val logical = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) == true
                val range = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                if (range != null) zoomRange = "${range.lower}..${range.upper}"
                if (logical) {
                    val phys = c.getPhysicalCameraIds()
                    physicalCount = phys.size
                    for (pid in phys) {
                        val pc = cm.getCameraCharacteristics(pid)
                        val fl = pc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
                        fl?.let { lensDetails.add("物理$pid ${String.format("%.1f", it)}mm") }
                    }
                }
                break
            }
        } catch (e: Exception) { Log.e(TAG, "multi-lens probe failed", e) }

        Log.d(TAG, "concurrency=$concurrency combos=$combos zoom=$zoomRange phys=$physicalCount")
        return DualCameraInfo(concurrency, combos, hasFB, zoomRange, physicalCount, lensDetails)
    }
}
