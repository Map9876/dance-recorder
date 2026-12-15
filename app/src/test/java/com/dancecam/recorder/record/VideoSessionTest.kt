package com.dancecam.recorder.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSessionTest {

    @Test
    fun initialPhase_isIdle() {
        assertEquals(RecordPhase.IDLE, VideoSession().phase)
    }

    @Test
    fun fullLifecycle_followsExpectedPhases() {
        val s = VideoSession()
        assertEquals(RecordPhase.COLLAPSED, s.onStart())
        assertEquals(RecordPhase.EXPANDED, s.onExpand())
        assertEquals(RecordPhase.COLLAPSED, s.onCollapse())
        assertEquals(RecordPhase.STOPPING, s.onStop())
        assertEquals(RecordPhase.SAVED, s.onSaved())
    }

    @Test
    fun illegalTransitions_throw() {
        try { VideoSession().onExpand(); assertTrue("IDLE.onExpand should throw", false) }
        catch (e: IllegalStateException) { /* expected */ }

        val saved = VideoSession().apply { onStart(); onStop(); onSaved() }
        // 新版状态机允许从 SAVED 重新开始（这是"能二次录制"的修复），不抛异常
        assertEquals(RecordPhase.COLLAPSED, saved.onStart())

        val idle = VideoSession()
        try { idle.onStop(); assertTrue("IDLE.onStop should throw", false) }
        catch (e: IllegalStateException) { /* expected */ }
    }

    @Test
    fun isRecording_trueOnlyInCollapsedAndExpanded() {
        val s = VideoSession()
        assertFalse(s.isRecording())
        s.onStart()
        assertTrue(s.isRecording())
        s.onExpand()
        assertTrue(s.isRecording())
        s.onStop()
        assertFalse(s.isRecording())
    }

    @Test
    fun expandAndCollapse_canAlternateRepeatedly() {
        val s = VideoSession()
        s.onStart()
        repeat(3) {
            assertEquals(RecordPhase.EXPANDED, s.onExpand())
            assertEquals(RecordPhase.COLLAPSED, s.onCollapse())
        }
    }
}
