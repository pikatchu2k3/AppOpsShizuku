package de.minipc.appopsshizuku.appops

/**
 * Erweiterte Tracker-Suche: findet Bausteine, die in KEINER Liste stehen. Dafuer gibt es keine Wahrheit - das
 * Ergebnis sind Hinweise ("auffaellig, sieh nach"), nie ein Urteil. Fremde Pakete im Code werden gegen die eigene
 * App, eine Liste harmloser Bibliotheken und die bekannten Tracker abgezogen. Was uebrig bleibt, kommt in Stufen:
 *  1. [Result.findings] auffaellig: ein starkes Signal - Tracker-Wort im Paketnamen, SDK-Schluessel in den Meta-Daten,
 *     der zum Paket passt, oder eine Tracker-Adresse, die zum Paket passt;
 *  2. [Result.components] fremde Hintergrund-Komponenten im Manifest (Service/Receiver/Provider);
 *  3. [Result.sdkKeys], [Result.hosts]: Schluessel und Tracker-Adressen, die zu keinem Paket passen;
 *  4. [Result.libraries] alle uebrigen fremden Bibliotheken als Bestandsliste zum Selbstansehen.
 * Reine JVM-Logik; die Eingaben liefern [DexHarvester] und das Manifest.
 */
object TrackerDiscovery {

    enum class ReasonKind { COMPONENTS, KEYWORD, KEY, HOST, NATIVE }

    /** [arg]: je nach [kind] eine Zahl oder ein Text. */
    class Reason(val kind: ReasonKind, val arg: String)

    /** [root] = Paket mit Punkten (`com.vendor.sdk`). */
    class Finding(val root: String, val score: Int, val reasons: List<Reason>)

    class Result(
        val findings: List<Finding>,
        /** Fremde Pakete mit Hintergrund-Komponenten, die nicht schon in [findings] stehen. */
        val components: List<String>,
        /** SDK-artige Meta-Daten-Schluessel, die zu keinem Paket passen und keinem bekannten Tracker gehoeren. */
        val sdkKeys: List<String>,
        /** Server mit Tracker-Woertern im Namen, die zu keinem Paket passen. */
        val hosts: List<String>,
        /** Alle uebrigen fremden Pakete (Wurzel mit Punkten, Zahl der Typnamen), die groessten zuerst. */
        val libraries: List<Pair<String, Int>>,
        /** Die meisten Klassennamen sind verkuerzt (R8): die Paket-Suche taugt dann wenig. */
        val obfuscated: Boolean
    ) {
        /** Gibt es etwas Auffaelliges (ohne die Bestandsliste)? */
        val isEmpty: Boolean get() = findings.isEmpty() && components.isEmpty() && sdkKeys.isEmpty() && hosts.isEmpty()
    }

    class Input(
        val ownPackage: String,
        /** Klassennamen (mit Punkten) von Service/Receiver/Provider sowie Firebase-Registraren - OHNE Activities. */
        val backgroundComponents: Set<String>,
        val metaKeys: Set<String>,
        val nativeLibs: Set<String>,
        val packages: Map<String, Int>,
        val hosts: Map<String, Int>
    )

    private const val MAX_FINDINGS = 25
    private const val MAX_COMPONENTS = 25
    private const val MAX_LIBRARIES = 80
    private const val MAX_HOSTS = 10
    private const val MAX_KEYS = 10

    /** Harmlose, weit verbreitete Bibliotheken und die Plattform. Pfade mit Slashes, Segmentgrenze. */
    private val BENIGN = listOf(
        "java/", "javax/", "kotlin/", "kotlinx/", "android/", "androidx/", "dalvik/", "libcore/", "sun/", "j$/",
        "com/android/", "org/jetbrains/", "org/intellij/", "org/checkerframework/", "org/apache/", "org/json/", "org/xml/",
        "org/xmlpull/", "org/w3c/", "org/slf4j/", "org/conscrypt/", "org/bouncycastle/", "org/openjsse/", "org/threeten/",
        "org/joda/", "org/greenrobot/", "org/reactivestreams/", "org/objectweb/", "org/ccil/", "org/yaml/", "org/jsoup/",
        "org/mozilla/javascript/", "org/antlr/", "antlr/",
        "com/google/android/material/", "com/google/android/gms/", "com/google/firebase/", "com/google/protobuf/",
        "com/google/gson/", "com/google/common/", "com/google/errorprone/", "com/google/auto/", "com/google/j2objc/",
        "com/google/crypto/", "com/google/mlkit/", "com/google/android/play/", "com/google/android/datatransport/",
        "com/google/android/exoplayer2/", "com/google/android/flexbox/", "com/google/zxing/", "com/google/i18n/",
        "com/facebook/react/", "com/facebook/hermes/", "com/facebook/imagepipeline/", "com/facebook/fresco/",
        "com/facebook/soloader/", "com/facebook/drawee/", "com/facebook/common/", "com/facebook/jni/", "com/facebook/yoga/",
        "com/facebook/proguard/", "com/facebook/infer/", "com/facebook/cache/", "com/facebook/datasource/",
        "com/squareup/", "okhttp3/", "okio/", "retrofit2/", "com/bumptech/glide/", "coil/", "coil3/", "com/airbnb/lottie/",
        "com/fasterxml/", "io/reactivex/", "rx/", "dagger/", "timber/", "com/jakewharton/", "com/caverock/androidsvg/",
        "com/github/", "io/github/", "com/journeyapps/", "net/sqlcipher/", "net/lingala/zip4j/", "com/ibm/icu/", "com/sun/",
        "io/grpc/", "io/netty/", "io/opencensus/", "io/perfmark/", "ch/qos/logback/", "com/mikepenz/", "com/afollestad/",
        "me/zhanghai/", "de/hdodenhof/", "com/itextpdf/", "app/cash/", "arrow/", "io/ktor/", "org/koin/", "io/insert-koin/"
    )

