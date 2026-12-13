package com.dominikdomotor.nextcloudpasswords.features.passwords

import com.dominikdomotor.nextcloudpasswords.features.FeatureRun
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dominikdomotor.nextcloudpasswords.R
import com.dominikdomotor.nextcloudpasswords.dataclasses.folders.Folder
import com.google.android.material.textfield.TextInputLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Creates a folder, moves a password into it through the details card, and removes both again.
 *
 * Each of those is its own request to the server - a folder create, a password update that changes nothing but the
 * folder, a folder delete - and each is checked against what the server sent back: the folder has an id, the password
 * names that id as its folder, and afterwards neither is in the lists.
 *
 * Guarded and photographed as [FeatureRun] describes.
 */
@RunWith(AndroidJUnit4::class)
class FolderAndMoveTest {
    @Test
    fun aFolderIsCreatedFilledAndDeleted() =
        FeatureRun.on("folder-and-move") {
            val stamp = System.currentTimeMillis()
            val folderName = "uitest-folder-$stamp"
            val label = "uitest-moved-$stamp"

            fun folder(): Folder? = storage.folders.value.firstOrNull { it.label == folderName }

            val created =
                step("Create a folder") {
                    app.switchTab(R.id.navigation_folders, R.id.folders_list)
                    app.click(R.id.add_folder)
                    assertTrue(
                        "The folder editor never opened.",
                        app.waitUntil { app.findOnAnyWindow(R.id.folder_name_layout) != null },
                    )
                    // Through the box, because the rows of the list behind the dialog use the same id for their name.
                    val nameBox = app.findOnAnyWindow(R.id.folder_name_layout) as TextInputLayout
                    app.type(checkNotNull(nameBox.editText), folderName)
                    app.clickButton(app.string(R.string.create_folder))
                    assertTrue(
                        "'$folderName' never came back from the server.",
                        app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { folder() != null },
                    )
                    folder()!!
                }

            step("Create a password at the top level") {
                app.switchTab(R.id.navigation_passwords, R.id.recyclerview_passwords)
                val password = createPassword(label, "moved.user", "Ui-Test-Moved-1")
                assertEquals("A new password should start at the top level.", Folder.ROOT_ID, password.folder)
            }

            step("Move it into the folder") {
                openEntry(label)
                // The folder box is not focusable: a press on it opens the picker.
                val folderField = app.fieldWithHint(app.string(R.string.folder))
                com.dominikdomotor.nextcloudpasswords.capture.AppDriver.onMain { folderField.performClick() }
                assertTrue(
                    "The folder picker never opened.",
                    app.waitUntil { app.findOnAnyWindow(R.id.rv_folders) != null },
                )
                assertTrue(
                    "The picker does not list '$folderName'.",
                    app.waitUntil { runCatching { app.clickExactText(folderName) }.isSuccess },
                )
                app.clickButton(app.string(R.string.save))
                val moved = waitForStored(label) { it.folder == created.id }
                assertNotNull("The password never showed up in the folder on the server's side.", moved)
            }

            step("Delete the password") {
                if (app.dialogRoot() == null) openEntry(label)
                deleteOpenEntry(label)
            }

            step("Delete the folder") {
                repeat(2) { if (app.dialogRoot() != null) runCatching { app.closeDialog() } }
                app.switchTab(R.id.navigation_folders, R.id.folders_list)
                assertTrue(
                    "The folder row never appeared.",
                    app.waitUntil { runCatching { app.clickInRowReading(folderName, R.id.delete_folder) }.isSuccess },
                )
                assertTrue("Deleting a folder did not ask first.", app.waitUntil { app.shownButton(app.string(R.string.yes)) })
                app.clickButton(app.string(R.string.yes))
                assertTrue(
                    "'$folderName' is still there after deleting it.",
                    app.waitUntil(FeatureRun.SERVER_WAIT_MILLIS) { folder() == null },
                )
                app.switchTab(R.id.navigation_passwords, R.id.recyclerview_passwords)
            }
        }
}
