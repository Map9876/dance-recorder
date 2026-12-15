package com.dancecam.recorder.record

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingGuardTest {

    @Test
    fun allowsFirstStartFromIdle() {
        assertTrue(RecordingGuard.allowNewSegment(RecordPhase.IDLE, currentlyRecording = false, isSegmentRestart = false))
    }

    @Test
    fun rejectsDuplicateStartWhileRecording() {
        // 录制中重复点“开始”：必须拒绝，否则会创建一个永久 IS_PENDING 的泄漏条目
        assertFalse(RecordingGuard.allowNewSegment(RecordPhase.COLLAPSED, currentlyRecording = true, isSegmentRestart = false))
        assertFalse(RecordingGuard.allowNewSegment(RecordPhase.EXPANDED, currentlyRecording = true, isSegmentRestart = false))
    }

    @Test
    fun allowsSegmentRestartAfterOldSegmentFinalized() {
        // 切前后摄：旧段已 finalize(recorder 空闲)，允许开新段
        assertTrue(RecordingGuard.allowNewSegment(RecordPhase.COLLAPSED, currentlyRecording = false, isSegmentRestart = true))
    }

    @Test
    fun rejectsSegmentRestartWhileOldSegmentStillActive() {
        assertFalse(RecordingGuard.allowNewSegment(RecordPhase.COLLAPSED, currentlyRecording = true, isSegmentRestart = true))
    }

    @Test
    fun allowsStartAgainFromSaved() {
        assertTrue(RecordingGuard.allowNewSegment(RecordPhase.SAVED, currentlyRecording = false, isSegmentRestart = false))
    }
}
