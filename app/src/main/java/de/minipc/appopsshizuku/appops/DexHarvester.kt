package de.minipc.appopsshizuku.appops

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Sammelt aus den `classes*.dex` einer APK, was fuer die erweiterte Tracker-Suche gebraucht wird, ohne den Dex
 * zu parsen: die Pakete der Typnamen (`Lcom/foo/Bar;`), Server-Adressen (`https://host/...`) - und aus dem
 * Zip die Namen der nativen Bibliotheken. Die String-Tabelle eines Dex besteht aus NUL-terminierten Strings,
 * der Strom wird an den NUL-Bytes in Stuecke geschnitten. Reine JVM-Logik.
 */
object DexHarvester {

    /** Laengere Strings (Daten, Texte) werden uebersprungen: Typnamen und Hosts sind kurz. */
    const val MAX_TOKEN = 2048
    const val MAX_KEYS = 50_000

    class Result(
        /** Paketpfad mit Slashes (`com/foo/bar`) -> Zahl der Typnamen darin (ungefaehr: je Vorkommen). */
        val packages: Map<String, Int>,
        /** Kleingeschriebener Host -> Vorkommen. */
        val hosts: Map<String, Int>,
        /** Namen nativer Bibliotheken ohne `lib`/`.so`, klein geschrieben. */
        val nativeLibs: Set<String>,
        val bytesRead: Long,
        val truncated: Boolean,
        val failedFiles: List<String>
    )

    private val DEX_NAME = Regex("classes\\d*\\.dex")
    private val NATIVE = Regex("lib/[^/]+/lib(.+)\\.so")

    fun harvest(apks: List<File>, maxBytes: Long = TrackerCodeScan.DEFAULT_MAX_BYTES, log: (String) -> Unit = {}): Result {
        val packages = HashMap<String, Int>()
        val hosts = HashMap<String, Int>()
        val libs = HashSet<String>()
        val failed = ArrayList<String>()
        val budget = TrackerCodeScan.BudgetCounter(maxBytes)
        var truncated = false
        for (apk in apks) {
            if (budget.remaining <= 0) {
                truncated = true
                break
            }
            try {
                ZipFile(apk).use { zip ->
                    for (e in zip.entries()) {
                        if (e.isDirectory) continue
                        NATIVE.matchEntire(e.name)?.let { libs += it.groupValues[1].lowercase() }
                        if (!DEX_NAME.matches(e.name.substringAfterLast('/'))) continue
                        if (budget.remaining <= 0) {
                            truncated = true
                            break
                        }
                        zip.getInputStream(e).use { harvestStream(budget.wrap(it), packages, hosts) }
                    }
                }
            } catch (e: IOException) {
                log("${apk.name}: nicht lesbar (${e.javaClass.simpleName}: ${e.message})")
                failed += apk.name
            } catch (e: SecurityException) {
                log("${apk.name}: kein Zugriff (${e.message})")
                failed += apk.name
            }
        }
        if (budget.hit) truncated = true
        return Result(packages, hosts, libs, budget.used, truncated, failed)
    }

    /** Ein Dex-Strom. [packages] und [hosts] werden ergaenzt (bei [MAX_KEYS] Eintraegen kommen keine neuen dazu). */
    fun harvestStream(
        input: InputStream,
        packages: MutableMap<String, Int>,
        hosts: MutableMap<String, Int>,
        chunkSize: Int = 64 * 1024
    ) {
        require(chunkSize > 0)
        val buf = ByteArray(chunkSize)
        val tok = ByteArray(MAX_TOKEN)
        var tl = 0
        var overflow = false
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            for (i in 0 until n) {
                val b = buf[i]
                if (b == 0.toByte()) {
                    if (!overflow && tl >= 8) processToken(tok, tl, packages, hosts)
                    tl = 0
                    overflow = false
                } else if (!overflow) {
                    if (tl == tok.size) overflow = true else tok[tl++] = b
                }
            }
        }
        if (!overflow && tl >= 8) processToken(tok, tl, packages, hosts)
    }

    private fun isPathByte(b: Byte): Boolean {
        val c = b.toInt().toChar()
        return c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '$' || c == '/'
    }

    private fun isHostByte(b: Byte): Boolean {
        val c = b.toInt().toChar()
        return c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '.'
    }

    private fun startsWithAt(t: ByteArray, at: Int, len: Int, s: String): Boolean {
        if (at + s.length > len) return false
        for (k in s.indices) if (t[at + k].toInt().toChar() != s[k]) return false
        return true
    }

    private fun <K> MutableMap<K, Int>.bump(key: K) {
        val old = this[key]
        if (old != null) this[key] = old + 1 else if (size < MAX_KEYS) this[key] = 1
    }

    private fun processToken(t: ByteArray, len: Int, packages: MutableMap<String, Int>, hosts: MutableMap<String, Int>) {
        var i = 0
        while (i < len) {
            val c = t[i].toInt().toChar()
            if (c == 'L') {
                val end = descriptorEnd(t, i, len)
                if (end > 0) {
                    var path = String(t, i + 1, end - i - 1, Charsets.ISO_8859_1)
                    // Das Laengenbyte vor dem String kann selbst ein 'L' sein: "LLcom/foo/Bar;"
                    if (path.length > 1 && path[0] == 'L' && path[1].isLowerCase()) path = path.substring(1)
                    val pkg = path.substringBeforeLast('/')
                    if (pkg.isNotEmpty() && pkg != path) packages.bump(pkg)
                    i = end
                    continue
                }
                // Scheitert die Folge am Ende (kein ';', zu wenige '/'), scheitert jedes 'L' darin genauso:
                // weiter hinter der Folge statt quadratisch Zeichen fuer Zeichen.
                if (end < -1) {
                    i = -end
                    continue
                }
            } else if (c == 'h' && (startsWithAt(t, i, len, "https://") || startsWithAt(t, i, len, "http://"))) {
                var j = i + (if (t[i + 4].toInt().toChar() == 's') 8 else 7)
                val start = j
                while (j < len && isHostByte(t[j])) j++
                val host = String(t, start, j - start, Charsets.ISO_8859_1).lowercase().trim('.', '-')
                if (host.length in 4..100 && host.contains('.') && host.last().isLetter()) hosts.bump(host)
                i = j
                continue
            }
            i++
        }
    }

    /**
     * Ende (Index des Abschlusszeichens) eines Typnamens ab [at] (`L...;`), mindestens zwei Slashes. Sonst -1, oder
     * `-j` (j > 1), wenn die ganze Pfad-Folge bis j gelesen wurde und kein Typname darin beginnen kann.
     */
    private fun descriptorEnd(t: ByteArray, at: Int, len: Int): Int {
        if (at + 1 >= len || t[at + 1] == '/'.code.toByte()) return -1
        var j = at + 1
        var slashes = 0
        while (j < len && isPathByte(t[j])) {
            if (t[j] == '/'.code.toByte()) slashes++
            j++
        }
        if (j >= len) return -j
        val term = t[j].toInt().toChar()
        if (slashes < 2 || (term != ';' && term != '<') || t[j - 1] == '/'.code.toByte()) return -j
        return j
    }
}
