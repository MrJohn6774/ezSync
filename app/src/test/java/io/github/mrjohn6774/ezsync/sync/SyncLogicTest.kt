package io.github.mrjohn6774.ezsync.sync

import io.github.mrjohn6774.ezsync.core.model.FileKind
import io.github.mrjohn6774.ezsync.core.model.InitialPolicy
import io.github.mrjohn6774.ezsync.core.model.RemoteEntry
import io.github.mrjohn6774.ezsync.core.model.SyncMode
import io.github.mrjohn6774.ezsync.core.network.Backoff
import io.github.mrjohn6774.ezsync.core.sync.RemoteIdentity
import io.github.mrjohn6774.ezsync.core.sync.StabilityTracker
import io.github.mrjohn6774.ezsync.core.sync.SyncPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncLogicTest {
    private fun file(path: String, size: Long? = 1000, mtime: Long? = 1_000L) =
        RemoteEntry(path = path, name = path.substringAfterLast('/'), isDirectory = false, url = "http://c/$path",
            sizeBytes = size, modifiedAt = mtime)

    @Test fun `identity combines profile path size and time and ignores case`() {
        val a = RemoteIdentity.of("p1", file("DCIM/100ND810/DSC_0001.JPG"))
        assertEquals(a, RemoteIdentity.of("p1", file("dcim/100nd810/dsc_0001.jpg")))
        assertNotEquals(a, RemoteIdentity.of("p2", file("DCIM/100ND810/DSC_0001.JPG")))
        // Same name after card format: different size/time => different identity.
        assertNotEquals(a, RemoteIdentity.of("p1", file("DCIM/100ND810/DSC_0001.JPG", size = 2000, mtime = 9_000L)))
    }

    @Test fun `identity tolerates missing metadata`() {
        assertEquals("p|DCIM/X.JPG|?|?", RemoteIdentity.of("p", file("DCIM/X.JPG", null, null)))
    }

    @Test fun `file is stable after two identical sightings and the settle delay`() {
        val t = StabilityTracker(settleMs = 2000)
        val f = file("DCIM/100/A.JPG")
        t.observe(listOf("DCIM/100"), listOf(f), now = 0)
        assertFalse(t.isStable(f, now = 0))
        t.observe(listOf("DCIM/100"), listOf(f), now = 1000)
        assertFalse("settle delay not reached", t.isStable(f, now = 1000))
        t.observe(listOf("DCIM/100"), listOf(f), now = 5000)
        assertTrue(t.isStable(f, now = 5000))
    }

    @Test fun `growing file resets stability`() {
        val t = StabilityTracker(settleMs = 0)
        t.observe(listOf("DCIM/100"), listOf(file("DCIM/100/A.JPG", size = 0)), 0)
        t.observe(listOf("DCIM/100"), listOf(file("DCIM/100/A.JPG", size = 0)), 5000)
        assertFalse("zero-size entries are never stable", t.isStable(file("DCIM/100/A.JPG", size = 0), 5000))
        t.observe(listOf("DCIM/100"), listOf(file("DCIM/100/A.JPG", size = 500)), 10000)
        assertFalse(t.isStable(file("DCIM/100/A.JPG", size = 500), 10000))
        t.observe(listOf("DCIM/100"), listOf(file("DCIM/100/A.JPG", size = 500)), 15000)
        assertTrue(t.isStable(file("DCIM/100/A.JPG", size = 500), 15000))
    }

    @Test fun `files in folders not scanned keep their observations`() {
        val t = StabilityTracker(settleMs = 0)
        val a = file("DCIM/100/A.JPG")
        t.observe(listOf("DCIM/100"), listOf(a), 0)
        t.observe(listOf("DCIM/101"), emptyList(), 1)
        assertTrue(t.isTracked(a))
        t.observe(listOf("DCIM/100"), emptyList(), 2)
        assertFalse("removed from a scanned folder", t.isTracked(a))
    }

    private fun plan(
        entries: List<RemoteEntry>, mode: SyncMode = SyncMode.JPEG_ONLY, policy: InitialPolicy = InitialPolicy.NEW_ONLY,
        baseline: Set<String> = emptySet(), imported: Set<String> = emptySet(), open: Set<String> = emptySet(),
        stable: Boolean = true,
    ) = SyncPlanner.plan("p", entries, mode, policy, baseline, imported, open) { stable }

    @Test fun `jpeg only mode ignores NEF pairs`() {
        val p = plan(listOf(file("DCIM/1/A.JPG"), file("DCIM/1/A.NEF"), file("DCIM/1/B.MOV")))
        assertEquals(listOf("DCIM/1/A.JPG"), p.toEnqueue.map { it.path })
    }

    @Test fun `modes accept the right kinds`() {
        assertTrue(SyncMode.RAW_ONLY.accepts(FileKind.RAW))
        assertFalse(SyncMode.RAW_ONLY.accepts(FileKind.JPEG))
        assertTrue(SyncMode.RAW_AND_JPEG.accepts(FileKind.JPEG) && SyncMode.RAW_AND_JPEG.accepts(FileKind.RAW))
        assertFalse(SyncMode.RAW_AND_JPEG.accepts(FileKind.VIDEO))
        assertTrue(SyncMode.ALL_MEDIA.accepts(FileKind.VIDEO))
        assertFalse(SyncMode.ALL_MEDIA.accepts(FileKind.OTHER))
        assertFalse(SyncMode.MANUAL.accepts(FileKind.JPEG))
    }

    @Test fun `baseline files are skipped only in new-only policy`() {
        val old = file("DCIM/1/OLD.JPG")
        val base = setOf(RemoteIdentity.of("p", old))
        assertTrue(plan(listOf(old), baseline = base).toEnqueue.isEmpty())
        assertEquals(1, plan(listOf(old), baseline = base, policy = InitialPolicy.IMPORT_ALL).toEnqueue.size)
        assertTrue(plan(listOf(old), policy = InitialPolicy.BROWSE_ONLY).toEnqueue.isEmpty())
    }

    @Test fun `imported and already queued files are not queued again`() {
        val a = file("DCIM/1/A.JPG")
        val b = file("DCIM/1/B.JPG")
        val p = plan(listOf(a, b), imported = setOf(RemoteIdentity.of("p", a)), open = setOf(RemoteIdentity.of("p", b)))
        assertTrue(p.toEnqueue.isEmpty())
    }

    @Test fun `reused filename after format is a new file`() {
        val before = file("DCIM/100/DSC_0001.JPG", size = 1000, mtime = 1)
        val after = file("DCIM/100/DSC_0001.JPG", size = 1200, mtime = 99)
        val p = plan(listOf(after), imported = setOf(RemoteIdentity.of("p", before)))
        assertEquals(1, p.toEnqueue.size)
    }

    @Test fun `unstable files wait`() {
        val p = plan(listOf(file("DCIM/1/A.JPG")), stable = false)
        assertTrue(p.toEnqueue.isEmpty())
        assertEquals(1, p.waitingForStability.size)
    }

    @Test fun `queue order is capture order`() {
        val p = plan(listOf(file("DCIM/1/B.JPG", mtime = 20), file("DCIM/1/A.JPG", mtime = 30), file("DCIM/1/C.JPG", mtime = 10)))
        assertEquals(listOf("C.JPG", "B.JPG", "A.JPG"), p.toEnqueue.map { it.name })
    }

    @Test fun `backoff follows spec and caps at 30s`() {
        assertEquals(listOf(2000L, 5000L, 10000L, 20000L, 30000L, 30000L), (1..6).map(Backoff::delayFor))
    }
}
