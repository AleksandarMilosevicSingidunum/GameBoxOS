package com.gamebox.remote

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteCommandQueueTest {
    @Test
    fun requestsRunInArrivalOrderEvenWhenAnEarlierRequestIsSlow() = runBlocking {
        val queue = RemoteCommandQueue()
        val order = mutableListOf<String>()
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()

        val first = launch {
            queue.execute {
                order += "first-start"
                firstStarted.complete(Unit)
                releaseFirst.await()
                order += "first-finish"
            }
        }
        firstStarted.await()
        val second = launch { queue.execute { order += "second" } }
        yield()
        assertEquals(listOf("first-start"), order)

        releaseFirst.complete(Unit)
        joinAll(first, second)
        assertEquals(listOf("first-start", "first-finish", "second"), order)
    }

    @Test
    fun rejectsInputWhenTheBoundedQueueIsFull() = runBlocking {
        val queue = RemoteCommandQueue()
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val jobs = mutableListOf<kotlinx.coroutines.Job>()
        jobs += launch {
            queue.execute {
                firstStarted.complete(Unit)
                releaseFirst.await()
            }
        }
        firstStarted.await()
        repeat(7) { jobs += launch { queue.execute { Unit } } }
        yield()

        val failure = runCatching { queue.execute { Unit } }.exceptionOrNull()
        assertTrue(failure is RemoteCommandQueueFullException)

        releaseFirst.complete(Unit)
        joinAll(*jobs.toTypedArray())
    }
}
