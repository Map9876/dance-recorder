package com.dancecam.recorder.overlay

import kotlin.math.roundToInt

/** 悬浮窗可变的窗口几何。 */
data class WindowBox(var x: Int, var y: Int, var width: Int, var height: Int)

/** 悬浮窗拖拽/缩放/命中检测的纯逻辑，无 Android 依赖。 */
object OverlayGesture {

    /** 保证窗口至少 25% 留在屏内（四边的可离开上限为对应尺寸的 75%）。 */
    fun clampToScreen(box: WindowBox, screenW: Int, screenH: Int): WindowBox {
        val minX = -(box.width * 0.75f).roundToInt()
        val maxX = screenW - (box.width * 0.25f).roundToInt()
        val minY = -(box.height * 0.75f).roundToInt()
        val maxY = screenH - (box.height * 0.25f).roundToInt()
        return box.copy(
            x = box.x.coerceIn(minX, maxX),
            y = box.y.coerceIn(minY, maxY),
        )
    }

    fun applyDrag(box: WindowBox, dx: Int, dy: Int, screenW: Int, screenH: Int): WindowBox =
        clampToScreen(box.copy(x = box.x + dx, y = box.y + dy), screenW, screenH)

    /** 等比缩放：以宽度钳制后得到的实际比例应用到高度，再对高度钳制。 */
    fun applyScale(
        box: WindowBox,
        factor: Float,
        minW: Int,
        maxW: Int,
        minH: Int,
        maxH: Int,
    ): WindowBox {
        val targetW = (box.width * factor).roundToInt().coerceIn(minW, maxW)
        val actualScale = targetW.toFloat() / box.width.toFloat()
        val targetH = (box.height * actualScale).roundToInt().coerceIn(minH, maxH)
        return box.copy(width = targetW, height = targetH)
    }

    /** 命中检测。透明顶部比例区域的点击返回 false，使事件穿透到下层教程 app。 */
    fun hitTest(
        box: WindowBox,
        px: Int,
        py: Int,
        transparentTopRatio: Float = 0f,
    ): Boolean {
        if (px < box.x || px > box.x + box.width) return false
        if (py < box.y || py > box.y + box.height) return false
        val transparentTopPx = box.height * transparentTopRatio
        if (py < box.y + transparentTopPx) return false
        return true
    }
}
