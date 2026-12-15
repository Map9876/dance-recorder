package com.dancecam.recorder.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import com.dancecam.recorder.R
import com.dancecam.recorder.MorphAnimation
import com.dancecam.recorder.record.RecordService
import com.dancecam.recorder.ui.theme.BrandCyan
import com.dancecam.recorder.ui.theme.RecordRed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 悬浮窗。交互全部收敛在浮窗内部，避免依赖广播链路导致按钮失效。
 * - 胶囊态：点一下展开；长按结束。
 * - 展开态：⟳ 切前后摄、⤡ 收起、「结束录制」→ 内部 finishSequence（停录+动画+关闭）。
 */
class FloatingOverlay(
    private val activity: ComponentActivity,
    private val service: RecordService,
    onFinished: () -> Unit,   // 通知 Activity 复位 UI（不再负责动画）
) {
    private var onFinished: () -> Unit = onFinished

    private val wm = activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var composeView: ComposeView? = null
    private var previewViewRef: PreviewView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var finishing = false

    private var expanded by mutableStateOf(false)
    private var progress by mutableStateOf(0f)
    private var finishScale by mutableStateOf(1f)
    private var finishAlpha by mutableStateOf(1f)

    fun show() {
        if (composeView != null) return
        finishing = false
        finishScale = 1f
        finishAlpha = 1f
        expanded = false
        progress = 0f
        val cv = ComposeView(activity).apply {
            setViewTreeLifecycleOwner(activity)
            setViewTreeViewModelStoreOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setContent { OverlayContent() }
        }
        composeView = cv
        val p = WindowManager.LayoutParams(
            dpToPx(MorphAnimation.capsule.width), dpToPx(MorphAnimation.capsule.height),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 24; y = 120 }
        layoutParams = p
        wm.addView(cv, p)
    }

    fun hide() {
        composeView?.let { runCatching { wm.removeView(it) } }
        composeView = null
        previewViewRef = null
    }

    private fun setPhase(toExpanded: Boolean) {
        if (expanded == toExpanded || finishing) return
        expanded = toExpanded
        resizeContainer(toExpanded)
        activity.lifecycleScope.launch {
            val from = progress
            val target = if (toExpanded) 1f else 0f
            val startMs = System.currentTimeMillis()
            while (true) {
                val t = ((System.currentTimeMillis() - startMs).toFloat() / MorphAnimation.DURATION_MS).coerceIn(0f, 1f)
                val eased = if (target >= from) MorphAnimation.easeAt(t) else 1f - MorphAnimation.easeAt(1f - t)
                progress = from + (target - from) * eased
                if (t >= 1f) break
                delay(16)
            }
        }
    }

    /** 点「结束录制」/长按：停录 + 播放穿梭动画 + 关闭浮窗 + 通知 Activity。 */
    private fun finishSequence() {
        if (finishing) return
        finishing = true
        service.forceStop()              // 强制停录（兜底，不依赖 session 状态），确保 finalize 存盘
        val p = layoutParams
        val startX = p?.x ?: 24
        val startY = p?.y ?: 120
        val dm = activity.resources.displayMetrics
        val destX = (dm.widthPixels / 2) - (dpToPx(MorphAnimation.capsule.width) / 2)
        val destY = dm.heightPixels - dpToPx(180f)
        activity.lifecycleScope.launch {
            val startMs = System.currentTimeMillis()
            val dur = MorphAnimation.DURATION_MS + 120L
            while (true) {
                val t = ((System.currentTimeMillis() - startMs).toFloat() / dur).coerceIn(0f, 1f)
                val e = MorphAnimation.easeAt(t)
                val scale = if (t < 0.25f) 1f + 0.12f * (t / 0.25f)
                            else 1.12f + (0.18f - 1.12f) * MorphAnimation.easeAt((t - 0.25f) / 0.75f)
                val move = if (t < 0.25f) 0f else MorphAnimation.easeAt((t - 0.25f) / 0.75f)
                finishScale = scale
                finishAlpha = if (t < 0.55f) 1f else 1f - ((t - 0.55f) / 0.45f).coerceIn(0f, 1f)
                if (p != null) {
                    p.x = (startX + (destX - startX) * move).toInt()
                    p.y = (startY + (destY - startY) * move).toInt()
                    runCatching { wm.updateViewLayout(composeView, p) }
                }
                if (t >= 1f) break
                delay(16)
            }
            hide()
            onFinished()
        }
    }

    // 保留 public 方法名供兼容（内部转发）
    fun playFinishAnimation(onEnd: () -> Unit) {
        onFinished = onEnd
        finishSequence()
    }

    private fun resizeContainer(toExpanded: Boolean) {
        val p = layoutParams ?: return
        val spec = if (toExpanded) MorphAnimation.expanded else MorphAnimation.capsule
        p.width = dpToPx(spec.width); p.height = dpToPx(spec.height)
        runCatching { wm.updateViewLayout(composeView, p) }
    }

    private fun dpToPx(dp: Float): Int = (dp * activity.resources.displayMetrics.density).toInt()

    @Composable
    private fun OverlayContent() {
        val spec = MorphAnimation.interpolate(MorphAnimation.capsule, MorphAnimation.expanded, progress)
        val shape = RoundedCornerShape(spec.corner.dp)
        val surface = Color(0xFFF5F5F5).copy(alpha = spec.alpha)
        Box(
            modifier = Modifier
                .size(spec.width.dp, spec.height.dp)
                .graphicsLayer(scaleX = finishScale, scaleY = finishScale, alpha = finishAlpha)
                .shadow(8.dp, shape)
                .clip(shape)
                .background(surface)
                // 父 Box 只处理拖动（detectDragGestures 不消费 tap，不会挡子按钮）。
                // ★ 关键修复：对焦的 detectTapGestures 不能放在父 Box——
                //   它会和「结束录制」按钮的 clickable 竞争，抢先消费点击导致按钮失效、浮窗不关。
                //   对焦 tap 已移到下面的 AndroidView(PreviewView) 上（按钮在其上层，点击优先到按钮）。
                .pointerInput(Unit) {
                    detectDragGestures { _, dragAmount ->
                        if (finishing) return@detectDragGestures
                        val p = layoutParams ?: return@detectDragGestures
                        val moved = OverlayGesture.applyDrag(
                            WindowBox(p.x, p.y, p.width, p.height),
                            dragAmount.x.toInt(), dragAmount.y.toInt(),
                            activity.resources.displayMetrics.widthPixels,
                            activity.resources.displayMetrics.heightPixels,
                        )
                        p.x = moved.x; p.y = moved.y
                        runCatching { wm.updateViewLayout(composeView, p) }
                    }
                },
        ) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).also { pv ->
                        previewViewRef = pv
                        activity.lifecycleScope.launch { service.attachPreview(pv) }
                    }
                },
                // 对焦点测光只绑在预览区域；结束/切摄/收起按钮在更上层，不受影响。
                modifier = Modifier.fillMaxSize()
                    .background(if (expanded) Color.Transparent else surface)
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { offset ->
                            if (expanded && !finishing) {
                                val density = activity.resources.displayMetrics.density
                                val w = MorphAnimation.expanded.width * density
                                val h = MorphAnimation.expanded.height * density
                                service.focusAt(offset.x * density, offset.y * density, w, h)
                            }
                        })
                    },
            )
            if (!expanded) CapsuleFace() else ExpandedFace()
        }
    }

    @Composable
    private fun CapsuleFace() {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 14.dp)
                .clickable { setPhase(true) },   // 胶囊点一下展开（明确消费）
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp)).background(RecordRed))
            Spacer(Modifier.size(8.dp))
            Text("REC", color = Color(0xFF333333), fontSize = 14.sp)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF333333))
                .clickable { finishSequence() })  // 胶囊上的方块 = 结束
        }
    }

    @Composable
    private fun ExpandedFace() {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(4.dp)) {
                Spacer(Modifier.weight(1f))
                // 深色图标 + 浅色圆底，去掉黑条（用户不要黑色）
                Box(Modifier.size(36.dp).padding(4.dp).clip(RoundedCornerShape(18.dp))
                    .background(Color(0xDDFFFFFF)).clickable { activity.lifecycleScope.launch { service.switchFacing() } },
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_switch_camera), contentDescription = "切摄",
                        tint = Color(0xFF333333), modifier = Modifier.size(20.dp))
                }
                Box(Modifier.size(36.dp).padding(4.dp).clip(RoundedCornerShape(18.dp))
                    .background(Color(0xDDFFFFFF)).clickable { setPhase(false) },
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_collapse), contentDescription = "收起",
                        tint = Color(0xFF333333), modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.fillMaxWidth().padding(10.dp).height(44.dp)
                    .clip(RoundedCornerShape(22.dp)).background(RecordRed)
                    .clickable { finishSequence() },   // 明确消费点击，直接结束
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_stop), contentDescription = null, tint = Color.White,
                        modifier = Modifier.size(18.dp))
                    Text("结束录制", color = Color.White, fontSize = 15.sp)
                }
            }
        }
    }
}
