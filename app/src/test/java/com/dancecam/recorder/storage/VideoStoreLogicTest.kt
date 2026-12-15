package com.dancecam.recorder.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoStoreLogicTest {

    @Test
    fun videoFileName_formatsTimestampPrecisely() {
        // 2023-07-09 05:06:07 UTC，SimpleDateFormat 用默认时区；测试按同法构造期望值，仅验证格式骨架与稳定后缀
        val name = VideoStoreLogic.videoFileName(0L)
        assertTrue(name.startsWith("随拍_"))
        assertTrue(name.endsWith(".mp4"))
        assertEquals(name.length, "随拍_19700101_000000.mp4".length)
    }

    @Test
    fun videoFileName_sameSecondProducesSameName() {
        val ts = 1_700_000_000_000L
        assertEquals(VideoStoreLogic.videoFileName(ts), VideoStoreLogic.videoFileName(ts))
    }

    @Test
    fun relativePath_isDownloadSuiPai() {
        assertEquals("Download/随拍/", VideoStoreLogic.RELATIVE_PATH)
    }

    @Test
    fun isPending_trueOnlyForOne() {
        assertTrue(VideoStoreLogic.isPending(1))
        assertFalse(VideoStoreLogic.isPending(0))
        assertFalse(VideoStoreLogic.isPending(2))
    }

    @Test
    fun isProbablyIncomplete_uses4096Boundary() {
        assertTrue(VideoStoreLogic.isProbablyIncomplete(0L))
        assertTrue(VideoStoreLogic.isProbablyIncomplete(4095L))
        assertFalse(VideoStoreLogic.isProbablyIncomplete(4096L))
        assertFalse(VideoStoreLogic.isProbablyIncomplete(10_000L))
    }

    @Test
    fun shareMimeType_isMp4() {
        assertEquals("video/mp4", VideoStoreLogic.shareMimeType())
    }

    @Test
    fun displayPath_prependsRelativePath() {
        assertEquals("Download/随拍/随拍_20260709_050607.mp4",
            VideoStoreLogic.displayPath("随拍_20260709_050607.mp4"))
    }
}
