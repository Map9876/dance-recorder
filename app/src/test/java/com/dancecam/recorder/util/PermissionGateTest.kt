package com.dancecam.recorder.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionGateTest {

    @Test
    fun missingFlags_emptyWhenAllGranted() {
        assertTrue(PermissionGate.missingFlags(true, true, true, true).isEmpty())
    }

    @Test
    fun missingFlags_listsEachDeniedPermission() {
        val m = PermissionGate.missingFlags(overlay = false, camera = true, mic = false, notif = true)
        assertEquals(listOf("overlay", "mic"), m)
    }

    @Test
    fun missingFlags_preservesFixedOrder() {
        val m = PermissionGate.missingFlags(false, false, false, false)
        assertEquals(listOf("overlay", "camera", "mic", "notif"), m)
    }
}
