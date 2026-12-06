package io.github.mrjohn6774.ezsync.ui

import io.github.mrjohn6774.ezsync.core.database.ImportedFile
import io.github.mrjohn6774.ezsync.core.database.ImportedWithSource
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.ui.camera.RemoteStatus
import io.github.mrjohn6774.ezsync.ui.camera.phoneOnlyItems
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneOnlyItemsTest {

    private fun card(path: String) = RemoteEntry(path, path.substringAfterLast('/'), false, "http://card/download?file=$path", sizeBytes = 100)

    private fun imported(path: String, id: String = path) = ImportedWithSource(
        file = ImportedFile(id = id, cardProfileId = "p", remoteIdentity = "p|$path", originalFilename = path.substringAfterLast('/'),
            localUri = "content://media/$id", mimeType = "image/jpeg", sizeBytes = 100, sha256 = "x", importedAt = 1),
        remotePath = path, remoteDownloadUrl = "http://card/download?file=$path", remoteSizeBytes = 100,
        remoteSizeExact = true, remoteModifiedAt = 42,
    )

    @Test fun `imported photos deleted in the camera are listed as on the phone only`() {
        val items = phoneOnlyItems(
            folder = "DCIM/102ND810",
            listed = listOf(card("DCIM/102ND810/_CYH5724.JPG"), card("DCIM/102ND810/_CYH5724.NEF")),
            onPhone = listOf(imported("DCIM/102ND810/_CYH5724.JPG"), imported("DCIM/102ND810/_CYH5722.JPG", id = "f22")),
        )
        assertEquals(1, items.size)
        val item = items.single()
        assertEquals("_CYH5722.JPG", item.entry.name)
        assertEquals(RemoteStatus.ON_PHONE_ONLY, item.status)
        assertEquals("content://media/f22", item.localUri)
        assertEquals("f22", item.localFileId)
        assertEquals(null, item.thumbnailUrl) // never ask the card for a file it no longer has
        assertEquals(42L, item.entry.modifiedAt) // sorts where it was taken
    }

    @Test fun `only photos from the open folder, matched regardless of case and DOS separators`() {
        val items = phoneOnlyItems(
            folder = "DCIM/102ND810",
            listed = listOf(card("DCIM/102ND810/_cyh5724.jpg")),
            onPhone = listOf(
                imported("DCIM\\102ND810\\_CYH5724.JPG"), // still on the card
                imported("DCIM/101ND810/_CYH0001.JPG"), // other folder
                imported("DCIM/102ND810/SUB/_CYH0002.JPG"), // subfolder
            ),
        )
        assertEquals(emptyList<Any>(), items)
    }

    @Test fun `a reused name on the card hides the old import, keeping one tile per path`() {
        // Same path, different file (e.g. after formatting): identity differs but the card's file wins.
        val items = phoneOnlyItems("DCIM/102ND810", listOf(card("DCIM/102ND810/_CYH0001.JPG")), listOf(imported("DCIM/102ND810/_CYH0001.JPG")))
        assertEquals(emptyList<Any>(), items)
    }
}
