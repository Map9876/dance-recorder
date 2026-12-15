package com.dancecam.recorder.record

/**
 * 是否允许创建并开始一个新录制段。纯逻辑，可 JVM 单测。
 * 关键：录制中重复点“开始”必须拒绝，避免创建永久 IS_PENDING 的 MediaStore 条目；
 * 但 SAVED/STOPPING/IDLE 状态允许开始，保证停止后能立即重录。
 */
object RecordingGuard {
    fun allowNewSegment(
        phase: RecordPhase,
        currentlyRecording: Boolean,
        isSegmentRestart: Boolean,
    ): Boolean {
        return if (isSegmentRestart) {
            !currentlyRecording
        } else {
            !currentlyRecording &&
                (phase == RecordPhase.IDLE || phase == RecordPhase.SAVED || phase == RecordPhase.STOPPING)
        }
    }
}
