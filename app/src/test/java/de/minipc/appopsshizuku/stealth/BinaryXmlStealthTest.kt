package de.minipc.appopsshizuku.stealth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifiziert die Stealth-AXML-Surgery mit aapt2 (echter Android-Toolchain-Parser):
 * Das Manifest der Fixture-APK ([BinaryXmlTestData.fixtureApk]) wird gepatcht und per
 * `aapt2 dump xmltree` geprueft, ob excludeFromRecents=true in der Launcher-Activity steht
 * bzw. die LAUNCHER-Kategorie entfernt wurde.
 */
class BinaryXmlStealthTest {

    private val original: ByteArray by lazy {
        val apk = BinaryXmlTestData.fixtureApk()
        try {
            java.util.zip.ZipFile(apk).use { zf -> zf.getInputStream(zf.getEntry("AndroidManifest.xml")).readBytes() }
        } finally {
            apk.delete()
        }
    }

    private fun isExcludeTrue(dump: String) =
        dump.contains("excludeFromRecents(0x01010017)=(Boolean) true") ||
            dump.contains("excludeFromRecents(0x01010017)=(Boolean) 0x1") ||
            dump.contains("excludeFromRecents(0x01010017)=true")

    @Test
    fun setExcludeFromRecents_patchtManifestKorrekt() {
        val vorher = BinaryXmlTestData.xmltree(original)
        assertFalse("ungepatcht ohne excludeFromRecents", vorher.contains("excludeFromRecents"))

        val patched = BinaryXml.setExcludeFromRecents(original)
        assertFalse("Manifest muss sich aendern", patched.contentEquals(original))
        val dump = BinaryXmlTestData.xmltree(patched)
        assertTrue("excludeFromRecents muss true sein (Boolean, echte ID 0x01010017):\n$dump", isExcludeTrue(dump))
        // Nur excludeFromRecents gepatcht: Launcher-Kategorie und Permissions bleiben
        assertTrue("LAUNCHER-Kategorie bleibt erhalten", dump.contains("android.intent.category.LAUNCHER"))
        assertTrue("Permissions bleiben", dump.contains("android.permission.CAMERA"))
    }

    @Test
    fun removeCategoryLauncher_entferntLauncherKategorie() {
        assertTrue(BinaryXmlTestData.xmltree(original).contains("android.intent.category.LAUNCHER"))
        val dump = BinaryXmlTestData.xmltree(BinaryXml.removeCategoryLauncher(original))
        assertFalse("LAUNCHER-Kategorie muss entfernt sein", dump.contains("android.intent.category.LAUNCHER"))
        assertTrue("MAIN-Action bleibt", dump.contains("android.intent.action.MAIN"))
    }

    @Test
    fun beidePatches_kombinierbar() {
        val patched = BinaryXml.removeCategoryLauncher(BinaryXml.setExcludeFromRecents(original))
        val dump = BinaryXmlTestData.xmltree(patched)
        assertTrue("excludeFromRecents gesetzt", isExcludeTrue(dump))
        assertFalse("LAUNCHER-Kategorie entfernt", dump.contains("android.intent.category.LAUNCHER"))
    }
}
