package com.dancecam.recorder

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dancecam.recorder.overlay.FloatingOverlay
import com.dancecam.recorder.record.RecordService
import com.dancecam.recorder.ui.screens.AboutScreen
import com.dancecam.recorder.ui.screens.DebugCameraScreen
import com.dancecam.recorder.ui.screens.HomeScreen
import com.dancecam.recorder.ui.screens.StorageScreen
import com.dancecam.recorder.ui.theme.DanceCamTheme

private enum class Page { HOME, STORAGE, ABOUT, DEBUG }

class MainActivity : ComponentActivity() {

    private var serviceRef: RecordService? = null
    private var overlay: FloatingOverlay? = null
    private var bound = false
    private var isRecordingUI by mutableStateOf(false)
    private var pendingMuted = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val service = (binder as RecordService.LocalBinder).service()
            serviceRef = service
            // overlay 只创建一次； connection 复用时不再重建
            if (overlay == null) {
                overlay = FloatingOverlay(this@MainActivity, service) { stopRecording() }
            }
            service.startRecording(pendingMuted)
            overlay?.show()
            isRecordingUI = true
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceRef = null
            bound = false
        }
    }

    private val finishReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // 真正结束录制时才发 SAVED（切摄不再误发）。复位主页按钮。
            // 注意：不在这里 hide 浮窗——浮窗里点结束时由 finishSequence 播完动画再 hide；
            // 主页点结束时由 endRecording() 负责 hide。这里只管按钮状态，幂等。
            isRecordingUI = false
            // 释放对旧 Service 的绑定，确保下次点「开始录制」能干净地重新 bind
            if (bound) {
                runCatching { unbindService(connection) }
                bound = false
            }
            serviceRef = null
        }
    }

    private val requestPerms = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) startServiceAndOverlay()
        else Toast.makeText(this, "需要权限才能录制", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 状态栏颜色与应用顶部一致（浅色 #F5F5F5），深色图标，不再是突兀的灰色
        window.statusBarColor = android.graphics.Color.parseColor("#F5F5F5")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            window.decorView.systemUiVisibility =
                android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
        val filter = IntentFilter(RecordService.ACTION_SAVED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(finishReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(finishReceiver, filter)
        }
        setContent {
            DanceCamTheme {
                var page by remember { mutableStateOf(Page.HOME) }
                var muted by remember { mutableStateOf(false) }

                Box(modifier = Modifier.fillMaxSize()) {
                    when (page) {
                        Page.HOME -> HomeScreen(
                            muted = muted,
                            onToggleMuted = { muted = !muted },
                            onStart = {
                                pendingMuted = muted
                                ensurePermissionsThenStart()
                            },
                            onAbout = { page = Page.ABOUT },
                            recording = isRecordingUI,
                            onStop = { stopRecording() },
                        )
                        Page.STORAGE -> StorageScreen()
                        Page.ABOUT -> AboutScreen(
                            onBack = { page = Page.HOME },
                            onDebug = { page = Page.DEBUG },
                        )
                        Page.DEBUG -> DebugCameraScreen(onExit = { page = Page.HOME })
                    }
                    // Debug 模式全屏显示相机，不显示底栏
                    if (page != Page.DEBUG) {
                        BottomBar(
                            modifier = Modifier.align(Alignment.BottomCenter),
                            current = page,
                        ) { page = it }
                    }
                }
            }
        }
    }

    private fun ensurePermissionsThenStart() {
        val missing = com.dancecam.recorder.util.PermissionGate.missing(this)
        if (missing.isEmpty()) { startServiceAndOverlay(); return }
        val runtime = mutableListOf<String>()
        if ("camera" in missing) runtime.add(Manifest.permission.CAMERA)
        if ("mic" in missing) runtime.add(Manifest.permission.RECORD_AUDIO)
        if ("notif" in missing && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runtime.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (runtime.isNotEmpty()) requestPerms.launch(runtime.toTypedArray())
        else if ("overlay" in missing) {
            com.dancecam.recorder.util.PermissionGate.openOverlaySettings(this)
            Toast.makeText(this, "请开启悬浮窗权限后返回", Toast.LENGTH_LONG).show()
        }
    }

    private fun startServiceAndOverlay() {
        if (!com.dancecam.recorder.util.PermissionGate.canDrawOverlays(this)) {
            com.dancecam.recorder.util.PermissionGate.openOverlaySettings(this)
            return
        }
        // 已绑定则直接复用，避免 bindService 不再回调 onServiceConnected
        if (bound && serviceRef != null) {
            serviceRef?.startRecording(pendingMuted)
            overlay?.show()
            isRecordingUI = true
            return
        }
        val intent = Intent(this, RecordService::class.java)
        startForegroundService(intent)
        bindService(intent, connection, Context.BIND_AUTO_CREATE)
        bound = true
    }

    /**
     * 主页「结束录制」按钮：停录 + 关浮窗 + 复位按钮。
     * 浮窗内 finishSequence 结束时的 onFinished 也走这里（此时 forceStop/hide 已做，幂等）。
     */
    private fun stopRecording() {
        serviceRef?.forceStop()          // 停引擎 → finalize → 发 SAVED
        overlay?.hide()                  // 关浮窗（主页结束时没有动画，直接关）
        overlay = null
        isRecordingUI = false
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(finishReceiver) }
        if (bound) runCatching { unbindService(connection) }
        bound = false
        overlay?.hide()
        super.onDestroy()
    }
}

@androidx.compose.runtime.Composable
private fun BottomBar(modifier: Modifier, current: Page, onSelect: (Page) -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth().background(Color(0xFFF3F3F3))
            .padding(vertical = 10.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarItem(painterResource(R.drawable.ic_home), "首页", current == Page.HOME || current == Page.ABOUT) {
            onSelect(Page.HOME)
        }
        BarItem(painterResource(R.drawable.ic_folder), "储存", current == Page.STORAGE) {
            onSelect(Page.STORAGE)
        }
    }
}

@androidx.compose.runtime.Composable
private fun BarItem(
    icon: androidx.compose.ui.graphics.painter.Painter,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable { onClick() }.padding(horizontal = 24.dp)) {
        Icon(icon, contentDescription = label, tint = if (active) Color(0xFF00A88F) else Color(0xFF999999),
            modifier = Modifier.size(22.dp))
        Spacer(Modifier.size(2.dp))
        Text(label, color = if (active) Color(0xFF00A88F) else Color(0xFF999999), fontSize = 11.sp)
    }
}
