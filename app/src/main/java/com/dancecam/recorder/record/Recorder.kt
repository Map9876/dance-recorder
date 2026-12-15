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
     * 供 CameraController 绑定 VideoCapture use case（纯默认）。
     * 曾用 Camera2Interop 设 NOISE_REDUCTION_MODE，但 VideoCapture.Builder 会改变视频编码配置，
     * 疑似导致视频"快放"回归；且硬件降噪对"明暗抽搐"帮助有限，故回退到纯默认。
     */
    fun videoCapture(): VideoCapture<androidx.camera.video.Recorder> =
        VideoCapture.withOutput(cameraXRecorder)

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
