package de.minipc.appopsshizuku.appops

import java.io.InputStream

/**
 * Sucht viele Marker (Klassenpfade wie `com/segment/analytics`) in EINEM Durchlauf durch einen
 * Byte-Strom: Aho-Corasick-Automat ueber ISO-8859-1-Bytes, damit der Aufwand nicht mit der Zahl der
 * Marker waechst (Katalog + Exodus-Liste = rund 600 Tracker). Reine JVM-Logik.
 *
 * Trefferregeln (gelten fuer jeden Marker):
 *  - Vorne: das Byte davor darf kein Namensbyte sein (Buchstabe, Ziffer, `_`) - ausser `L`, dem
 *    Anfang eines Dex-Typnamens (`Lcom/foo/Bar;`). So trifft `io/sentry/` nicht `radio/sentry/`,
 *    aber umbenannte Kopien (`.../shaded/io/sentry/...`, davor steht `/`) bleiben Treffer.
 *    Stromanfang zaehlt als Grenze. Marker, die selbst mit einem Nicht-Namenszeichen beginnen
 *    (`/tealium/`, Exodus-Muster mit fuehrendem Punkt), pruefen davor nichts.
 *  - Hinten: ein Marker, der nicht auf `/` endet, zaehlt nur, wenn danach KEIN Namensbyte folgt
 *    (`com/segment/analytics` trifft `.../analytics/X;`, nicht `.../analyticsx`). Stromende zaehlt
 *    als Grenze.
 *
 * Der Automat haelt seinen Zustand ueber Lese-Bloecke hinweg: keine Block-Grenzen-Probleme.
 * Gleiche [TrackerProbe.id] mit mehreren Eintraegen werden zusammengefasst; Sonden ohne
 * brauchbaren (nicht leeren) Marker kommen nie als Treffer vor.
 */
class MarkerMatcher(probes: List<TrackerProbe>) {

    /** IDs der Sonden mit mindestens einem Marker - nur diese koennen gefunden werden. */
    val ids: List<String>

    private val patternProbe: IntArray
    private val patternLen: IntArray
    private val patternNeedsEnd: BooleanArray
    private val patternNeedsStart: BooleanArray

    private val cls = IntArray(256)
    private val classCount: Int
    private val next: IntArray
    private val out: Array<IntArray?>
    private val maxOut: Int
    private val ringMask: Int

    init {
        val idList = ArrayList<String>()
        val idIndex = HashMap<String, Int>()
        val pProbe = ArrayList<Int>()
        val pBytes = ArrayList<ByteArray>()
        val pEnd = ArrayList<Boolean>()
        for (p in probes) {
            val usable = p.markers.filter { it.isNotEmpty() }
            if (usable.isEmpty()) continue
            val idx = idIndex.getOrPut(p.id) { idList.add(p.id); idList.size - 1 }
            for (m in usable) {
                pProbe += idx
                pBytes += m.toByteArray(Charsets.ISO_8859_1)
                pEnd += !m.endsWith("/")
            }
        }
        ids = idList
        patternProbe = pProbe.toIntArray()
        patternLen = IntArray(pBytes.size) { pBytes[it].size }
        patternNeedsEnd = BooleanArray(pEnd.size) { pEnd[it] }
        patternNeedsStart = BooleanArray(pBytes.size) { isNameByte(pBytes[it][0]) }

        // Alphabet verdichten: Klasse 0 = "kommt in keinem Marker vor", sonst eine Klasse je benutztem Byte.
        var k = 1
        for (b in pBytes) for (x in b) {
            val c = x.toInt() and 0xFF
            if (cls[c] == 0) cls[c] = k++
        }
        classCount = k

        var nodeCap = 1
        for (b in pBytes) nodeCap += b.size
        val goto = IntArray(nodeCap * classCount) { -1 }
        var nodes = 1
        val own = arrayOfNulls<MutableList<Int>>(nodeCap)
        for ((pi, b) in pBytes.withIndex()) {
            var s = 0
            for (x in b) {
                val slot = s * classCount + cls[x.toInt() and 0xFF]
                if (goto[slot] < 0) goto[slot] = nodes++
                s = goto[slot]
            }
            (own[s] ?: ArrayList<Int>().also { own[s] = it }).add(pi)
        }
        val fail = IntArray(nodes)
        val outs = arrayOfNulls<IntArray>(nodes)
        val queue = IntArray(nodes)
        var head = 0
        var tail = 0
        for (c in 0 until classCount) {
            val t = goto[c]
            if (t < 0) goto[c] = 0 else queue[tail++] = t // Tiefe 1: fail = Wurzel (0)
        }
        for (s in queue.take(tail)) outs[s] = own[s]?.toIntArray()
        while (head < tail) {
            val s = queue[head++]
            for (c in 0 until classCount) {
                val t = goto[s * classCount + c]
                val viaFail = goto[fail[s] * classCount + c]
                if (t < 0) {
                    goto[s * classCount + c] = viaFail
                } else {
                    fail[t] = viaFail
                    queue[tail++] = t
                    val a = own[t]
                    val b = outs[viaFail]
                    outs[t] = when {
                        a == null -> b
                        b == null -> a.toIntArray()
                        else -> a.toIntArray() + b
                    }
                }
            }
        }
        next = goto.copyOf(nodes * classCount)
        out = outs
        maxOut = outs.maxOfOrNull { it?.size ?: 0 } ?: 0
        val longest = patternLen.maxOrNull() ?: 0
        var ring = 1
        while (ring < longest + 2) ring = ring shl 1
        ringMask = ring - 1
    }

