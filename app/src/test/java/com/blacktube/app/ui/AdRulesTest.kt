package com.blacktube.app.ui

import com.blacktube.app.ui.screens.AdRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdRulesTest {
    private val list = """
        ! comment
        [Adblock Plus 2.0]
        ||ads.example.com^
        ||tracker.net^${'$'}third-party
        ||skipme.com^${'$'}script,domain=a.com
        ||youtube.com^
        ||site.com/path^
        @@||allowed.com^
        ##.banner-ad
        ##div:has-text(Ad)
        example.org##.domain-specific
    """.trimIndent()

    @Test fun parsesDomainsAndSelectors() {
        val r = AdRules.parse(list)
        assertEquals(setOf("ads.example.com", "tracker.net"), r.domains)
        assertEquals(listOf(".banner-ad"), r.selectors)
    }

    @Test fun neverBlocksYoutube() = assertFalse(AdRules.parse("||youtube.com^\n||i.ytimg.com^").domains.isNotEmpty())

    @Test fun detectsAbpVsJson() = assertTrue(AdRules.parse("||a.b^").domains.contains("a.b"))
}
