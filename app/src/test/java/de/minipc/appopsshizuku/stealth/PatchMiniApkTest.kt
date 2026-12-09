package de.minipc.appopsshizuku.stealth

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Wendet BinaryXml.setExcludeFromRecents auf die aapt2-korrekte Fixture-APK an und baut daraus
 * eine vollstaendige APK (Manifest + resources.arsc STORED, Rest unveraendert). aapt2 muss die
 * neue APK lesen und excludeFromRecents sehen; der Code (classes.dex) bleibt bytegleich.
 */
class PatchMiniApkTest {

    @Test
    fun patchMiniApk() {
        val apk = BinaryXmlTestData.fixtureApk()
        val out = File.createTempFile("fixture_patched", ".apk")
        try {
            val manifest = ZipFile(apk).use { zf -> zf.getInputStream(zf.getEntry("AndroidManifest.xml")).readBytes() }
            assertFalse("ungepatcht ohne excludeFromRecents", BinaryXmlTestData.xmltree(manifest).contains("excludeFromRecents"))
            val patched = BinaryXml.setExcludeFromRecents(manifest)

            // Neues APK zusammenbauen: Manifest ersetzen, Rest aus Original
            // WICHTIG: AndroidManifest.xml MUSS STORED (unkomprimiert) sein!
            ZipOutputStream(out.outputStream()).use { zos ->
                ZipFile(apk).use { zf ->
                    for (e in zf.entries()) {
                        val ze = ZipEntry(e.name)
                        if (e.name == "AndroidManifest.xml" || e.name == "resources.arsc") {
                            val bytes = if (e.name == "AndroidManifest.xml") patched else zf.getInputStream(e).use { it.readBytes() }
                            ze.method = ZipEntry.STORED
                            ze.size = bytes.size.toLong()
                            ze.compressedSize = bytes.size.toLong()
                            ze.crc = java.util.zip.CRC32().apply { update(bytes) }.value
                            zos.putNextEntry(ze)
                            zos.write(bytes)
                        } else {
                            zos.putNextEntry(ze)
                            zf.getInputStream(e).use { it.copyTo(zos) }
                        }
                        zos.closeEntry()
                    }
                }
            }

            val proc = ProcessBuilder(BinaryXmlTestData.aapt2, "dump", "xmltree", out.absolutePath, "--file", "AndroidManifest.xml")
                .redirectErrorStream(true).start()
            val dump = proc.inputStream.bufferedReader().readText()
            assertEquals("aapt2 muss die gebaute APK lesen:\n$dump", 0, proc.waitFor())
            assertTrue("excludeFromRecents gesetzt:\n$dump", dump.contains("excludeFromRecents(0x01010017)"))
            ZipFile(out).use { neu ->
                ZipFile(apk).use { alt ->
                    assertEquals(ZipEntry.STORED, neu.getEntry("AndroidManifest.xml").method)
                    assertArrayEquals(
                        "classes.dex unveraendert",
                        alt.getInputStream(alt.getEntry("classes.dex")).readBytes(),
                        neu.getInputStream(neu.getEntry("classes.dex")).readBytes()
                    )
                }
            }
        } finally {
            out.delete()
            apk.delete()
        }
    }
}
