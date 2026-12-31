package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.autofill.AutofillLinkStore.Link
import com.dominikdomotor.nextcloudpasswords.data.RememberedChoices.Document
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RememberedChoicesTest {
    private val now = TimeUnit.DAYS.toMillis(1_000)

    private fun at(daysAgo: Long) = now - TimeUnit.DAYS.toMillis(daysAgo)

    @Test
    fun `the later choice for a site stands, whichever side made it`() {
        val here = Document(mapOf("web:a" to Link("old", "x", at(5)), "web:b" to Link("mine", "", at(1))))
        val there = Document(mapOf("web:a" to Link("new", "y", at(2)), "web:b" to Link("theirs", "", at(3))))
        val merged = RememberedChoices.merge(here, there, now)
        assertEquals("new", merged.links.getValue("web:a").passwordId)
        assertEquals("mine", merged.links.getValue("web:b").passwordId)
        assertEquals(merged.links, RememberedChoices.merge(there, here, now).links)
    }

    @Test
    fun `two choices made at the same moment go to the first side`() {
        val here = Document(mapOf("web:a" to Link("here", "", at(1))))
        val there = Document(mapOf("web:a" to Link("there", "", at(1))))
        assertEquals("here", RememberedChoices.merge(here, there, now).links.getValue("web:a").passwordId)
    }

    @Test
    fun `a forgotten site stays forgotten on the other side, until it is chosen for again`() {
        val forgot = Document(forgotten = mapOf("web:a" to at(2)))
        val stale = Document(mapOf("web:a" to Link("p", "", at(5))))
        val merged = RememberedChoices.merge(stale, forgot, now)
        assertTrue(merged.links.isEmpty())
        assertEquals(mapOf("web:a" to at(2)), merged.forgotten)

        val again = Document(mapOf("web:a" to Link("q", "", at(1))))
        val revived = RememberedChoices.merge(again, merged, now)
        assertEquals("q", revived.links.getValue("web:a").passwordId)
        assertTrue(revived.forgotten.isEmpty())
    }

    @Test
    fun `a choice from before there were times counts as the oldest`() {
        val legacy = Document(mapOf("web:a" to Link("legacy", ""), "web:b" to Link("legacy", "")))
        val other = Document(mapOf("web:a" to Link("dated", "", at(400))), mapOf("web:b" to at(300)))
        val merged = RememberedChoices.merge(legacy, other, now)
        assertEquals("dated", merged.links.getValue("web:a").passwordId)
        assertEquals(setOf("web:a"), merged.links.keys)
    }

    @Test
    fun `the note of a forgotten site is dropped after ninety days`() {
        val notes = Document(forgotten = mapOf("web:old" to at(91), "web:recent" to at(89)))
        assertEquals(setOf("web:recent"), RememberedChoices.merge(notes, Document(), now).forgotten.keys)
    }

    @Test
    fun `with too many choices the oldest go, and what is left is oldest first`() {
        val here = Document((1..150).associate { "web:h$it" to Link("p", "", at(it.toLong())) })
        val there = Document((1..150).associate { "web:t$it" to Link("p", "", at(200 + it.toLong())) })
        val merged = RememberedChoices.merge(here, there, now)
        assertEquals(RememberedChoices.MAX_LINKS, merged.links.size)
        assertTrue((1..150).all { "web:h$it" in merged.links })
        assertEquals("web:t50", merged.links.keys.first())
        assertEquals("web:h1", merged.links.keys.last())
    }

    @Test
    fun `a stored document without the newer parts still loads`() {
        val old = RememberedChoices.parse("""{"links":{"web:a":{"passwordId":"p","query":"q"}}}""")!!
        assertEquals(Link("p", "q", 0), old.links.getValue("web:a"))
        assertTrue(old.forgotten.isEmpty())
        assertEquals(old, RememberedChoices.parse(old.json()))
    }
}
