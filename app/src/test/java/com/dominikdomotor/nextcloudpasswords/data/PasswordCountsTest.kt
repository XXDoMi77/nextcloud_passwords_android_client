package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.dataclasses.folders.Folder
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password
import org.junit.Assert.assertEquals
import org.junit.Test

class PasswordCountsTest {
    private val folders =
        listOf(
            Folder(id = "work", parent = Folder.ROOT_ID),
            Folder(id = "servers", parent = "work"),
            Folder(id = "home", parent = Folder.ROOT_ID),
        )
    private val passwords =
        listOf(
            Password(id = "1", folder = Folder.ROOT_ID),
            Password(id = "2", folder = "work"),
            Password(id = "3", folder = "servers"),
            Password(id = "4", folder = "servers", favorite = true),
        )

    @Test
    fun `a folder counts what is in it and in the folders below it`() {
        assertEquals(mapOf("work" to 3, "servers" to 2, "home" to 0), PasswordCounts.perFolder(folders, passwords))
    }

    @Test
    fun `the root holds every password`() {
        assertEquals(4, PasswordCounts.within(folders, passwords, Folder.ROOT_ID))
        assertEquals(2, PasswordCounts.within(folders, passwords, "servers"))
    }

    @Test
    fun `each view is counted by what it lists`() {
        val trash = listOf(Password(id = "9", trashed = true))
        val views = listOf(PasswordView.ALL, PasswordView.FAVORITES, PasswordView.TRASH)
        assertEquals(
            mapOf(PasswordView.ALL to 4, PasswordView.FAVORITES to 1, PasswordView.TRASH to 1),
            PasswordCounts.perView(passwords, trash, views),
        )
    }
}
