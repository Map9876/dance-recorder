package com.dancecam.recorder.record

/** 录制生命周期状态机。非法转移抛 IllegalStateException，契约明确。 */
enum class RecordPhase { IDLE, COLLAPSED, EXPANDED, STOPPING, SAVED }

class VideoSession {
    var phase: RecordPhase = RecordPhase.IDLE
        private set

    fun canStart(): Boolean =
        phase == RecordPhase.IDLE || phase == RecordPhase.SAVED || phase == RecordPhase.STOPPING

    private fun transition(expected: RecordPhase, next: RecordPhase): RecordPhase {
        check(phase == expected) { "illegal transition: $phase -> $next (expected $expected)" }
        phase = next
        return next
    }

    fun onStart(): RecordPhase {
        check(canStart()) { "illegal onStart from $phase" }
        phase = RecordPhase.COLLAPSED
        return phase
    }

    fun onExpand(): RecordPhase = transition(RecordPhase.COLLAPSED, RecordPhase.EXPANDED)

    fun onCollapse(): RecordPhase = transition(RecordPhase.EXPANDED, RecordPhase.COLLAPSED)

    fun onStop(): RecordPhase {
        check(phase == RecordPhase.COLLAPSED || phase == RecordPhase.EXPANDED) {
            "illegal onStop from $phase"
        }
        phase = RecordPhase.STOPPING
        return phase
    }

    fun onSaved(): RecordPhase {
        check(phase == RecordPhase.STOPPING || phase == RecordPhase.SAVED) {
            "illegal onSaved from $phase"
        }
        phase = RecordPhase.SAVED
        return phase
    }

    /** 为下一次录制复位。任何阶段都可调，避免残留状态卡死。 */
    fun resetToIdle() {
        phase = RecordPhase.IDLE
    }

    fun isRecording(): Boolean =
        phase == RecordPhase.COLLAPSED || phase == RecordPhase.EXPANDED
}
