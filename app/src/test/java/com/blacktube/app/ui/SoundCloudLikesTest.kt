package com.blacktube.app.ui

import com.blacktube.app.ui.screens.soundCloudLikesUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SoundCloudLikesTest {
    @Test fun bareUsername() = assertEquals("https://soundcloud.com/foo/likes", soundCloudLikesUrl("foo"))
    @Test fun atUsername() = assertEquals("https://soundcloud.com/foo/likes", soundCloudLikesUrl("@foo"))
    @Test fun profileUrl() = assertEquals("https://soundcloud.com/foo/likes", soundCloudLikesUrl("https://soundcloud.com/foo"))
    @Test fun profileSubpageUrl() = assertEquals("https://soundcloud.com/foo/likes", soundCloudLikesUrl("https://m.soundcloud.com/foo/tracks?x=1"))
    @Test fun blank() = assertNull(soundCloudLikesUrl(""))
    @Test fun otherHost() = assertNull(soundCloudLikesUrl("https://youtube.com/foo"))
    @Test fun reservedUser() = assertNull(soundCloudLikesUrl("https://soundcloud.com/you/likes"))
    @Test fun invalidName() = assertNull(soundCloudLikesUrl("bad name!"))
}
