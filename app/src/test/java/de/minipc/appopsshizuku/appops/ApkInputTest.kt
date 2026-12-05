package de.minipc.appopsshizuku.appops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkInputTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun zip(name: String, vararg entries: Pair<String, ByteArray>): File {
        val f = tmp.newFile(name)
        ZipOutputStream(f.outputStream()).use { z ->
            for ((n, b) in entries) {
                z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry()
            }
        }
        return f
    }

    private fun apk(name: String, marker: String = "Lcom/mixpanel/android/X;") =
        zip(name, "AndroidManifest.xml" to ByteArray(4), "classes.dex" to marker.toByteArray())

    private fun bytes(f: File) = f.readBytes()

    @Test fun einfacheApk_bleibtUnveraendert() {
        val f = apk("a.apk")
        val p = ApkInput.prepare(f, tmp.newFolder("w1"))
        assertFalse(p.bundle)
        assertEquals(listOf(f), p.apks)
    }

    @Test fun nurDex_ohneManifest_zaehltAlsApk() {
        val f = zip("b.apk", "classes2.dex" to ByteArray(8))
        assertFalse(ApkInput.prepare(f, tmp.newFolder("w2")).bundle)
    }

    @Test fun bundle_wirdAusgepackt_basisZuerst_namenNieAlsPfad() {
        val a = bytes(apk("x1.apk"))
        val b = bytes(apk("x2.apk", "Lcom/adjust/sdk/Y;"))
        val bundle = zip(
            "t.apks",
            "splits/config.de.apk" to b, "manifest.json" to "{}".toByteArray(), "../../evil.apk" to a, "base.apk" to a
        )
        val work = tmp.newFolder("w3")
        val p = ApkInput.prepare(bundle, work)
        assertTrue(p.bundle)
        assertEquals(3, p.apks.size)
        assertTrue(p.apks.all { it.parentFile == work && it.name.matches(Regex("part\\d\\.apk")) })
        // base.apk (Eintrag 3 -> part2) steht vorn, die Sprach-Aufteilung hinten
        assertEquals("part2.apk", p.apks.first().name)
        assertEquals("part0.apk", p.apks.last().name)
        assertFalse(File(work.parentFile.parentFile, "evil.apk").exists())
    }

    @Test fun keinApk_keinBundle_nichtEinmalZip_werfenIOException() {
        for (f in listOf(zip("c.zip", "foo.txt" to ByteArray(3)), tmp.newFile("d.bin").also { it.writeText("kein zip") })) {
            try {
                ApkInput.prepare(f, tmp.newFolder())
                fail("erwartet: IOException fuer ${f.name}")
            } catch (_: IOException) {
            }
        }
    }

    @Test fun grenze_beimAuspacken_wirdGemeldet() {
        val big = ByteArray(5000) { (it * 31).toByte() }
        val bundle = zip("e.apks", "a.apk" to big, "b.apk" to big)
        try {
            ApkInput.prepare(bundle, tmp.newFolder("w5"), limit = 7000)
            fail("erwartet: TooBig")
        } catch (e: ApkInput.TooBig) {
            assertEquals(7000, e.limitBytes)
        }
    }

    @Test fun kopie_mitGrenze() {
        val data = ByteArray(10_000) { it.toByte() }
        val ok = tmp.newFile("k1")
        assertEquals(10_000, ApkInput.copyLimited(ByteArrayInputStream(data), ok, 10_000))
        assertTrue(data.contentEquals(ok.readBytes()))
        try {
            ApkInput.copyLimited(ByteArrayInputStream(data), tmp.newFile("k2"), 9_999)
            fail("erwartet: TooBig")
        } catch (_: ApkInput.TooBig) {
        }
    }

    @Test fun ordnung_basisVorUebrigenVorKonfiguration() {
        val f = { n: String -> File(n) }
        val sorted = ApkInput.orderForManifest(
            listOf("config.arm64_v8a.apk" to f("1"), "split_feature.apk" to f("2"), "app.apk" to f("3"), "base.apk" to f("4"))
        )
        assertEquals(listOf("4", "3", "1", "2"), sorted.map { it.name })
    }

    @Test fun bundle_scanFindetTrackerInnerhalbDerTeile() {
        val bundle = zip("f.apks", "base.apk" to bytes(apk("y1.apk", "Lcom/mixpanel/android/X;")), "config.de.apk" to bytes(apk("y2.apk", "nix")))
        val p = ApkInput.prepare(bundle, tmp.newFolder("w6"))
        val db = TrackerDatabase.curatedOnly()
        val r = TrackerCodeScan.scanWithInfo(p.apks, db.matcher)
        assertEquals(setOf("Mixpanel"), r.found)
        assertTrue(r.complete)
    }
}
