package de.minipc.appopsshizuku.appops

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Zweite Tracker-Erkennung: Marker-Strings (Klassenpfade) in den `classes*.dex` der Ziel-APK.
 * Eine normale App darf fremde `base.apk` lesen (am Redmi/Android 14 gemessen) - kein Shizuku noetig.
 * Kein Dex-Parsing: die Klassennamen stehen als Klartext in der String-Tabelle, ein Byte-Vergleich
 * auf dem entpackten Dex-Strom genuegt. Reine JVM-Logik, ohne Android-Abhaengigkeit.
 */
object TrackerCodeScan {

    const val DEFAULT_MAX_BYTES = 800L * 1024 * 1024

    /**
     * [found] = IDs der gefundenen Sonden. [complete] = false, wenn etwas nicht durchsucht wurde
     * (Datei nicht lesbar, Obergrenze erreicht, keine Datei) - dann ist "nicht gefunden" schwaecher.
     */
    class Result(
        val found: Set<String>,
        val bytesRead: Long,
        val truncated: Boolean,
        val failedFiles: List<String>,
        val filesScanned: Int
    ) {
        val complete: Boolean get() = !truncated && failedFiles.isEmpty() && filesScanned > 0
    }

    private val DEX_NAME = Regex("classes\\d*\\.dex")

    private fun isDex(entryName: String) = DEX_NAME.matches(entryName.substringAfterLast('/'))

    fun scan(apks: List<File>, probes: List<TrackerProbe>): Set<String> =
        scanWithInfo(apks, probes).found

    /** Je Datei ein `ZipFile`, je `classes*.dex` ein Durchlauf; Fehler pro Datei werden nur protokolliert. */
    fun scanWithInfo(
        apks: List<File>,
        probes: List<TrackerProbe>,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        log: (String) -> Unit = {}
    ): Result = scanWithInfo(apks, MarkerMatcher(probes), maxBytes, log)

    /** Wie oben, mit fertig gebautem [matcher] (der Aufbau lohnt sich zu teilen, wenn viele Apps folgen). */
    fun scanWithInfo(
        apks: List<File>,
        matcher: MarkerMatcher,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        log: (String) -> Unit = {}
    ): Result {
        val total = matcher.ids.size
        val found = mutableSetOf<String>()
        val failed = mutableListOf<String>()
        var scanned = 0
        var truncated = false
        val budget = BudgetCounter(maxBytes)
        for (apk in apks) {
            if (found.size >= total) break
            if (budget.remaining <= 0) {
                truncated = true
                break
            }
            try {
                ZipFile(apk).use { zip ->
                    val dexes = zip.entries().asSequence().filter { !it.isDirectory && isDex(it.name) }
                    for (entry in dexes) {
                        if (found.size >= total) break
                        if (budget.remaining <= 0) {
                            truncated = true
                            break
                        }
                        zip.getInputStream(entry).use { matcher.scan(budget.wrap(it), found) }
                    }
                }
                scanned++
            } catch (e: IOException) { // ZipException, FileNotFoundException, EOFException, ...
                log("${apk.name}: nicht lesbar (${e.javaClass.simpleName}: ${e.message})")
                failed += apk.name
            } catch (e: SecurityException) {
                log("${apk.name}: kein Zugriff (${e.message})")
                failed += apk.name
            }
        }
        if (budget.hit) truncated = true
        if (truncated) log("Obergrenze von ${maxBytes / (1024 * 1024)} MB erreicht - Rest nicht durchsucht")
        return Result(found, budget.used, truncated, failed, scanned)
    }

    /** Zaehlt gelesene (entpackte) Bytes ueber alle Dateien und kappt bei [limit] mit EOF. */
    internal class BudgetCounter(private val limit: Long) {
        var used = 0L
            private set
        var hit = false
            private set
        val remaining get() = limit - used

        fun wrap(inner: InputStream) = object : InputStream() {
            override fun read(): Int {
                val b = ByteArray(1)
                return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining <= 0) {
                    hit = true
                    return -1
                }
                val n = inner.read(b, off, minOf(len.toLong(), remaining).toInt())
                if (n > 0) used += n
                return n
            }
        }
    }

    /**
     * Steht [marker] im Strom? Reiner Byte-Vergleich (ISO-8859-1), Namensgrenze siehe [findProbes].
     */
    fun containsMarker(input: InputStream, marker: String, chunkSize: Int = 64 * 1024): Boolean =
        findProbes(input, listOf(TrackerProbe(marker, listOf(marker))), chunkSize).isNotEmpty()

    /**
     * Ein Durchlauf fuer alle [probes] (die Dex-Datei wird nur einmal entpackt), Rueckgabe: IDs der
     * getroffenen Sonden. Trefferregeln (Namensgrenzen) und Aufbau: siehe [MarkerMatcher].
     */
    fun findProbes(input: InputStream, probes: List<TrackerProbe>, chunkSize: Int = MarkerMatcher.DEFAULT_CHUNK): Set<String> =
        MarkerMatcher(probes).find(input, chunkSize)
}
