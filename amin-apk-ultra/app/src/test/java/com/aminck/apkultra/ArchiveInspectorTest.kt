package com.aminck.apkultra

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveInspectorTest {
    private fun archive(vararg files: Pair<String, ByteArray>): File {
        val file = File.createTempFile("inspect", ".zip")
        ZipOutputStream(file.outputStream()).use { zip -> files.forEach { (name, content) -> zip.putNextEntry(ZipEntry(name)); zip.write(content); zip.closeEntry() } }
        file.deleteOnExit(); return file
    }
    @Test fun `recognizes manifest dex and abi`() {
        val result = ArchiveInspector.inspect(archive("AndroidManifest.xml" to byteArrayOf(1), "classes.dex" to byteArrayOf(100,101,120,10,48,51,53,0), "lib/arm64-v8a/libx.so" to byteArrayOf(1)))
        assertTrue(result.complete); assertTrue(result.manifest); assertTrue(result.dex); assertEquals(setOf("arm64-v8a"), result.abis); assertTrue(result.findings.isEmpty())
    }
    @Test fun `reports missing manifest and invalid dex`() {
        val result = ArchiveInspector.inspect(archive("classes.dex" to byteArrayOf(1,2)))
        assertTrue(result.findings.any { it.code == "NO_MANIFEST" }); assertTrue(result.findings.any { it.code == "DEX_MAGIC" })
    }
    @Test fun `incomplete zip is not reported complete`() {
        val file = archive("AndroidManifest.xml" to byteArrayOf(1)); file.writeBytes(file.readBytes().copyOf(10))
        val result = ArchiveInspector.inspect(file); assertFalse(result.complete); assertTrue(result.findings.any { it.code == "ZIP_READ" }); assertFalse(result.findings.any { it.code == "NO_MANIFEST" })
    }
    @Test fun `stops on uncompressed size limit`() {
        val result = ArchiveInspector.inspect(archive("AndroidManifest.xml" to ByteArray(20)), maxTotal = 10)
        assertFalse(result.complete); assertTrue(result.findings.any { it.code == "SIZE_LIMIT" })
    }
    @Test fun `stops on entry limit`() {
        val result = ArchiveInspector.inspect(archive("a" to byteArrayOf(1), "b" to byteArrayOf(2)), maxEntries = 1)
        assertFalse(result.complete); assertTrue(result.findings.any { it.code == "ENTRY_LIMIT" })
    }
}
