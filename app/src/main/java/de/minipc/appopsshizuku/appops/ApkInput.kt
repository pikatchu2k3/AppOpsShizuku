package de.minipc.appopsshizuku.appops

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Macht aus einer gewaehlten Datei die APK-Dateien, die gescannt werden: eine einfache APK bleibt, wie sie ist;
 * ein Bundle (`.apks`, `.xapk`, `.apkm`: ein Zip mit mehreren APKs) wird in seine APKs ausgepackt. Es wird nichts
 * installiert oder ausgefuehrt, nur gelesen. Reine JVM-Logik.
 */
object ApkInput {

    /** Obergrenze fuer Kopie und Auspacken (Schutz vor vollem Speicher und Zip-Bomben). */
    const val MAX_BYTES = 2L * 1024 * 1024 * 1024

    class TooBig(val limitBytes: Long) : IOException("Datei groesser als ${limitBytes / (1024 * 1024)} MB")

    /** [apks] = zu scannende Dateien, die mit Manifest zuerst; [bundle] = aus einem Bundle ausgepackt. */
    class Prepared(val apks: List<File>, val bundle: Boolean)

    /** Kopiert [input] nach [dest], hoechstens [limit] Bytes; sonst [TooBig]. Rueckgabe: kopierte Bytes. */
    fun copyLimited(input: InputStream, dest: File, limit: Long = MAX_BYTES): Long {
        var total = 0L
        dest.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > limit) throw TooBig(limit)
                out.write(buf, 0, n)
            }
        }
        return total
    }

    /**
     * [src] ist ein Zip. Hat es ein `AndroidManifest.xml` oder `classes*.dex` auf oberster Ebene, ist es
     * selbst die APK; sonst werden seine `*.apk`-Eintraege nach [workDir] ausgepackt (`part0.apk`, ...,
     * Eintragsnamen werden nie als Dateinamen benutzt). Wirft [IOException], wenn es weder noch ist.
     */
    fun prepare(src: File, workDir: File, limit: Long = MAX_BYTES): Prepared {
        ZipFile(src).use { zip ->
            val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
            val isApk = entries.any { it.name == "AndroidManifest.xml" || Regex("classes\\d*\\.dex").matches(it.name) }
            if (isApk) return Prepared(listOf(src), bundle = false)
            val inner = entries.filter { it.name.lowercase().endsWith(".apk") }
            if (inner.isEmpty()) throw IOException("kein APK und kein Bundle")
            workDir.mkdirs()
            var total = 0L
            val out = ArrayList<Pair<String, File>>()
            for ((i, e) in inner.withIndex()) {
                val f = File(workDir, "part$i.apk")
                total += try {
                    copyLimited(zip.getInputStream(e), f, limit - total)
                } catch (_: TooBig) {
                    throw TooBig(limit) // die Obergrenze der ganzen Datei, nicht der Rest
                }
                out += e.name to f
            }
            return Prepared(orderForManifest(out), bundle = true)
        }
    }

    /** Basis-APK zuerst: Namen mit `config.`/`split` (Sprach-, Dichte-, ABI-Teile) kommen nach hinten. */
    fun orderForManifest(named: List<Pair<String, File>>): List<File> =
        named.sortedBy { (name, _) ->
            val n = name.substringAfterLast('/').lowercase()
            when {
                n == "base.apk" -> 0
                "config." in n || "split" in n -> 2
                else -> 1
            }
        }.map { it.second }
}
