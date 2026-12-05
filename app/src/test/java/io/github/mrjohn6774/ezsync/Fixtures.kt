package io.github.mrjohn6774.ezsync

object Fixtures {
    const val HW = "fixtures/ezshare/hardware-lz1801-2016-03-19"
    const val SYN = "fixtures/ezshare/synthetic"

    fun text(path: String): String = bytes(path).toString(Charsets.UTF_8)

    fun bytes(path: String): ByteArray =
        requireNotNull(Fixtures::class.java.classLoader!!.getResourceAsStream(path)) { "Missing fixture $path" }
            .use { it.readBytes() }
}
