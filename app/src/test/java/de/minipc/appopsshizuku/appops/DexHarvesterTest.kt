package de.minipc.appopsshizuku.appops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DexHarvesterTest {

    @get:Rule val tmp = TemporaryFolder()

    /** Dex-artiger Strom: jeder String hat ein Laengenbyte davor und ein NUL dahinter. */
    private fun dex(vararg strings: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(1, 2, 3, 0, 0, 7)) // Kopf-Muell
        for (s in strings) {
            out.write(s.length and 0x7F)
            out.write(s.toByteArray(Charsets.ISO_8859_1))
            out.write(0)
        }
        return out.toByteArray()
    }

    private fun harvest(data: ByteArray, chunk: Int = 64 * 1024): Pair<Map<String, Int>, Map<String, Int>> {
        val p = HashMap<String, Int>()
        val h = HashMap<String, Int>()
        DexHarvester.harvestStream(ByteArrayInputStream(data), p, h, chunk)
        return p to h
    }

    @Test fun typnamen_werdenZuPaketenGezaehlt() {
        val (p, _) = harvest(dex("Lcom/vendor/sdk/Foo;", "Lcom/vendor/sdk/Bar\$Inner;", "Lcom/other/lib/net/Baz;", "[Lcom/vendor/sdk/Foo;"))
        assertEquals(3, p["com/vendor/sdk"])
        assertEquals(1, p["com/other/lib/net"])
        assertEquals(2, p.size)
    }

    @Test fun signaturen_mitGenerics_undMehrereTypenImString() {
        val (p, _) = harvest(dex("Ljava/util/List<Lcom/vendor/sdk/Foo;>;", "(Lcom/a1/b1/C;Lcom/d1/e1/F;)V"))
        assertEquals(1, p["java/util"])
        assertEquals(1, p["com/vendor/sdk"])
        assertEquals(1, p["com/a1/b1"])
        assertEquals(1, p["com/d1/e1"])
    }

    @Test fun laengenbyteL_wirdNichtZumPaket() {
        // Laenge 76 = 'L': der String "Lcom/vendor/sdk/Foo;" steht dann als "LLcom/vendor/sdk/Foo;" im Strom
        val data = byteArrayOf(0) + "LLcom/vendor/sdk/Foo;".toByteArray() + byteArrayOf(0)
        val (p, _) = harvest(data)
        assertEquals(mapOf("com/vendor/sdk" to 1), p)
    }

    @Test fun keineTypnamen_keinTreffer() {
        val (p, _) = harvest(dex("Lcom/foo;", "Lfoo/bar;", "Hello World; L/a/b;", "Lcom/vendor/sdk/", "Lokal/x/y"))
        assertTrue(p.toString(), p.isEmpty())
    }

    @Test fun hosts_ausUrls() {
        val (_, h) = harvest(dex("https://api.Vendor.com/v1/events", "http://stats.example.org:8080/x", "https://localhost/x", "https://1.2.3.4/x", "see https://docs.foo.io."))
        assertEquals(setOf("api.vendor.com", "stats.example.org", "docs.foo.io"), h.keys)
    }

    @Test fun uebersprungeneLangeStrings_undChunkUnabhaengig() {
        val long = "x".repeat(DexHarvester.MAX_TOKEN + 50) + "Lcom/vendor/hidden/Foo;"
        val data = dex("Lcom/vendor/sdk/A;", long, "Lcom/vendor/sdk/B;", "https://t.example.com/")
        val ref = harvest(data)
        assertEquals(mapOf("com/vendor/sdk" to 2), ref.first)
        for (chunk in listOf(1, 2, 5, 63, 1024)) assertEquals("chunk=$chunk", ref, harvest(data, chunk))
    }

    @Test fun zip_dexUndNativeBibliotheken_undBudget() {
        val f = tmp.newFile("a.apk")
        ZipOutputStream(f.outputStream()).use { z ->
            fun put(n: String, b: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
            put("classes.dex", dex("Lcom/vendor/sdk/A;"))
            put("classes2.dex", dex("Lcom/vendor/two/B;", "https://x.vendor.com/"))
            put("lib/arm64-v8a/libVendor-Core.so", ByteArray(4))
            put("lib/x86/libvendor-core.so", ByteArray(4))
            put("assets/classes.dex.txt", dex("Lcom/no/pe/C;"))
        }
        val r = DexHarvester.harvest(listOf(f))
        assertEquals(setOf("com/vendor/sdk", "com/vendor/two"), r.packages.keys)
        assertEquals(setOf("x.vendor.com"), r.hosts.keys)
        assertEquals(setOf("vendor-core"), r.nativeLibs)
        assertFalse(r.truncated)
        assertTrue(r.failedFiles.isEmpty())
        val small = DexHarvester.harvest(listOf(f), maxBytes = 10)
        assertTrue(small.truncated)
    }

    @Test fun defekteDatei_stuerztNichtAb() {
        val bad = tmp.newFile("bad.apk").also { it.writeText("kein zip") }
        val r = DexHarvester.harvest(listOf(bad, File(tmp.root, "fehlt.apk")))
        assertEquals(2, r.failedFiles.size)
        assertTrue(r.packages.isEmpty())
    }

    @Test fun gescheiterteFolge_davorUndDahinterTrotzdemRichtig() {
        val (p, _) = harvest(dex("Lab/cd Lcom/vendor/sdk/A; Lx", "(IJLcom/vendor/two/B;)V", "Lfoo/bar/baz/"))
        assertEquals(mapOf("com/vendor/sdk" to 1, "com/vendor/two" to 1), p)
    }

    @Test fun langeFolgeOhneTypnamen_bleibtSchnell() {
        val worst = "L".repeat(DexHarvester.MAX_TOKEN - 10)
        val data = dex(*Array(2000) { worst })
        val t0 = System.nanoTime()
        val (p, _) = harvest(data)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(p.isEmpty())
        assertTrue("$ms ms", ms < 2000)
    }
}
