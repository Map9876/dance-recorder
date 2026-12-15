package com.dancecam.recorder.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

/**
 * Debug 裸相机：全屏显示相机，验证原生 CameraX 自动曝光。
 * 纯默认绑定，零 CaptureRequest 干预；点画面明/暗处触发原生 AE 点测光 + 对焦，
 * 并显示一个"对焦框"动画（原生 CameraX 不画，这里自己画，模仿系统相机）。
 */
@Composable
fun DebugCameraScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasCamera = granted }

    var bare by remember { mutableStateOf(com.dancecam.recorder.util.DebugPrefs.isBare(context)) }
    var evText by remember { mutableStateOf("正在读取曝光状态…") }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var marker by remember { mutableStateOf<Offset?>(null) }
    var markerVersion by remember { mutableStateOf(0) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (!hasCamera) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Text("Debug 相机需要相机权限", color = Color.White, fontSize = 16.sp)
                Spacer(Modifier.height(16.dp))
                Text("点此授权", color = Color(0xFF4FC3F7), fontSize = 15.sp,
                    modifier = Modifier.clickable { permLauncher.launch(Manifest.permission.CAMERA) })
            }
        } else {
            if (bare) {
                DebugPreviewView(context, lifecycleOwner, withVideo = false,
                    onCamera = { cameraRef = it }, onEv = { evText = it })
            } else {
                DebugPreviewView(context, lifecycleOwner, withVideo = true,
                    onCamera = { cameraRef = it }, onEv = { evText = it })
            }

            // 透明触摸层：点哪对焦 + 显示对焦框（顶部信息栏在其上层，按钮仍可点）
            Box(Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures { offset ->
                    val cam = cameraRef
                    if (cam != null) {
                        val factory = SurfaceOrientedMeteringPointFactory(size.width.toFloat(), size.height.toFloat())
                        val point = factory.createPoint(offset.x, offset.y)
                        val action = FocusMeteringAction.Builder(
                            point,
                            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                        ).setAutoCancelDuration(3, java.util.concurrent.TimeUnit.SECONDS).build()
                        cam.cameraControl.startFocusAndMetering(action)
                    }
                    marker = offset
                    markerVersion++
                }
            })

            marker?.let { off ->
                key(markerVersion) {
                    FocusMarker(off) { marker = null }
                }
            }
        }

        Column(
            Modifier.fillMaxWidth().background(Color(0x99000000)).padding(12.dp)
                .align(Alignment.TopCenter),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("‹ 退出 Debug", color = Color.White, fontSize = 14.sp,
                    modifier = Modifier.clickable { onExit() })
                Spacer(Modifier.weight(1f))
                Text(
                    if (bare) "裸相机 · 纯原生" else "当前版 · 录制管线",
                    color = Color(0xFF4FC3F7), fontSize = 13.sp,
                    modifier = Modifier.clickable {
                        cameraRef = null
                        marker = null
                        com.dancecam.recorder.util.DebugPrefs.setBare(context, !bare)
                        bare = !bare
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text("点画面明处/暗处 → 原生 AE 按该点自动测光对焦", color = Color(0xFFCCCCCC), fontSize = 11.sp)
            Text(evText, color = Color(0xFF9CCC65), fontSize = 11.sp)
        }
    }
}

/** 对焦框动画（模仿系统相机的黄色取景框）：先收缩定位，再淡出。 */
@Composable
private fun FocusMarker(offset: Offset, onDone: () -> Unit) {
    var start by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(60); start = true
        delay(620); done = true
        delay(280); onDone()
    }
    val scale by animateFloatAsState(
        targetValue = if (done) 1.25f else if (start) 1f else 1.4f,
        animationSpec = tween(if (done) 240 else 200),
    )
    val alpha by animateFloatAsState(
        targetValue = if (!start || done) 0f else 1f,
        animationSpec = tween(if (done) 260 else 140),
    )
    Box(
        Modifier
            .offset { IntOffset((offset.x - 36).toInt(), (offset.y - 36).toInt()) }
            .size(72.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha }
            .border(2.dp, Color(0xFFFFD54F), RoundedCornerShape(4.dp)),
    )
}

/** 裸相机 PreviewView。切换时由 DisposableEffect 解绑，避免重复绑定冲突闪退。 */
@Composable
private fun DebugPreviewView(
    context: android.content.Context,
    lifecycleOwner: LifecycleOwner,
    withVideo: Boolean,
    onCamera: (Camera) -> Unit,
    onEv: (String) -> Unit,
) {
    val localProvider = remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(withVideo) {
        onDispose { localProvider.value?.unbindAll() }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            PreviewView(ctx).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }.also { pv ->
                lifecycleOwner.lifecycleScope.launch {
                    val provider = ProcessCameraProvider.getInstance(ctx).await()
                    localProvider.value = provider
                    provider.unbindAll() // 绑定前先清理，避免切换瞬间两路 use case 冲突
                    val preview = Preview.Builder().build()
                    preview.setSurfaceProvider(pv.surfaceProvider)
                    val camera = if (withVideo) {
                        val recorder = androidx.camera.video.Recorder.Builder()
                            .setQualitySelector(
                                androidx.camera.video.QualitySelector.from(androidx.camera.video.Quality.HIGHEST)
                            ).build()
                        val vc: androidx.camera.video.VideoCapture<androidx.camera.video.Recorder> =
                            androidx.camera.video.VideoCapture.withOutput(recorder)
                        provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, vc)
                    } else {
                        provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                    }
                    onCamera(camera)
                    val state = camera.cameraInfo.exposureState
                    onEv(
                        if (state != null) {
                            "EV=[${state.exposureCompensationRange.lower},${state.exposureCompensationRange.upper}] " +
                                "当前=${state.exposureCompensationIndex} 支持补偿=${state.isExposureCompensationSupported}"
                        } else "该相机未报告曝光状态"
                    )
                }
            }
        },
    )
}
