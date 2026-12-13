package com.blacktube.app.ui

import com.blacktube.app.ui.screens.collectSoundCloudTracks
import com.blacktube.app.ui.screens.soundCloudTrackUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SoundCloudWebTest {
    @Test fun trackUrl_basic() = assertEquals("https://soundcloud.com/artist/song", soundCloudTrackUrl("https://soundcloud.com/artist/song"))
    @Test fun trackUrl_mobileQueryFragment() = assertEquals("https://soundcloud.com/artist/song", soundCloudTrackUrl("https://m.soundcloud.com/artist/song?in=x/sets/y#t=1"))
    @Test fun trackUrl_trailingSlash() = assertEquals("https://soundcloud.com/artist/song", soundCloudTrackUrl("https://soundcloud.com/artist/song/"))
    @Test fun trackUrl_secretToken() = assertEquals("https://soundcloud.com/artist/song/s-AbC", soundCloudTrackUrl("https://soundcloud.com/artist/song/s-AbC"))

    @Test fun trackUrl_singleSegment() = assertNull(soundCloudTrackUrl("https://soundcloud.com/artist"))
    @Test fun trackUrl_set() = assertNull(soundCloudTrackUrl("https://soundcloud.com/artist/sets/x"))
    @Test fun trackUrl_likes() = assertNull(soundCloudTrackUrl("https://soundcloud.com/artist/likes"))
    @Test fun trackUrl_you() = assertNull(soundCloudTrackUrl("https://soundcloud.com/you/likes"))
    @Test fun trackUrl_discover() = assertNull(soundCloudTrackUrl("https://soundcloud.com/discover/sets/x"))
    @Test fun trackUrl_stations() = assertNull(soundCloudTrackUrl("https://soundcloud.com/stations/track/a/b"))
    @Test fun trackUrl_otherHost() = assertNull(soundCloudTrackUrl("https://example.com/a/b"))
    @Test fun trackUrl_extraSegment() = assertNull(soundCloudTrackUrl("https://soundcloud.com/artist/song/extra"))

    @Test fun collect_dedupesInOrderWithLongestTitle() {
        val tracks = collectSoundCloudTracks(listOf(
            "https://soundcloud.com/a/one" to "One",
            "https://soundcloud.com/b/two" to "Two",
            "https://soundcloud.com/a/one" to "One (longer title)",
            "https://soundcloud.com/notatrack" to "Skip me",
        ))
        assertEquals(listOf("https://soundcloud.com/a/one", "https://soundcloud.com/b/two"), tracks.map { it.id })
        assertEquals("One (longer title)", tracks[0].title)
    }

    @Test fun collect_fallbackTitleFromSlug() {
        val tracks = collectSoundCloudTracks(listOf("https://soundcloud.com/a/my-cool-song" to ""))
        assertEquals("my cool song", tracks[0].title)
    }
}
