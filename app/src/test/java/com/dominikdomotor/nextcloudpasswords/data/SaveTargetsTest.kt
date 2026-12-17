package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SaveTargetsTest {
    private fun entry(id: String, url: String, username: String, password: String = "old") =
        Password(id = id, url = url, username = username, password = password, editable = true)

    private val draft = Password(url = "https://example.org", username = "erin", password = "new")

    @Test
    fun `the entries for the site are offered, the one with the same user name first`() {
        val work = entry("work", "https://example.org/login", "erin.work")
        val mine = entry("mine", "https://www.example.org", "Erin")
        val elsewhere = entry("else", "https://other.net", "erin")
        assertEquals(listOf(mine, work), SaveTargets.candidates(draft, listOf(work, mine, elsewhere)))
    }

    @Test
    fun `an entry that cannot be changed or is in the trash is not offered`() {
        val shared = entry("shared", "https://example.org", "erin").copy(editable = false)
        val trashed = entry("trashed", "https://example.org", "erin").copy(trashed = true)
        assertEquals(emptyList<Password>(), SaveTargets.candidates(draft, listOf(shared, trashed)))
    }

    @Test
    fun `an app's login is only matched to that app`() {
        val app = Password(url = PasswordUrls.forApp("com.example.app"), username = "erin", password = "new")
        val same = entry("same", PasswordUrls.forApp("com.example.app"), "erin")
        val other = entry("other", PasswordUrls.forApp("com.example.other"), "erin")
        assertEquals(listOf(same), SaveTargets.candidates(app, listOf(same, other)))
    }

    @Test
    fun `a login without an address matches nothing`() {
        val nowhere = draft.copy(url = "")
        assertEquals(emptyList<Password>(), SaveTargets.candidates(nowhere, listOf(entry("a", "", "erin"))))
    }

    @Test
    fun `nothing is suggested where two entries share the user name, or none has it`() {
        val one = entry("one", "https://example.org", "erin")
        val two = entry("two", "https://example.org", "erin")
        assertNull(SaveTargets.suggested(draft, listOf(one, two)))
        assertNull(SaveTargets.suggested(draft, listOf(entry("x", "https://example.org", "frank"))))
    }

    @Test
    fun `a form without a user name suggests the only entry there is`() {
        val only = entry("only", "https://example.org", "erin")
        val nameless = draft.copy(username = "")
        assertEquals(only, SaveTargets.suggested(nameless, listOf(only)))
        assertNull(SaveTargets.suggested(nameless, listOf(only, entry("b", "https://example.org", "frank"))))
    }

    @Test
    fun `taking a login in changes the password and keeps the rest of the entry`() {
        val existing = entry("mine", "https://example.org/login", "erin").copy(label = "Example", notes = "keep")
        val after = SaveTargets.merged(existing, draft.copy(username = ""))
        assertEquals(existing.copy(password = "new"), after)
        assertEquals(setOf(SaveTargets.Field.PASSWORD), SaveTargets.changed(existing, after))
    }

    @Test
    fun `an entry whose address does not lead to the site gets the form's address`() {
        val elsewhere = entry("old", "https://old.example.net", "erin")
        val blank = entry("blank", "", "erin")
        assertEquals("https://example.org", SaveTargets.merged(elsewhere, draft).url)
        assertEquals("https://example.org", SaveTargets.merged(blank, draft).url)
        assertEquals(
            setOf(SaveTargets.Field.PASSWORD, SaveTargets.Field.URL),
            SaveTargets.changed(elsewhere, SaveTargets.merged(elsewhere, draft)),
        )
        assertEquals("https://old.example.net", SaveTargets.merged(elsewhere, draft.copy(url = "")).url)
    }

    @Test
    fun `a different user name in the form is taken over and reported`() {
        val existing = entry("mine", "https://example.org", "erin.old")
        val after = SaveTargets.merged(existing, draft)
        assertEquals("erin", after.username)
        assertEquals(setOf(SaveTargets.Field.USERNAME, SaveTargets.Field.PASSWORD), SaveTargets.changed(existing, after))
    }
}
