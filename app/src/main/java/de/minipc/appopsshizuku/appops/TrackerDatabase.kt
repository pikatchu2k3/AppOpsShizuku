package de.minipc.appopsshizuku.appops

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream

/** Art eines Trackers fuer die Anzeige (Exodus-Kategorien + die Gruppen des eigenen Katalogs). */
enum class TrackerKind { ADS, ANALYTICS, ATTRIBUTION, CRASH, LOCATION, PROFILING, IDENTIFICATION, OTHER }

/**
 * Ein bekannter Tracker. [markers] = Klassenpfade mit Slashes (siehe [MarkerMatcher]); [curated] = der
 * Eintrag aus dem eigenen [TrackerCatalog], falls es einen gibt (dann gelten dessen Manifest-Klassen auch).
 */
class TrackerEntry(
    val name: String,
    val kind: TrackerKind,
    val markers: List<String>,
    val categories: List<String>,
    val website: String?,
    val curated: TrackerSdk?
)

/**
 * Die Tracker-Datenbank der App: eigener [TrackerCatalog] (kuratiert, Namen und Manifest-Klassen) plus die
 * Exodus-Privacy-Liste (`assets/trackers/exodus_trackers.json`, erzeugt von `scripts/sync-exodus.py`).
 * Exodus-Eintraege, die dasselbe SDK wie ein kuratierter Eintrag beschreiben ([ALIASES]), werden in diesen
 * eingeschmolzen: ein Name, die Marker beider Quellen. Reine JVM-Logik; das Laden der Asset-Datei steht in
 * [de.minipc.appopsshizuku.TrackerData].
 *
 * Wichtig: [TrackerCatalog] selbst bleibt unveraendert - der Stealth-Patcher entscheidet dort, was er im
 * Manifest abschaltet. Diese Datenbank ist nur zum ANSEHEN.
 */
