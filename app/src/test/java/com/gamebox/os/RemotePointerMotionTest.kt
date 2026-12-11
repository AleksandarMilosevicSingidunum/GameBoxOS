package com.gamebox.os

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemotePointerMotionTest {
    @Test fun firstMoveStartsAtWebViewCenter() {
        assertEquals(Offset(50f, 30f), nextRemotePointerPoint(100, 60, null, 0, 0))
    }

    @Test fun movementClampsToWebViewBounds() {
        assertEquals(Offset(99f, 0f), nextRemotePointerPoint(100, 60, Offset(98f, 2f), 12, -8))
    }

    @Test fun pointerWaitsUntilWebViewHasLaidOut() {
        assertNull(nextRemotePointerPoint(0, 60, null, 5, 5))
    }
}
