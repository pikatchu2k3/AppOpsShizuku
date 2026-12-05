package de.minipc.appopsshizuku.appops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Random

class MarkerMatcherTest {

    private fun find(data: String, vararg markers: String, chunk: Int = 64 * 1024): Set<String> =
        MarkerMatcher(markers.map { TrackerProbe(it, listOf(it)) })
            .find(ByteArrayInputStream(data.toByteArray(Charsets.ISO_8859_1)), chunk)

    /** Referenz: dieselben Regeln, aber nach Lehrbuch (jede Startposition einzeln) - die Gegenprobe zum Automaten. */
    private fun naive(data: ByteArray, probes: List<TrackerProbe>): Set<String> {
        val hits = mutableSetOf<String>()
        for (p in probes) for (m in p.markers) {
            if (m.isEmpty()) continue
            val mb = m.toByteArray(Charsets.ISO_8859_1)
            for (i in 0..data.size - mb.size) {
                if (!mb.indices.all { data[i + it] == mb[it] }) continue
                val before = if (i == 0) null else data[i - 1]
                val after = if (i + mb.size >= data.size) null else data[i + mb.size]
                val startOk = !MarkerMatcher.isNameByte(mb[0]) || before == null ||
                    !MarkerMatcher.isNameByte(before) || before == 'L'.code.toByte()
                val endOk = m.endsWith("/") || after == null || !MarkerMatcher.isNameByte(after)
                if (startOk && endOk) { hits += p.id; break }
            }
        }
        return hits
    }

    @Test fun vorneUndHinten_grenzen() {
        val m = "io/sentry/"
        assertEquals(setOf(m), find("Lio/sentry/Sentry;", m))
        assertEquals(setOf(m), find("io/sentry/X", m)) // Stromanfang
        assertEquals(setOf(m), find("Lcom/app/shaded/io/sentry/X;", m)) // umbenannte Kopie
        assertEquals(emptySet<String>(), find("Lcom/radio/sentry/X;", m)) // 'io' ist Ende von 'radio'
        val e = "com/segment/analytics"
        assertEquals(setOf(e), find("Lcom/segment/analytics;", e))
        assertEquals(emptySet<String>(), find("Lcom/segment/analyticsx;", e))
    }

    @Test fun markerMitFuehrendemSchraegstrich_pruefenDavorNichts() {
        assertEquals(setOf("/tealium/"), find("Lcom/tealium/Tealium;", "/tealium/"))
        assertEquals(setOf("/tealium/"), find("Lcom/foo/tealium/X;", "/tealium/"))
    }

    @Test fun ueberlappendeMarker_undMarkerInMarker() {
        val ms = arrayOf("com/a/b", "com/a/b/c", "a/b/c/d", "b/c")
        assertEquals(ms.toSet(), find("Lcom/a/b/c/d;", *ms)) // b/c steht nach "/", a/b/c/d nach "/"
        assertEquals(setOf("com/a/b"), find("Lcom/a/b;", *ms))
    }

    @Test fun gleicheId_mehrereMarker_undLeereWerden_ignoriert() {
        val probes = listOf(
            TrackerProbe("X", listOf("com/nix/da", "")),
            TrackerProbe("X", listOf("io/sentry/")),
            TrackerProbe("leer", listOf("")),
            TrackerProbe("ohne", emptyList())
        )
        val mm = MarkerMatcher(probes)
        assertEquals(listOf("X"), mm.ids)
        assertEquals(setOf("X"), mm.find(ByteArrayInputStream("Lio/sentry/A;".toByteArray())))
        assertEquals(emptySet<String>(), mm.find(ByteArrayInputStream(ByteArray(0))))
    }

    @Test fun bereitsGefundenes_wirdNichtNeuGesucht_undFruehAbbruch() {
        val mm = MarkerMatcher(listOf(TrackerProbe("A", listOf("com/aaa/")), TrackerProbe("B", listOf("com/bbb/"))))
        val found = mutableSetOf("A")
        val counting = object : java.io.InputStream() {
            var reads = 0
            override fun read() = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                reads++
                val s = "Lcom/bbb/X;".toByteArray()
                System.arraycopy(s, 0, b, off, s.size)
                return s.size
            }
        }
        mm.scan(counting, found)
        assertEquals(setOf("A", "B"), found)
        assertEquals(1, counting.reads)
    }

    @Test fun gleichwertigMitReferenz_zufallsStroeme_alleChunkGroessen() {
        val rnd = Random(42)
        val alphabet = "abLc/_9.\$;\u0000"
        val markerPool = listOf(
            "ab/c", "b/c/", "Lab", "/ab/", "c/ab", "ab", "a/b/c/ab", "9_c", "/c/", "L/", "ab/cab/c", "bb/b"
        )
        repeat(300) {
            val probes = (0 until 1 + rnd.nextInt(6)).map { i ->
                TrackerProbe("p$i", (0..rnd.nextInt(3)).map { markerPool[rnd.nextInt(markerPool.size)] })
            }
            val data = ByteArray(rnd.nextInt(120)) { alphabet[rnd.nextInt(alphabet.length)].code.toByte() }
            val expected = naive(data, probes)
            val mm = MarkerMatcher(probes)
            for (chunk in listOf(1, 2, 3, 7, 64 * 1024)) {
                assertEquals(
                    "chunk=$chunk data=${String(data, Charsets.ISO_8859_1).replace("\u0000", "0")} probes=${probes.map { it.markers }}",
                    expected, mm.find(ByteArrayInputStream(data), chunk)
                )
            }
        }
    }

    @Test fun vieleMarker_grosserStrom_schnellGenug() {
        val probes = (0 until 1500).map { TrackerProbe("t$it", listOf("com/vendor$it/sdk/", "io/other$it")) }
        val mm = MarkerMatcher(probes)
        val filler = ByteArray(40 * 1024 * 1024) { ('a' + it % 20).code.toByte() }
        val t0 = System.nanoTime()
        val hit = mm.find(ByteArrayInputStream(filler))
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(hit.isEmpty())
        assertTrue("40 MB in $ms ms", ms < 5000)
        assertTrue(mm.find(ByteArrayInputStream("Lcom/vendor1499/sdk/X;".toByteArray())).contains("t1499"))
        assertFalse(mm.find(ByteArrayInputStream("Lcom/vendor1500/sdk/X;".toByteArray())).isNotEmpty())
    }
}
