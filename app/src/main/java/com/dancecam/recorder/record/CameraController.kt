package com.dancecam.recorder.record

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExtendableBuilder
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.guava.await

/**
 * 管理 CameraX。
 * - 曝光：纯系统默认自动 AE，不锁曝光、不固定帧率（那些会破坏自动曝光/导致视频快放）。
 * - 防频闪：绑定期设 50Hz 防工频频闪（仅此一项，不影响帧率/时间戳）。
 * - 对焦：点哪对焦（SurfaceOrientedMeteringPointFactory + 只 AF）。
 * - 切摄：分两步——切 facing 后 rebind；停录/重录的时序由 RecordService 在 finalize 回调里编排。
 */
class CameraController(
    private val context: Context,
    private val recorder: Recorder,
) {
    private var provider: ProcessCameraProvider? = null
    private var facing: CameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
    private var lifecycleOwner: LifecycleOwner? = null
    private var previewView: PreviewView? = null
    private var camera: Camera? = null

    suspend fun bind(owner: LifecycleOwner, view: PreviewView) {
        provider = ProcessCameraProvider.getInstance(context).await()
        lifecycleOwner = owner
        previewView = view
        rebind()
    }

    /** 重新绑定相机（切摄/初始化都走这里）。 */
    fun rebind() {
        val p = provider ?: return
        val owner = lifecycleOwner ?: return
        val view = previewView ?: return

        val previewBuilder = Preview.Builder()
        applyAntibanding(previewBuilder)
        val preview = previewBuilder.build().also { it.setSurfaceProvider(view.surfaceProvider) }

        val videoCapture = recorder.videoCapture(queryNoiseReductionMode())

        p.unbindAll()
        camera = p.bindToLifecycle(owner, facing, preview, videoCapture)
    }

    /**
     * 从设备实际支持列表里查硬件降噪模式（参考 Hassle-Kam / O1O.java 的做法，不写死）。
     * 优先 FAST（实时、不影响帧率），其次 HIGH_QUALITY。两者都没有则 null（用默认）。
     * 注意：NOISE_REDUCTION_MODE 是帧内硬件降噪，只压颗粒噪点，
     * 对"明暗抽搐"（AE 震荡）帮助有限——那主要靠系统 AE。
     */
    private fun queryNoiseReductionMode(): Int? {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
            val wantFacing = if (facing == CameraSelector.DEFAULT_FRONT_CAMERA) {
                CameraCharacteristics.LENS_FACING_FRONT
            } else {
                CameraCharacteristics.LENS_FACING_BACK
            }
            for (id in cm.cameraIdList) {
                val chars = cm.getCameraCharacteristics(id)
                if (chars.get(CameraCharacteristics.LENS_FACING) != wantFacing) continue
                val modes = chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
                    ?: return null
                return when {
                    modes.contains(CaptureRequest.NOISE_REDUCTION_MODE_FAST) ->
                        CaptureRequest.NOISE_REDUCTION_MODE_FAST
                    modes.contains(CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY) ->
                        CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
                    else -> null
                }
            }
            null
        } catch (e: Exception) {
            null
        }
    }

    /** 仅加 50Hz 防工频频闪。不设帧率、不锁曝光——这两项会破坏自动曝光/导致快放。 */
    private fun applyAntibanding(builder: ExtendableBuilder<*>) {
        try {
            val ext = Camera2Interop.Extender(builder)
            ext.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_ANTIBANDING_MODE,
                CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_50HZ,
            )
        } catch (e: Exception) {
            // 部分机型不支持，忽略
        }
    }

    /**
     * 点击对焦：只做 AF，曝光仍由系统自动 AE 统一管理。
     */
    fun focusAt(x: Float, y: Float, w: Float, h: Float) {
        val cam = camera ?: return
        try {
            val factory = androidx.camera.core.SurfaceOrientedMeteringPointFactory(w, h)
            val point: MeteringPoint = factory.createPoint(x, y)
            val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
                .setAutoCancelDuration(3, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            cam.cameraControl.startFocusAndMetering(action)
        } catch (e: Exception) {
        }
    }

    /** 切换前后摄（只改 facing + rebind，不碰录制）。停录/重录由 RecordService 编排。 */
    fun switchFacing() {
        facing = if (facing == CameraSelector.DEFAULT_FRONT_CAMERA) {
            CameraSelector.DEFAULT_BACK_CAMERA
        } else {
            CameraSelector.DEFAULT_FRONT_CAMERA
        }
        rebind()
    }

    fun isFrontFacing(): Boolean = facing == CameraSelector.DEFAULT_FRONT_CAMERA

    fun release() {
        provider?.unbindAll()
        provider = null
    }
}
