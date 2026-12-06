package io.github.mrjohn6774.ezsync.sync

import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.sync.CardContents
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardContentsTest {
    private fun file(path: String) = RemoteEntry(path, path.substringAfterLast('/'), false, "http://card/$path")

    @Test fun `a photo is gone only when its folder was listed without it`() {
        val contents = CardContents()
        contents.record("p", "DCIM/102ND810", listOf(file("DCIM/102ND810/_CYH5724.JPG"), RemoteEntry("DCIM/102ND810/SUB", "SUB", true, "")))
        val folders = contents.folders.value

        assertFalse(CardContents.isGone(folders, "p", "DCIM\\102ND810\\_cyh5724.jpg")) // still there; case and separators don't matter
        assertTrue(CardContents.isGone(folders, "p", "DCIM/102ND810/_CYH5722.JPG")) // listed folder, file missing
        assertFalse(CardContents.isGone(folders, "p", "DCIM/101ND810/_CYH0001.JPG")) // folder never listed: unknown
        assertFalse(CardContents.isGone(folders, "other", "DCIM/102ND810/_CYH5722.JPG")) // another card's folder
    }

    @Test fun `a newer listing replaces the old one`() {
        val contents = CardContents()
        contents.record("p", "DCIM/102ND810", listOf(file("DCIM/102ND810/A.JPG")))
        contents.record("p", "DCIM/102ND810", listOf(file("DCIM/102ND810/B.JPG")))
        assertTrue(CardContents.isGone(contents.folders.value, "p", "DCIM/102ND810/A.JPG"))
        assertFalse(CardContents.isGone(contents.folders.value, "p", "DCIM/102ND810/B.JPG"))
    }
}
