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
    private var pendingRestart = false
    private var boundPreview = false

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

    /** 停止录制：状态机 STOPPING → 停引擎（finalize 回调里转 SAVED 并结束服务）。 */
    fun stopRecording() {
        if (session.isRecording()) {
            session.onStop()
            recorder.stop()
        }
    }

    /**
     * 结束录制兜底：不依赖 session 状态，直接停引擎。
     * recorder.stop() 内部 activeRecording?.stop() 本身幂等；
     * 即使 session 状态异常导致 stopRecording() 跳过，也能确保录制真正停止并 finalize 存盘。
     */
    fun forceStop() {
        runCatching { if (session.isRecording()) session.onStop() }
        recorder.stop() // 无论状态如何都停引擎，确保 finalize 存盘
    }

    /** 点击对焦：x/y 为预览内像素坐标，w/h 为预览尺寸。 */
    fun focusAt(x: Float, y: Float, w: Float, h: Float) {
        cameraController.focusAt(x, y, w, h)
    }

    /**
     * 切前后摄。录制中必须先停旧段、等 finalize 完成后再 rebind 切摄、最后开新段。
     * 关键：不能在 stop() 后立即 unbindAll——那会干扰正在 finalize 的录制，
     * 导致新段绑到错误的 use case（表现为"切摄后没录到"）。
     */
    suspend fun switchFacing() {
        if (!session.isRecording()) {
            cameraController.switchFacing() // 没在录，直接切
            return
        }
        // 录制中：置标志 + 只停录（不 rebind）。rebind 与开新段都放到 finalize 回调里做。
        pendingRestart = true
        recorder.stop() // → onSegmentFinalized → 里面 rebind + 开新段
    }

    private fun onSegmentFinalized(event: VideoRecordEvent.Finalize) {
        val ok = event.error == VideoRecordEvent.Finalize.ERROR_NONE
        finalizeCurrentEntry()
        sendBroadcast(Intent(ACTION_SAVED).putExtra(EXTRA_ERROR, event.error))

        if (session.phase == RecordPhase.STOPPING) {
            session.onSaved()
            stopSelf()
        } else if (pendingRestart) {
            pendingRestart = false
            cameraController.switchFacing() // 先 rebind 到新摄（此时旧段已 finalize 完毕）
            startRecording(withAudio)       // 再在新摄上开新段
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