    /** Woerter im Paketsegment, die auf Tracking/Werbung hindeuten. */
    private val KEYWORDS = listOf("analytic", "track", "telemetr", "attribut", "advert", "adserv", "beacon", "metric", "crashreport")
    private val KEYWORD_EXACT = setOf("ads", "adsdk", "adtech", "stats", "telemetry")

    /** Labels eines Hostnamens (Teile zwischen den Punkten), die auf Tracking hindeuten. */
    private val HOST_LABELS = listOf("analytic", "track", "telemetr", "metric", "adserv", "attribution", "beacon", "pixel", "crash", "sentry", "stats", "events")
    private val HOST_IGNORED_FIRST = setOf("docs", "developer", "developers", "support", "help", "blog", "wiki", "schemas", "www")

    private val KEY_WORDS = listOf(
        "apikey", "api_key", "api-key", "appkey", "app_key", "appid", "app_id", "application_id", "clientid", "client_id",
        "client_token", "token", "secret", "dsn", "license", "site_id", "project_id", "account_id", "sdk_key", "sdkkey",
        "write_key", "writekey"
    )
    private val KEY_IGNORED_PREFIX = listOf(
        "android.", "androidx.", "com.android.", "com.google.android.", "com.google.firebase.", "com.google.mlkit.",
        "firebase_", "google_", "com.google.app.", "preloaded_fonts", "io.fabric."
    )

    /** Teile des eigenen Paketnamens, die nichts ueber den Besitzer sagen. */
    private val GENERIC_SEGMENTS = setOf("com", "org", "net", "app", "apps", "android", "io", "de", "co", "me", "www", "mobile", "client", "main", "free", "pro", "lite")

    private fun benign(path: String): Boolean = BENIGN.any { (path + "/").startsWith(it) }

    private fun rootOf(path: String): String = path.split('/').take(3).joinToString("/")

    /** Verkuerzte (verschleierte) Namen: mindestens zwei von drei Segmenten haben hoechstens zwei Zeichen. */
    private fun obfuscated(root: String): Boolean = root.split('/').count { it.length <= 2 } >= 2

    private fun vendorOf(root: String): String {
        val segs = root.split('/')
        return (if (segs[0].length <= 3 && segs.size > 1) segs[1] else segs[0]).lowercase()
    }

    private fun trackerHost(host: String): Boolean {
        val labels = host.split('.')
        if (labels.first() in HOST_IGNORED_FIRST) return false
        return labels.dropLast(1).any { l -> HOST_LABELS.any { l.startsWith(it) } }
    }

    private class Acc(val root: String) {
        var classes = 0
        var components = 0
    }

