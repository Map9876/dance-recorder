package com.dancecam.recorder.record

import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import com.dancecam.recorder.R
import com.dancecam.recorder.storage.VideoStoreLogic
import java.io.File

/**
 * 前台录制服务：持有录制引擎与相机控制器；常驻通知保证切后台/锁屏不中断；
 * MediaStore.Downloads 直接落盘；异常/onTaskRemoved 时 finalize 已写入段，不丢文件。
 */
class RecordService : LifecycleService() {

    inner class LocalBinder : Binder() {
        fun service(): RecordService = this@RecordService
    }

    private val binder = LocalBinder()
    val session = VideoSession()

    private val recorder = Recorder()
    private val cameraController = CameraController(this, recorder)

    private var currentUri: android.net.Uri? = null
    private var currentFd: ParcelFileDescriptor? = null
    private var withAudio = true
    private var boundPreview = false

    /**
     * 下一次 finalize 后要做什么。用一个明确的动作区分，避免用 session 状态机 + 布尔标志
     * 在多段录制（切摄）时错乱。
     * - NONE：被动结束（异常/系统停止），仍要复位 UI 但不切摄/不主动 stopSelf
     * - SWITCH_CAMERA：切摄导致的分段结束 → rebind 到新摄 + 开新段，【不发 SAVED】
     * - FINISH：用户点结束 → 发 SAVED + stopSelf
     */
    private enum class FinalizeAction { NONE, SWITCH_CAMERA, FINISH }
    private var finalizeAction = FinalizeAction.NONE

    companion object {
        const val CHANNEL_ID = "dancecam_record"
        const val ACTION_SAVED = "com.dancecam.recorder.SAVED"
        const val EXTRA_ERROR = "finalize_error"
    }

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return binder
    }

    private fun startAsForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(
                CHANNEL_ID, "录制", android.app.NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(android.app.NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_record_dot)
            .setContentTitle("录制中")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this, 1, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(1, notification)
        }
    }

    /** 悬浮窗创建 PreviewView 后注册，绑定相机。幂等。 */
    suspend fun attachPreview(view: PreviewView) {
        if (boundPreview) return
        cameraController.bind(this, view)
        boundPreview = true
    }

    /** 开始一段录制到系统 Downloads。返回是否成功启动。 */
    fun startRecording(audio: Boolean): Boolean {
        withAudio = audio
        val entry = createEntry() ?: return false
        currentUri = entry.first
        currentFd = entry.second
        val fd = entry.second ?: return false
        return recorder.start(this, fd, audio) { event -> onSegmentFinalized(event) }
    }

    /** 用户点结束录制：标记 FINISH 后停引擎，finalize 回调里发 SAVED + 结束服务。 */
    fun stopRecording() {
        if (!recorder.isRecording()) return
        finalizeAction = FinalizeAction.FINISH
        recorder.stop()
    }

    /** 结束录制兜底（浮窗动画用）：不依赖 session 状态，确保停引擎 + finalize 存盘。 */
    fun forceStop() = stopRecording()

    /** 点击对焦：x/y 为预览内像素坐标，w/h 为预览尺寸。 */
    fun focusAt(x: Float, y: Float, w: Float, h: Float) {
        cameraController.focusAt(x, y, w, h)
    }

    /**
     * 切前后摄。录制中：标记 SWITCH_CAMERA → 停旧段 → finalize 回调里 rebind 到新摄 + 开新段。
     * 关键：切摄的分段结束【绝不能发 SAVED 广播】——否则主页误以为录制结束，按钮错乱。
     */
    suspend fun switchFacing() {
        if (!recorder.isRecording()) {
            cameraController.switchFacing() // 没在录，直接切
            return
        }
        finalizeAction = FinalizeAction.SWITCH_CAMERA
        recorder.stop() // → onSegmentFinalized → rebind + 开新段（不发 SAVED）
    }

    private fun onSegmentFinalized(event: VideoRecordEvent.Finalize) {
        finalizeCurrentEntry()
        when (finalizeAction) {
            FinalizeAction.SWITCH_CAMERA -> {
                finalizeAction = FinalizeAction.NONE
                // 切摄：rebind 到新摄 + 开新段。不发 SAVED（主页保持"结束录制"状态）。
                cameraController.switchFacing()
                startRecording(withAudio)
            }
            FinalizeAction.FINISH -> {
                finalizeAction = FinalizeAction.NONE
                // 真正结束：通知主页复位按钮 + 结束服务
                sendBroadcast(Intent(ACTION_SAVED).putExtra(EXTRA_ERROR, event.error))
                stopSelf()
            }
            FinalizeAction.NONE -> {
                // 被动 finalize（异常/系统停止）：也复位 UI，但不切摄、不重复 stopSelf
                sendBroadcast(Intent(ACTION_SAVED).putExtra(EXTRA_ERROR, event.error))
            }
        }
    }

    private fun createEntry(): Pair<android.net.Uri?, ParcelFileDescriptor?> {
        val fileName = VideoStoreLogic.videoFileName(System.currentTimeMillis())
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, VideoStoreLogic.shareMimeType())
                put(MediaStore.Downloads.RELATIVE_PATH, VideoStoreLogic.RELATIVE_PATH)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            Pair(uri, uri?.let { contentResolver.openFileDescriptor(it, "w") })
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "随拍"
            )
            dir.mkdirs()
            val file = File(dir, fileName)
            val fd = ParcelFileDescriptor.open(
                file, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE
            )
            Pair(null, fd)
        }
    }

    private fun finalizeCurrentEntry() {
        currentFd?.close()
        currentFd = null
        currentUri?.let { uri ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                contentResolver.update(uri, values, null, null)
            }
        }
        currentUri = null
    }

    override fun onDestroy() {
        if (recorder.isRecording()) recorder.stop()
        finalizeCurrentEntry()
        cameraController.release()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (recorder.isRecording()) recorder.stop()
        finalizeCurrentEntry()
        super.onTaskRemoved(rootIntent)
    }
}
