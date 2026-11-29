package com.gamebox.remote

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteMotionQueueTest {
    @Test
    fun keepsNewestPointerMovementInsteadOfAccumulatingStaleMotion() = runBlocking {
        val queue = RemoteMotionQueue()
        queue.offer(1, 0)
        queue.offer(2, 0)
        queue.offer(3, -1)

        assertEquals(3 to -1, queue.receive())
        queue.close()
        assertEquals(null, queue.receive())
    }
}
