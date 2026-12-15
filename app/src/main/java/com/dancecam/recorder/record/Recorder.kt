package com.dancecam.recorder.record

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.camera.video.Recording
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileDescriptorOutputOptions
import androidx.camera.video.PendingRecording
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat

/**
 * 录制封装：CameraX Recorder 直接写视频到传入的 MediaStore fd。
 * 静音麦克风 = 不调用 withAudioEnabled()。
 *
 * 曝光/对焦全部交给 CameraX 默认行为（自动曝光 + 点击对焦），
 * 不做任何手动 AE_LOCK / 固定帧率干预——那些会破坏系统默认的自动曝光，
 * 还会让编码时间戳错乱导致视频"快放"。
 */
class Recorder {

    private val cameraXRecorder: androidx.camera.video.Recorder =
        androidx.camera.video.Recorder.Builder()
            .setQualitySelector(
                QualitySelector.from(
                    Quality.HIGHEST,
                    FallbackStrategy.higherQualityOrLowerThan(Quality.SD),
                )
            )
            .build()

    private var activeRecording: Recording? = null

    /**
     * 供 CameraController 绑定 VideoCapture use case。
     * @param noiseReductionMode 从设备支持列表查出的硬件降噪模式（FAST/HIGH_QUALITY），null=不设。
     *   这是调用手机 ISP 的帧内降噪（标准 Camera2 API），不锁曝光、不碰帧率。
     */
    fun videoCapture(noiseReductionMode: Int? = null): VideoCapture<androidx.camera.video.Recorder> {
        if (noiseReductionMode == null) return VideoCapture.withOutput(cameraXRecorder)
        return try {
            val builder = VideoCapture.Builder(cameraXRecorder)
            val ext = androidx.camera.camera2.interop.Camera2Interop.Extender(builder)
            ext.setCaptureRequestOption(
                android.hardware.camera2.CaptureRequest.NOISE_REDUCTION_MODE,
                noiseReductionMode,
            )
            builder.build()
        } catch (e: Exception) {
            // 机型不支持则退回默认
            VideoCapture.withOutput(cameraXRecorder)
        }
    }

    /** 兼容旧调用名：与 videoCapture() 相同。 */
    fun buildVideoCaptureWithInterop(): VideoCapture<androidx.camera.video.Recorder> =
        videoCapture()

    /**
     * 开始录制到 fd。withAudio=false 时静音麦克风。
     */
    fun start(
        context: Context,
        fd: ParcelFileDescriptor,
        withAudio: Boolean,
        onFinalize: (VideoRecordEvent.Finalize) -> Unit,
    ): Boolean {
        if (activeRecording != null) return false
        val output = FileDescriptorOutputOptions.Builder(fd).build()
        var pending: PendingRecording = cameraXRecorder.prepareRecording(context, output)
        if (withAudio) pending = pending.withAudioEnabled()
        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            if (event is VideoRecordEvent.Finalize) {
                activeRecording = null
                onFinalize(event)
            }
        }
        return true
    }

    fun stop() {
        activeRecording?.stop()
    }

    fun isRecording(): Boolean = activeRecording != null

    fun release() {
        activeRecording = null
    }
}