    /**
     * Liest [input] bis zum Ende (oder bis alle [ids] in [found] stehen) und ergaenzt [found] um die
     * Treffer. Was schon in [found] steht, wird nicht noch einmal gesucht.
     */
    fun scan(input: InputStream, found: MutableSet<String>, chunkSize: Int = DEFAULT_CHUNK) {
        require(chunkSize > 0)
        if (ids.isEmpty()) return
        val done = BooleanArray(ids.size) { ids[it] in found }
        var open = done.count { !it }
        if (open == 0) return
        val buf = ByteArray(chunkSize)
        val ring = ByteArray(ringMask + 1)
        var pos = 0
        var state = 0
        val pending = IntArray(maxOut) // Treffer, die noch auf ihr Folgebyte warten
        var pendingN = 0

        fun mark(pattern: Int) {
            val probe = patternProbe[pattern]
            if (!done[probe]) {
                done[probe] = true
                found += ids[probe]
                open--
            }
        }

        while (open > 0) {
            val n = input.read(buf, 0, buf.size)
            if (n < 0) break
            for (i in 0 until n) {
                val b = buf[i]
                if (pendingN > 0) {
                    if (!isNameByte(b)) for (j in 0 until pendingN) mark(pending[j])
                    pendingN = 0
                    if (open == 0) return
                }
                ring[pos and ringMask] = b
                val s = next[state * classCount + cls[b.toInt() and 0xFF]]
                state = s
                pos++
                val hit = out[s] ?: continue
                for (p in hit) {
                    if (done[patternProbe[p]]) continue
                    // Byte vor dem Marker: pos-1 ist das letzte Markerbyte, der Start liegt bei pos-len.
                    val before = ring[(pos - patternLen[p] - 1) and ringMask]
                    if (patternNeedsStart[p] && isNameByte(before) && before != 'L'.code.toByte()) continue
                    if (patternNeedsEnd[p]) pending[pendingN++] = p else mark(p)
                }
                if (open == 0) return
            }
        }
        // Stromende ist eine gueltige Namensgrenze
        for (j in 0 until pendingN) mark(pending[j])
    }

    /** Wie [scan], mit frischer Ergebnismenge. */
    fun find(input: InputStream, chunkSize: Int = DEFAULT_CHUNK): Set<String> =
        mutableSetOf<String>().also { scan(input, it, chunkSize) }

    companion object {
        const val DEFAULT_CHUNK = 64 * 1024

        fun isNameByte(b: Byte): Boolean {
            val c = b.toInt().toChar()
            return c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'
        }
    }
}
