package de.minipc.appopsshizuku.stealth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Testet den FLAG_SECURE-Dex-Patch auf dem Host gegen die Fixture-APK ([BinaryXmlTestData.fixtureApk]). */
class DexPatcherTest {

    private fun onCreateSmali(dex: ByteArray, work: File): String {
        val dexFile = File(work, "check.dex").apply { writeBytes(dex) }
        val out = File(work, "check_smali")
        BinaryXmlTestData.disassembleDex(dexFile, out)
        return File(out, "com/test/fixture/MainActivity.smali").readText()
    }

    @Test
    fun patchForSecure_setztFlagSecureInOnCreate() {
        val apk = BinaryXmlTestData.fixtureApk()
        val work = File.createTempFile("dexwork", "").apply { delete(); mkdirs() }
        try {
            val originalDex = java.util.zip.ZipFile(apk).use { zf -> zf.getInputStream(zf.getEntry("classes.dex")).readBytes() }
            assertFalse("ungepatcht ohne addFlags", onCreateSmali(originalDex, work).contains("addFlags"))

            val result = DexPatcher.patchForSecure(apk, work, BinaryXmlTestData.FIXTURE_ACTIVITY)

            assertTrue("Dex-Patch muss ein neues classes.dex liefern, war: ${result.keys}", result.keys == setOf("classes.dex"))
            val smali = onCreateSmali(result.getValue("classes.dex"), work)
            assertTrue("FLAG_SECURE (0x2000) gesetzt:\n$smali", smali.contains("0x2000"))
            assertTrue("Window.addFlags aufgerufen:\n$smali", smali.contains("Landroid/view/Window;->addFlags(I)V"))
        } finally {
            work.deleteRecursively()
            apk.delete()
        }
    }
}
