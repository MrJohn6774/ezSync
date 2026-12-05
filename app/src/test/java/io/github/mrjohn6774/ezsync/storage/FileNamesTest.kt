package io.github.mrjohn6774.ezsync.storage

import io.github.mrjohn6774.ezsync.core.model.FolderOrganization
import io.github.mrjohn6774.ezsync.core.storage.FileNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class FileNamesTest {
    @Test fun `original camera names are preserved`() {
        assertEquals("_CYH5714.JPG", FileNames.sanitizeFileName("_CYH5714.JPG"))
        assertEquals("DSC_0001.NEF", FileNames.sanitizeFileName("DSC_0001.NEF"))
        assertTrue(FileNames.isSafeFileName("DSC_0001.JPG"))
    }

    @Test fun `unsafe names are rejected or neutralised`() {
        assertEquals("passwd", FileNames.sanitizeFileName("../../etc/passwd"))
        assertEquals("evil.jpg", FileNames.sanitizeFileName("..\\..\\evil.jpg"))
        assertEquals("photo", FileNames.sanitizeFileName(".."))
        assertEquals("photo", FileNames.sanitizeFileName(""))
        assertEquals("a_b.jpg", FileNames.sanitizeFileName("a\u0000b.jpg"))
        assertEquals("hidden.jpg", FileNames.sanitizeFileName(".hidden.jpg"))
        assertFalse(FileNames.isSafeFileName("../x.jpg"))
        assertFalse(FileNames.isSafeFileName("a:b.jpg"))
    }

    @Test fun `profile segment cannot escape the app folder`() {
        assertEquals("Nikon-D810", FileNames.sanitizeSegment("Nikon D810"))
        assertEquals("etc", FileNames.sanitizeSegment("../../etc"))
        assertEquals("Camera", FileNames.sanitizeSegment("../.."))
    }

    @Test fun `relative path follows the chosen organisation`() {
        val t = LocalDateTime.of(2026, 12, 3, 10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val imp = LocalDateTime.of(2026, 12, 6, 10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        fun rp(o: FolderOrganization) = FileNames.relativePath("Pictures/ezSync", o, "Nikon D810", t, imp, "102ND810", ZoneOffset.UTC)
        assertEquals("Pictures/ezSync/Nikon-D810/2026-12-03/", rp(FolderOrganization.PROFILE_CAPTURE_DATE))
        assertEquals("Pictures/ezSync/Nikon-D810/2026-12-06/", rp(FolderOrganization.PROFILE_IMPORT_DATE))
        assertEquals("Pictures/ezSync/Nikon-D810/102ND810/", rp(FolderOrganization.PROFILE_CAMERA_FOLDER))
        assertEquals("Pictures/ezSync/2026-12-03/", rp(FolderOrganization.CAPTURE_DATE))
        assertEquals("Pictures/ezSync/", rp(FolderOrganization.FLAT))
    }
}
