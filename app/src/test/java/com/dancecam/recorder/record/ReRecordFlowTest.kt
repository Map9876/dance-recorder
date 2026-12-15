package com.dancecam.recorder.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 模拟用户“录制 → 停止 → 再录制”的完整循环，防止第二次无法录制的回归。 */
class ReRecordFlowTest {

    @Test
    fun canRecordAgainAfterStopCycle() {
        val session = VideoSession()
        // 第一次录制
        assertEquals(RecordPhase.COLLAPSED, session.onStart())
        assertTrue(session.isRecording())
        assertEquals(RecordPhase.STOPPING, session.onStop())
        assertEquals(RecordPhase.SAVED, session.onSaved())

        // 准备下一轮（Service.prepareNewSession 做的事）
        session.resetToIdle()
        // 第二次录制 —— 关键：必须能重新开始
        assertEquals(RecordPhase.COLLAPSED, session.onStart())
        assertTrue(session.isRecording())
        assertEquals(RecordPhase.STOPPING, session.onStop())
        assertEquals(RecordPhase.SAVED, session.onSaved())
    }

    @Test
    fun guardAllowsStartEvenWithoutResetFromSaved() {
        // 即使上层忘了 reset，SAVED/STOPPING 也应允许开始（防御性）
        assertTrue(RecordingGuard.allowNewSegment(RecordPhase.SAVED, false, false))
        assertTrue(RecordingGuard.allowNewSegment(RecordPhase.STOPPING, false, false))
    }
}
