package com.blacktube.app.download

import org.junit.Assert.assertEquals
import org.junit.Test

class JobControlTest {
    private fun control() = JobControl(listOf("a", "b", "c").map { EntryStatus(it, it) })

    @Test fun skippedEntryGoesToTheEndWhenRequeued() {
        val c = control()
        c.skip("a")
        c.requeue("a")
        assertEquals(listOf("b", "c", "a"), c.state.value.entries.map { it.id })
        assertEquals(EntryState.Pending, c.entry("a")?.state)
        assertEquals("b", c.nextPending()?.id)
    }

    @Test fun pendingEntryIsNotMovedByRequeue() {
        val c = control()
        c.requeue("a")
        assertEquals(listOf("a", "b", "c"), c.state.value.entries.map { it.id })
    }

    @Test fun formatsDurations() {
        assertEquals("1:05", formatDuration(65))
        assertEquals("1:01:05", formatDuration(3665))
    }
}
