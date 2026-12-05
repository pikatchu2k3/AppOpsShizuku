package de.minipc.appopsshizuku.appops

/** Ein gefundener Tracker mit dem Nachweis: Manifest-Komponente, Code (Dex) oder beides. */
class TrackerHit(val entry: TrackerEntry, val inManifest: Boolean, val inCode: Boolean)

/** Reine Aufbereitung der Scan-Ergebnisse fuer die Anzeige - Netz-Reiter und APK-Pruefung teilen sie. */
object TrackerReport {

    /** Reihenfolge der Abschnitte: erst, was die App am staerksten mit Fremden verbindet. */
    val KIND_ORDER = listOf(
        TrackerKind.ADS, TrackerKind.ANALYTICS, TrackerKind.ATTRIBUTION, TrackerKind.PROFILING,
        TrackerKind.LOCATION, TrackerKind.IDENTIFICATION, TrackerKind.CRASH, TrackerKind.OTHER
    )

    /**
     * Nur die Treffer, nach [KIND_ORDER], darin nach Name. [manifest] und [code] sind Namen aus
     * [TrackerDatabase.entries]; unbekannte Namen werden ignoriert.
     */
    fun hits(db: TrackerDatabase, manifest: Set<String>, code: Set<String>): List<TrackerHit> =
        db.entries.filter { it.name in manifest || it.name in code }
            .map { TrackerHit(it, it.name in manifest, it.name in code) }
            .sortedWith(compareBy({ KIND_ORDER.indexOf(it.entry.kind) }, { it.entry.name.lowercase() }))

    fun grouped(hits: List<TrackerHit>): List<Pair<TrackerKind, List<TrackerHit>>> =
        KIND_ORDER.mapNotNull { kind -> hits.filter { it.entry.kind == kind }.takeIf { it.isNotEmpty() }?.let { kind to it } }
}
