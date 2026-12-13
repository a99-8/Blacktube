package com.blacktube.app.download

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ConcurrencyGateTest {
    @Test fun neverExceedsLimit() = runBlocking {
        val gate = ConcurrencyGate()
        val running = AtomicInteger()
        val peak = AtomicInteger()
        (1..6).map {
            async(kotlinx.coroutines.Dispatchers.Default) {
                gate.withPermit({ 2 }) {
                    val now = running.incrementAndGet()
                    peak.accumulateAndGet(now) { a, b -> maxOf(a, b) }
                    delay(50)
                    running.decrementAndGet()
                }
            }
        }.awaitAll()
        assertEquals(2, peak.get())
        assertEquals(0, running.get())
    }
}
