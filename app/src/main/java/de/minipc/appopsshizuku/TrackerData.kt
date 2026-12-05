package de.minipc.appopsshizuku

import android.content.Context
import android.util.Log
import de.minipc.appopsshizuku.appops.TrackerDatabase

/**
 * Laedt die Tracker-Datenbank einmal pro Prozess aus den Assets. Ist das Asset nicht lesbar, bleibt der
 * eigene Katalog uebrig (die Anzeige wird kleiner, nichts bricht).
 */
object TrackerData {
    const val ASSET = "trackers/exodus_trackers.json"

    @Volatile private var cached: TrackerDatabase? = null

    /** Nicht im Haupt-Thread (liest ~45 KiB und baut den Suchautomaten beim ersten Scan). */
    fun get(context: Context): TrackerDatabase = cached ?: synchronized(this) {
        cached ?: load(context).also { cached = it }
    }

    private fun load(context: Context): TrackerDatabase = try {
        val json = context.assets.open(ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
        TrackerDatabase.parse(json)
    } catch (e: Exception) { // IOException, JSONException
        Log.w("TrackerData", "Exodus-Liste nicht ladbar, nur eigener Katalog: ${e.message}")
        TrackerDatabase.curatedOnly()
    }
}
