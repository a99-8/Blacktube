package com.blacktube.app.download

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/** Limits how many downloads run at once; the limit is re-read on every attempt so setting changes apply quickly. */
class ConcurrencyGate {
    private val active = MutableStateFlow(0)

    suspend fun <T> withPermit(limit: suspend () -> Int, block: suspend () -> T): T {
        while (true) {
            val cur = active.value
            if (cur < limit()) { if (active.compareAndSet(cur, cur + 1)) break else continue }
            withTimeoutOrNull(2_000) { active.first { it < limit() } }
        }
        try { return block() } finally { active.update { it - 1 } }
    }
}
