package com.blacktube.app.ui

import com.blacktube.app.ui.screens.AdBlocker
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

/**
 * Runs the built-in ad rules against saved YouTube markup / request lists in `src/test/resources/fixtures`
 * so a YouTube change (or a careless rule edit) that lets ads through, or hides real content, fails fast.
 */
class AdRulesFixtureTest {
    private val rules = AdBlocker.builtInRules

    private fun load(name: String): Document =
        Jsoup.parse(javaClass.getResourceAsStream("/fixtures/$name")!!.bufferedReader().readText())

    /** Elements that end up `display:none` (matched directly or through an ancestor). */
    private fun hiddenBy(doc: Document): Set<Element> {
        val matched = HashSet<Element>()
        rules.selectors.forEach { sel -> runCatching { matched.addAll(doc.select(sel)) } }
        return doc.allElements.filterTo(HashSet()) { e -> e in matched || e.parents().any { it in matched } }
    }

    private fun check(fixture: String) {
        val doc = load(fixture)
        val hidden = hiddenBy(doc)
        val missed = doc.select("[data-expect=ad]").filter { it !in hidden }.map { it.cssSelector() }
        val overblocked = doc.select("[data-expect=content]").filter { it in hidden }.map { it.cssSelector() }
        assertTrue("$fixture: ads not hidden: $missed", missed.isEmpty())
        assertTrue("$fixture: real content hidden: $overblocked", overblocked.isEmpty())
        assertTrue("$fixture has no ad expectations", doc.select("[data-expect=ad]").isNotEmpty())
    }

    @Test fun desktopHome() = check("youtube_desktop_home.html")
    @Test fun desktopWatch() = check("youtube_desktop_watch.html")
    @Test fun mobileHome() = check("youtube_mobile_home.html")
    @Test fun shorts() = check("youtube_shorts.html")

    @Test fun mostSelectorsAreParseable() {
        val doc = load("youtube_desktop_home.html")
        val broken = rules.selectors.filter { runCatching { doc.select(it) }.isFailure }
        assertEquals("Selectors the test engine cannot parse: $broken", 0, broken.size)
    }

    @Test fun networkRules() {
        val lines = javaClass.getResourceAsStream("/fixtures/requests.txt")!!.bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(lines.isNotEmpty())
        val wrong = lines.mapNotNull { line ->
            val (verdict, url) = line.split(' ', limit = 2)
            val uri = URI(url)
            val blocked = AdBlocker.shouldBlock(uri.host.orEmpty(), uri.rawPath.orEmpty(), uri.rawQuery)
            if (blocked != (verdict == "BLOCK")) "$verdict $url" else null
        }
        assertTrue("Network rule regressions: $wrong", wrong.isEmpty())
    }
}