    fun analyze(input: Input, db: TrackerDatabase): Result {
        // Leerer Paketname (Manifest nicht lesbar): dann gibt es keine "eigene App", die abzuziehen waere.
        val ownPath = input.ownPackage.replace('.', '/')
        val ownSegs = if (ownPath.isEmpty()) emptyList() else ownPath.split('/')
        val ownTokens = ownSegs.map { it.lowercase() }.filter { it.length >= 2 && it !in GENERIC_SEGMENTS }
        val markerPaths = db.entries.flatMap { it.markers }.map { it.trim('/') }.filter { it.isNotEmpty() }.distinct()
        val markerHeads = markerPaths.filter { it.contains('/') }.map { it.split('/').take(2).joinToString("/").lowercase() }.toSet()

        fun own(root: String): Boolean {
            if (ownPath.isNotEmpty() && (root == ownPath || root.startsWith("$ownPath/") || ownPath.startsWith("$root/"))) return true
            val segs = root.split('/').map { it.lowercase() }
            // Kurze Teile ("k9", "tv") nur am Segmentanfang, sonst steckten sie in zu vielen fremden Namen
            return ownTokens.any { t -> segs.any { if (t.length >= 4) it.contains(t) else it.startsWith(t) } }
        }
        fun known(root: String) = markerPaths.any { m ->
            m == root || m.startsWith("$root/") || root.startsWith("$m/") || "/$root/".contains("/$m/")
        }

        val acc = LinkedHashMap<String, Acc>()
        var obfClasses = 0
        var allClasses = 0
        for ((pkg, n) in input.packages) {
            if (benign(pkg)) continue
            allClasses += n
            val root = rootOf(pkg)
            if (obfuscated(root)) {
                obfClasses += n
                continue
            }
            if (own(root)) continue
            acc.getOrPut(root) { Acc(root) }.classes += n
        }
        for (name in input.backgroundComponents) {
            val path = name.replace('.', '/')
            if (!path.contains('/')) continue
            val pkg = path.substringBeforeLast('/')
            if (benign(pkg)) continue
            val root = rootOf(pkg)
            if (obfuscated(root) || own(root)) continue
            acc.getOrPut(root) { Acc(root) }.components++
        }
        acc.values.removeAll { known(it.root) }

        val keyCandidates = input.metaKeys.filter { k ->
            val l = k.lowercase()
            KEY_IGNORED_PREFIX.none { l.startsWith(it) } &&
                (input.ownPackage.isEmpty() || !l.startsWith(input.ownPackage.lowercase() + ".")) &&
                KEY_WORDS.any { l.contains(it) } &&
                l.replace('.', '/').split('/').take(2).joinToString("/") !in markerHeads
        }
        val trackerHosts = input.hosts.keys.filter { trackerHost(it) }
        val usedKeys = mutableSetOf<String>()
        val usedHosts = mutableSetOf<String>()
        val findings = ArrayList<Finding>()
        val componentsOnly = ArrayList<String>()
        val libraries = ArrayList<Pair<String, Int>>()
        for (a in acc.values) {
            val vendor = vendorOf(a.root)
            val product = a.root.split('/').getOrNull(2)?.lowercase()
            val reasons = ArrayList<Reason>()
            var score = 0
            val word = a.root.split('/').firstNotNullOfOrNull { seg ->
                val l = seg.lowercase()
                KEYWORDS.firstOrNull { l.contains(it) } ?: l.takeIf { it in KEYWORD_EXACT }
            }
            if (word != null) {
                reasons += Reason(ReasonKind.KEYWORD, word); score += 3
            }
            if (vendor.length >= 4) {
                val keys = keyCandidates.filter { it.lowercase().contains(vendor) }
                if (keys.isNotEmpty()) {
                    usedKeys += keys
                    reasons += Reason(ReasonKind.KEY, keys.first()); score += 3
                }
                val hs = trackerHosts.filter { it.contains(vendor) }
                if (hs.isNotEmpty()) {
                    usedHosts += hs
                    reasons += Reason(ReasonKind.HOST, hs.first()); score += 3
                }
            }
            val strong = score > 0
            if (a.components > 0) {
                reasons += Reason(ReasonKind.COMPONENTS, a.components.toString()); score += 2
            }
            if (strong) {
                input.nativeLibs.firstOrNull { l ->
                    (vendor.length >= 4 && l.contains(vendor)) || (product != null && product.length >= 4 && l.contains(product))
                }?.let { reasons += Reason(ReasonKind.NATIVE, it); score += 1 }
                findings += Finding(a.root.replace('/', '.'), score, reasons)
            } else if (a.components > 0) {
                componentsOnly += a.root.replace('/', '.')
            }
            if (!strong && a.classes > 0) libraries += a.root.replace('/', '.') to a.classes
        }
        findings.sortWith(compareByDescending<Finding> { it.score }.thenBy { it.root })
        componentsOnly.sort()
        libraries.sortWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })

        val vendorToken = ownTokens.firstOrNull { it.length >= 4 }
        val hosts = trackerHosts.filter { it !in usedHosts && (vendorToken == null || !it.contains(vendorToken)) }
            .sortedByDescending { input.hosts[it] ?: 0 }.take(MAX_HOSTS)
        val keys = keyCandidates.filter { it !in usedKeys }.sorted().take(MAX_KEYS)
        return Result(
            findings.take(MAX_FINDINGS), componentsOnly.take(MAX_COMPONENTS), keys, hosts,
            libraries.take(MAX_LIBRARIES),
            obfuscated = allClasses >= 200 && obfClasses * 2 > allClasses
        )
    }
}
