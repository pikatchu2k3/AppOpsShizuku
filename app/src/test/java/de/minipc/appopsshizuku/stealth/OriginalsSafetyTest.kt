package de.minipc.appopsshizuku.stealth

import de.minipc.appopsshizuku.shizuku.ShellBackend
import de.minipc.appopsshizuku.shizuku.ShellResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Gesicherte Originale gehen weder durch einen Kopierfehler noch durch eine Neu-Extraktion verloren. */
class OriginalsSafetyTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Zeichnet Befehle auf; `pm path` meldet [apks] Dateien. */
    private class FakeBackend(private val apks: Int) : ShellBackend {
        val befehle = mutableListOf<List<String>>()
        override fun isAvailable() = true
        override fun hasPermission() = true
        override fun exec(vararg args: String): ShellResult {
            befehle += args.toList()
            val out = if (args.take(2) == listOf("pm", "path")) (1..apks).joinToString("\n") { "package:/data/app/x/$it.apk" } else ""
            return ShellResult(0, out, "")
        }
    }

    private fun satz(dir: File, inhalt: String, splits: Int): List<File> {
        dir.mkdirs()
        return listOf(File(dir, "original.apk").apply { writeText("$inhalt-base") }) +
            (1..splits).map { File(dir, "original_split_$it.apk").apply { writeText("$inhalt-split$it") } }
    }

    @Test fun kopierfehlerMittendrinLaesstAltenSatzVollstaendig() {
        val ziel = File(tmp.root, "files/stealth_pkg")
        val alt = satz(ziel, "alt", 2).associate { it.name to it.readBytes() }
        val neu = satz(File(tmp.root, "cache/stealth_pkg"), "neu", 2)
        // Zweite Datei unlesbar -> Kopie bricht nach der ersten ab
        assumeTrue("Test braucht Nicht-root (Leserechte greifen)", neu[1].setReadable(false) && !neu[1].canRead())

        val r = StealthStealer.replaceOriginals(neu, ziel)

        assertTrue(r.isFailure)
        assertEquals(alt.keys, ziel.list()!!.toSet())
        alt.forEach { (name, bytes) -> assertArrayEquals(name, bytes, File(ziel, name).readBytes()) }
        assertFalse(File(ziel.parentFile, "stealth_pkg.neu").exists())
        neu[1].setReadable(true)
    }

    @Test fun erfolgreicheKopieErsetztSatzVollstaendig() {
        val ziel = File(tmp.root, "files/stealth_pkg")
        satz(ziel, "alt", 3)
        val neu = satz(File(tmp.root, "cache/stealth_pkg"), "neu", 1)

        StealthStealer.replaceOriginals(neu, ziel).getOrThrow()

        assertEquals(setOf("original.apk", "original_split_1.apk"), ziel.list()!!.toSet())
        assertEquals("neu-base", File(ziel, "original.apk").readText())
        assertFalse(File(ziel.parentFile, "stealth_pkg.alt").exists())
    }

    @Test fun abbruchZwischenDenUmbenennungenWirdGeheilt() {
        val ziel = File(tmp.root, "files/stealth_pkg")
        satz(File(tmp.root, "files/stealth_pkg.alt"), "alt", 0)
        StealthStealer.recoverInterrupted(ziel)
        assertEquals("alt-base", File(ziel, "original.apk").readText())
    }

    @Test fun mismatchBrichtAbStattZuExtrahieren() {
        val gesichert = satz(File(tmp.root, "files/stealth_pkg"), "alt", 1)  // 2 Dateien
        val backend = FakeBackend(apks = 3)                                    // installiert: 3

        val plan = StealthStealer.planOriginals(gesichert, backend, "pkg")

        assertEquals(StealthStealer.OriginalsPlan.INCOMPLETE, plan)
        // Nur gezaehlt, nichts von der installierten App geholt (kein cat/cp der APKs)
        assertEquals(listOf(listOf("pm", "path", "pkg")), backend.befehle)
        assertEquals("alt-base", gesichert[0].readText())
    }

    @Test fun passendeAnzahlNutztGesicherteOhneNeuExtraktion() {
        val gesichert = satz(File(tmp.root, "files/stealth_pkg"), "alt", 1)
        assertEquals(StealthStealer.OriginalsPlan.USE, StealthStealer.planOriginals(gesichert, FakeBackend(2), "pkg"))
    }

    @Test fun ohneGesicherteWirdExtrahiert() {
        assertEquals(StealthStealer.OriginalsPlan.EXTRACT, StealthStealer.planOriginals(null, FakeBackend(1), "pkg"))
    }
}