class TrackerDatabase private constructor(
    val entries: List<TrackerEntry>,
    val exodusCount: Int,
    val exodusCommit: String?,
    val exodusFetched: String?
) {
    val probes: List<TrackerProbe> = entries.map { TrackerProbe(it.name, it.markers) }

    /** Einmal gebaut, fuer jeden Scan wiederverwendbar (Automat ist nach dem Bau unveraenderlich). */
    val matcher: MarkerMatcher by lazy { MarkerMatcher(probes) }

    private val byName = entries.associateBy { it.name }

    fun entry(name: String): TrackerEntry? = byName[name]

    val size: Int get() = entries.size

    /**
     * Namen der Eintraege, die zu [componentClassNames] (Klassennamen aus dem Manifest, mit Punkten)
     * passen: gleiche Regeln wie im Code-Scan, plus die exakten Klassen und Muster des kuratierten Katalogs.
     */
    fun matchComponents(componentClassNames: Collection<String>): Set<String> {
        if (componentClassNames.isEmpty()) return emptySet()
        val hits = mutableSetOf<String>()
        val text = componentClassNames.joinToString("\n") { it.replace('.', '/') }
        matcher.scan(ByteArrayInputStream(text.toByteArray(Charsets.ISO_8859_1)), hits)
        val names = componentClassNames.toSet()
        for (e in entries) {
            val sdk = e.curated ?: continue
            if (sdk.classes.any { it in names } || sdk.patterns.any { p -> names.any { it.contains(p) } }) hits += e.name
        }
        return hits
    }

    companion object {
        /** Eigener Name -> Namen im Exodus-Datensatz, die dasselbe SDK meinen. Ein Test prueft sie am echten Asset. */
        val ALIASES: Map<String, List<String>> = mapOf(
            "Firebase Analytics" to listOf("Google Firebase Analytics"),
            "Firebase Crashlytics" to listOf("Google CrashLytics"),
            "Sentry" to listOf("Sentry"),
            "Mixpanel" to listOf("MixPanel"),
            "Braze" to listOf("Braze (formerly Appboy)"),
            "Facebook SDK (App-Events)" to listOf("Facebook Analytics"),
            "Segment" to listOf("Segment"),
            "Amplitude" to listOf("Amplitude"),
            "Google Analytics (alt)" to listOf("Google Analytics"),
            "Google Werbung (AdMob)" to listOf("Google AdMob"),
            "Facebook Audience Network" to listOf("Facebook Ads", "Facebook Audience"),
            "AppsFlyer" to listOf("AppsFlyer"),
            "Adjust" to listOf("Adjust"),
            "Kochava" to listOf("Kochava")
        )

        /** Nur der eigene Katalog (Rueckfall, falls das Asset fehlt oder kaputt ist). */
        fun curatedOnly(curated: List<TrackerSdk> = TrackerCatalog.sdks): TrackerDatabase =
            build(curated, emptyList(), 0, null, null)

        /** Wirft [JSONException], wenn [json] nicht das erwartete Format hat. */
        fun parse(json: String, curated: List<TrackerSdk> = TrackerCatalog.sdks): TrackerDatabase {
            val root = JSONObject(json)
            val arr = root.getJSONArray("trackers")
            val exodus = ArrayList<TrackerEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val name = o.getString("n").trim()
                val markers = o.getJSONArray("s").strings().mapNotNull { markerFor(it) }.distinct()
                if (name.isEmpty() || markers.isEmpty()) continue
                val cats = o.optJSONArray("c")?.strings().orEmpty()
                val site = o.optString("w").takeIf { it.startsWith("https://") || it.startsWith("http://") }
                exodus += TrackerEntry(name, kindOf(cats), markers, cats, site, null)
            }
            return build(
                curated, exodus, exodus.size,
                root.optString("commit").takeIf { it.isNotEmpty() },
                root.optString("fetched").takeIf { it.isNotEmpty() }
            )
        }

        private fun build(
            curated: List<TrackerSdk>,
            exodus: List<TrackerEntry>,
            exodusCount: Int,
            commit: String?,
            fetched: String?
        ): TrackerDatabase {
            val exodusByName = exodus.associateBy { it.name }
            val absorbed = mutableSetOf<String>()
            val out = ArrayList<TrackerEntry>(curated.size + exodus.size)
            for (sdk in curated) {
                val merged = ALIASES[sdk.name].orEmpty().mapNotNull { exodusByName[it] }
                absorbed += merged.map { it.name }
                out += TrackerEntry(
                    name = sdk.name,
                    kind = when (sdk.group) {
                        TrackerGroup.ANALYTICS -> TrackerKind.ANALYTICS
                        TrackerGroup.ADS -> TrackerKind.ADS
                        TrackerGroup.ATTRIBUTION -> TrackerKind.ATTRIBUTION
                    },
                    markers = (sdk.markers + merged.flatMap { it.markers }).distinct(),
                    categories = merged.flatMap { it.categories }.distinct(),
                    website = merged.firstNotNullOfOrNull { it.website },
                    curated = sdk
                )
            }
            val taken = curated.mapTo(mutableSetOf()) { it.name }
            for (e in exodus) {
                if (e.name in absorbed) continue
                // Gleicher Name wie ein eigener Eintrag: Anzeigenamen muessen eindeutig bleiben.
                out += if (e.name in taken) TrackerEntry(
                    "${e.name} (Exodus)", e.kind, e.markers, e.categories, e.website, null
                ) else e
            }
            return TrackerDatabase(out, exodusCount, commit, fetched)
        }

        /**
         * Exodus-Praefix (`com.foo.bar.`) -> Marker im Dex (`com/foo/bar/`). Ein fuehrender Punkt
         * (`.tealium.`) heisst bei Exodus "irgendwo im Namen" und wird so zu `/tealium/`. Null, wenn der
         * Praefix zu kurz ist (unter 6 Zeichen traefe er zu viel) oder Zeichen enthaelt, die in
         * Klassennamen nicht vorkommen.
         */
        fun markerFor(prefix: String): String? {
            val p = prefix.trim().replace('.', '/')
            if (p.length < 6) return null
            if (!p.all { it.isLetterOrDigit() && it.code < 128 || it == '/' || it == '_' || it == '$' }) return null
            return p
        }

        /** Exodus-Kategorien -> Anzeige-Art; bei mehreren gewinnt die "schaerfere" (Werbung vor Statistik usw.). */
        fun kindOf(categories: List<String>): TrackerKind = when {
            "Advertisement" in categories -> TrackerKind.ADS
            "Analytics" in categories -> TrackerKind.ANALYTICS
            "Profiling" in categories -> TrackerKind.PROFILING
            "Location" in categories -> TrackerKind.LOCATION
            "Identification" in categories -> TrackerKind.IDENTIFICATION
            "Crash reporting" in categories -> TrackerKind.CRASH
            else -> TrackerKind.OTHER
        }

        private fun JSONArray.strings(): List<String> = (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotEmpty() } }
    }
}
