package de.minipc.appopsshizuku.stealth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Reproduziert die komplette Pipeline: Fixture-APK -> baksmali -> patch ->
 * smali -> neues Dex -> baksmali zurueck. Der Patch muss den Roundtrip ueberstehen
 * (der Assembler darf die eingefuegten Befehle nicht verlieren oder verwerfen).
 */
class PipelineRoundtripTest {

    @Test
    fun roundtrip() {
        val apk = BinaryXmlTestData.fixtureApk()
        val work = File.createTempFile("pipe", "").apply { delete(); mkdirs() }
        try {
            // 1. Dex extrahieren
            val dexFile = File(work, "classes.dex")
            java.util.zip.ZipFile(apk).use { zf ->
                zf.getInputStream(zf.getEntry("classes.dex")).use { input ->
                    dexFile.outputStream().use { input.copyTo(it) }
                }
            }
            // 2. baksmali
            val smaliDir = File(work, "smali")
            BinaryXmlTestData.disassembleDex(dexFile, smaliDir)
            val smaliFile = File(smaliDir, "com/test/fixture/MainActivity.smali")
            assertFalse("ungepatcht ohne FLAG_SECURE", smaliFile.readText().contains("0x2000"))
            // 3. patch
            assertTrue("patchSmali findet onCreate", DexPatcher.patchSmali(smaliFile))
            // 4. smali assembeln
            val outDex = File(work, "new_classes.dex")
            BinaryXmlTestData.assembleDex(smaliDir, outDex)
            // 5. baksmali zurueck
            val backDir = File(work, "back")
            BinaryXmlTestData.disassembleDex(outDex, backDir)
            val back = File(backDir, "com/test/fixture/MainActivity.smali").readText()
            val onCreate = back.substringAfter(".method protected onCreate").substringBefore(".end method")
            assertTrue("FLAG_SECURE ueberlebt den Roundtrip:\n$onCreate", onCreate.contains("0x2000"))
            assertTrue("addFlags ueberlebt den Roundtrip:\n$onCreate", onCreate.contains("Landroid/view/Window;->addFlags(I)V"))
            assertTrue("super.onCreate bleibt", onCreate.contains("Landroid/app/Activity;->onCreate"))
        } finally {
            work.deleteRecursively()
            apk.delete()
        }
    }
}
