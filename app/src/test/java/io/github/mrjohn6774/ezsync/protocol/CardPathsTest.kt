package io.github.mrjohn6774.ezsync.protocol

import io.github.mrjohn6774.ezsync.core.protocol.CardPaths
import org.junit.Assert.assertEquals
import org.junit.Test

class CardPathsTest {
    @Test fun `dos paths normalise`() {
        assertEquals("DCIM/102ND810", CardPaths.fromDos("A:\\DCIM\\102ND810"))
        assertEquals("", CardPaths.fromDos("A:"))
        assertEquals("DCIM/X.JPG", CardPaths.fromDos("DCIM\\X.JPG"))
        assertEquals("DCIM", CardPaths.fromDos("A:\\\\DCIM\\.\\"))
    }

    @Test fun `query encoding matches the card's own links`() {
        assertEquals("A:", CardPaths.toEncodedDosQuery(null))
        assertEquals("A:%5CDCIM%5C102ND810", CardPaths.toEncodedDosQuery("DCIM/102ND810"))
        assertEquals("A:%5CMY%20DIR%5C%E6%97%A5", CardPaths.toEncodedDosQuery("MY DIR/日"))
    }
}
