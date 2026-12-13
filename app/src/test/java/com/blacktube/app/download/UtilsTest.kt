package com.blacktube.app.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UtilsTest {
    @Test fun parseSpeed_mebibytes() = assertEquals((1.5 * (1 shl 20)).toLong(), parseSpeed("[download]  45.2% of 3.5MiB at 1.50MiB/s ETA 00:02"))
    @Test fun parseSpeed_kibibytes() = assertEquals(512L * 1024, parseSpeed("[download] 10% of ~ 10MiB at  512.00KiB/s ETA 01:00"))
    @Test fun parseSpeed_missing() = assertEquals(0L, parseSpeed("[ExtractAudio] Destination: a.mp3"))

    @Test fun safeFileName_replacesIllegalChars() = assertEquals("a_b_c_d_e", safeFileName("a/b:c*d?e"))
    @Test fun safeFileName_trimsDotsAndFallsBack() {
        assertEquals("name", safeFileName("name..."))
        assertEquals("video", safeFileName("   "))
    }
    @Test fun safeFileName_limitsLength() = assertEquals(120, safeFileName("x".repeat(500)).length)

    @Test fun moveItem_movesForwardAndBack() {
        assertEquals(listOf(2, 3, 1, 4), moveItem(listOf(1, 2, 3, 4), 0, 2))
        assertEquals(listOf(4, 1, 2, 3), moveItem(listOf(1, 2, 3, 4), 3, 0))
    }
    @Test fun moveItem_ignoresInvalid() {
        val l = listOf(1, 2, 3)
        assertEquals(l, moveItem(l, -1, 1))
        assertEquals(l, moveItem(l, 0, 5))
        assertEquals(l, moveItem(l, 1, 1))
    }

    @Test fun blockedSoundCloudId_drm() =
        assertEquals("2380638402", blockedSoundCloudId("ERROR: [soundcloud] 2380638402: This video is DRM protected"))
    @Test fun blockedSoundCloudId_geo() =
        assertEquals("123", blockedSoundCloudId("ERROR: [soundcloud] 123: This video is not available from your location due to geo restriction"))
    @Test fun blockedSoundCloudId_other() {
        assertNull(blockedSoundCloudId("ERROR: [youtube] abc123: Video unavailable"))
        assertNull(blockedSoundCloudId("ERROR: [soundcloud] 456: HTTP Error 503"))
        assertNull(blockedSoundCloudId("HTTP Error 503: Service Unavailable"))
        assertNull(blockedSoundCloudId(null))
    }
    @Test fun blockedErrors_areNotTransient() {
        assertTrue(!isTransientDownloadError("ERROR: [soundcloud] 2380638402: This video is DRM protected"))
        assertTrue(!isTransientDownloadError("ERROR: [soundcloud] 123: not available from your location due to geo restriction"))
    }

    @Test fun youtubeSearchQuery_builds() {
        assertEquals("ytsearch1:Title - Artist", youtubeSearchQuery("Title", "Artist"))
        assertEquals("ytsearch1:Title", youtubeSearchQuery("Title", ""))
        assertEquals("ytsearch1:Title - Artist", youtubeSearchQuery(" Title ", "  Artist "))
    }

    @Test fun durationMatchFilter_ranges() {
        assertNull(durationMatchFilter(0))
        assertNull(durationMatchFilter(-5))
        assertEquals("duration>=144 & duration<=216", durationMatchFilter(180_000))
        assertEquals("duration>=20 & duration<=40", durationMatchFilter(30_000))
        assertEquals("duration>=80 & duration<=120", durationMatchFilter(100_000))
    }

    @Test fun videoFormat_capsHeight() {
        assertTrue(videoFormat(720).contains("[height<=720]"))
        assertTrue(!videoFormat(0).contains("height"))
    }
}

class DownloadHelpersTest {
    @Test fun transientErrors_areDetected() {
        assertTrue(isTransientDownloadError("ERROR: Unable to download webpage: <urlopen error [Errno -3] Temporary failure in name resolution>"))
        assertTrue(isTransientDownloadError("HTTP Error 503: Service Unavailable"))
        assertTrue(isTransientDownloadError("The read operation timed out"))
    }

    @Test fun permanentErrors_areNotRetried() {
        assertEquals(false, isTransientDownloadError("ERROR: Video unavailable"))
        assertEquals(false, isTransientDownloadError("HTTP Error 404: Not Found"))
        assertEquals(false, isTransientDownloadError(null))
    }

    @Test fun estimate_scalesWithDurationAndQuality() {
        val tenMin = 10 * 60_000L
        assertTrue(estimateDownloadBytes(tenMin, true, 0) < estimateDownloadBytes(tenMin, false, 360))
        assertTrue(estimateDownloadBytes(tenMin, false, 360) < estimateDownloadBytes(tenMin, false, 1080))
        assertTrue(estimateDownloadBytes(2 * tenMin, false, 720) > estimateDownloadBytes(tenMin, false, 720))
        assertTrue(estimateDownloadBytes(0, false, 0) > 0)
    }
}

class UtilsTestChunkIds {
    @Test fun manyShortIds_chunkedByMaxItems() {
        val chunks = chunkIds(List(1000) { "abcdefghij" })
        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.all { it.size <= DownloadScheduler.MAX_IDS_PER_JOB })
        assertTrue(chunks.size >= 3)
    }

    @Test fun longUrls_chunkedByChars() {
        val ids = List(500) { "https://soundcloud.com/artist/track-name-number-$it" }
        val chunks = chunkIds(ids)
        assertTrue(chunks.size > 1)
        chunks.forEach { c -> assertTrue(c.sumOf { it.length + 8 } <= 6000) }
        assertEquals(ids, chunks.flatten())
    }

    @Test fun empty_returnsEmpty() = assertEquals(emptyList<List<String>>(), chunkIds(emptyList()))
}
