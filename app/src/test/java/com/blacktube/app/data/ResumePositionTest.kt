package com.blacktube.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ResumePositionTest {
    private val ten = 10 * 60_000L

    @Test fun keepsMidTrackPosition() = assertEquals(123_000L, resumePositionToStore(123_000, ten))
    @Test fun forgetsBarelyStarted() = assertEquals(0L, resumePositionToStore(2_000, ten))
    @Test fun forgetsNearlyFinished() = assertEquals(0L, resumePositionToStore(ten - 1_000, ten))
    @Test fun ignoresUnknownDuration() = assertEquals(0L, resumePositionToStore(60_000, 0))
}
