package com.dominikdomotor.nextcloudpasswords.data

import com.dominikdomotor.nextcloudpasswords.dataclasses.PasswordView
import com.dominikdomotor.nextcloudpasswords.dataclasses.folders.Folder
import com.dominikdomotor.nextcloudpasswords.dataclasses.passwords.Password

/** How many passwords there are, counted the ways the screens show it. */
object PasswordCounts {
    /**
     * For each folder, the passwords in it and in every folder below it.
     *
     * Below it as well, because that is what a folder holds to the person looking at it: a folder with nothing but
     * subfolders in it is not empty.
     */
    fun perFolder(folders: List<Folder>, passwords: List<Password>): Map<String, Int> {
        val direct = passwords.groupingBy { it.folder }.eachCount()
        return folders.associate { folder ->
            folder.id to FolderTree.selfAndDescendants(folders, folder.id).sumOf { direct[it] ?: 0 }
        }
    }

    /** The passwords in the folder with [folderId] and below; for the root that is every password in a folder. */
    fun within(folders: List<Folder>, passwords: List<Password>, folderId: String): Int {
        val inside = FolderTree.selfAndDescendants(folders, folderId)
        return passwords.count { it.folder in inside }
    }

    /** For each of [views], how many passwords it lists. */
    fun perView(passwords: List<Password>, trash: List<Password>, views: List<PasswordView>): Map<PasswordView, Int> =
        views.associateWith { PasswordViews.filter(passwords, it, trash).size }
}
