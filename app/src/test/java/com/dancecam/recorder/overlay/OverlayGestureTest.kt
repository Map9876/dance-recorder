package com.dancecam.recorder.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayGestureTest {

    @Test
    fun clampToScreen_pullsPartiallyOffscreenBoxBack() {
        val box = WindowBox(x = 1000, y = -40, width = 200, height = 100)
        val clamped = OverlayGesture.clampToScreen(box, 1080, 1920)
        // 至少 25% 留在屏内：x 最大值 = screenW - width/4
        assertTrue("x clamped into screen", clamped.x <= 1080 - 200 / 4)
        // 至少 25% 留屏内 → y 最低可到 -(height*0.75) = -75
        assertTrue("y keeps at least 25% on screen", clamped.y >= -(100 * 0.75f).toInt())
    }

    @Test
    fun clampToScreen_keepsFullyVisibleBox() {
        val box = WindowBox(x = 100, y = 100, width = 200, height = 100)
        val clamped = OverlayGesture.clampToScreen(box, 1080, 1920)
        assertEquals(100, clamped.x)
        assertEquals(100, clamped.y)
    }

    @Test
    fun applyDrag_movesThenClamps() {
        val box = WindowBox(x = 100, y = 100, width = 200, height = 100)
        val moved = OverlayGesture.applyDrag(box, 50, -30, 1080, 1920)
        assertEquals(150, moved.x)
        assertEquals(70, moved.y)
    }

    @Test
    fun applyScale_respectsMinMax() {
        val box = WindowBox(x = 0, y = 0, width = 200, height = 150)
        val big = OverlayGesture.applyScale(box, 5f, 120, 400, 56, 600)
        assertEquals(400, big.width)
        assertEquals(300, big.height)
        val small = OverlayGesture.applyScale(box, 0.1f, 120, 400, 56, 600)
        assertEquals(120, small.width)
        assertEquals(90, small.height)
    }

    @Test
    fun hitTest_matchesInsideBox() {
        val box = WindowBox(x = 100, y = 100, width = 200, height = 100)
        assertTrue(OverlayGesture.hitTest(box, 200, 150))
        assertFalse(OverlayGesture.hitTest(box, 50, 150))
        assertFalse(OverlayGesture.hitTest(box, 200, 250))
    }

    @Test
    fun hitTest_transparentTopRegionReturnsFalse() {
        val box = WindowBox(x = 100, y = 100, width = 200, height = 100)
        // 顶部 20% 透明：y in [100,120) 命中返回 false
        assertFalse(OverlayGesture.hitTest(box, 200, 110, transparentTopRatio = 0.2f))
        assertTrue(OverlayGesture.hitTest(box, 200, 130, transparentTopRatio = 0.2f))
    }
}
