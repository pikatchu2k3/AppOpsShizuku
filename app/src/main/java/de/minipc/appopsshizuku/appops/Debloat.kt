package de.minipc.appopsshizuku.appops

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Debloat-Liste: Stufen, Herkunft und Auswahl-Logik. Die Daten stammen von UAD-ng (GPL-3.0) und liegen als
 * Asset in der APK ([DebloatList.ASSET]); aktualisiert wird sie nur beim Entwickeln mit
 * `scripts/sync-uad.py`, denn die App hat keine Internet-Berechtigung.
 *
 * Alles hier ist reine JVM-Logik (testbar). Die Shell-Aufrufe macht der [de.minipc.appopsshizuku.DebloatManager].
 */

/**
 * Wie riskant das Entfernen ist (UAD-ng-Wiki). Die Reihenfolge ist die Anzeige-Reihenfolge, von harmlos
 * nach riskant.
 */
enum class DebloatLevel {
    /** "Sicher zu entfernen". */
    RECOMMENDED,
    /** "Bricht obskure oder kleinere Funktionen". */
    ADVANCED,
    /** "Bricht weit verbreitete oder wichtige Funktionen". */
    EXPERT,
    /** "Kann Systemteile zerstoeren". */
    UNSAFE;

    companion object {
        /** Unbekannt oder fehlend = [UNSAFE]: im Zweifel nie vorauswaehlen und immer extra bestaetigen. */
        fun parse(s: String?): DebloatLevel = when (s) {
            "Recommended" -> RECOMMENDED
            "Advanced" -> ADVANCED
            "Expert" -> EXPERT
            else -> UNSAFE
        }
    }
}

/** Woher das Paket kommt (Feld `list` bei UAD-ng). */
enum class DebloatOrigin {
    AOSP, OEM, CARRIER, GOOGLE, MISC, PENDING, UNKNOWN;

    companion object {
        fun parse(s: String?): DebloatOrigin = when (s) {
            "Aosp" -> AOSP
            "Oem" -> OEM
            "Carrier" -> CARRIER
            "Google" -> GOOGLE
            "Misc" -> MISC
            "Pending" -> PENDING
            else -> UNKNOWN
        }
    }
}

data class DebloatEntry(
    val pkg: String,
    val origin: DebloatOrigin,
    val level: DebloatLevel,
    /** Englischer Freitext von UAD-ng; enthaelt teils Hinweise auf Tracker (Exodus-Bericht). */
    val description: String,
    /** Pakete, die dieses hier laut Liste brauchen. */
    val neededBy: List<String>,
    /** Pakete, die dieses hier selbst braucht. */
    val dependencies: List<String>
)

class DebloatList(
    val entries: Map<String, DebloatEntry>,
    val source: String,
    val commit: String,
    val fetched: String
) {
    private val reverseDependencies: Map<String, List<String>> by lazy {
        val out = HashMap<String, MutableList<String>>()
        for (e in entries.values) for (d in e.dependencies) out.getOrPut(d) { mutableListOf() }.add(e.pkg)
        out
    }

    /**
     * Pakete, die laut Liste auf [pkg] angewiesen sind: `neededBy` von [pkg] plus alle, die [pkg] in ihren
     * `dependencies` fuehren. Die Liste pflegt beide Richtungen nicht durchgehend, daher beides.
     */
    fun dependentsOf(pkg: String): Set<String> =
        entries[pkg]?.neededBy.orEmpty().toSet() + reverseDependencies[pkg].orEmpty()

    /** Kurzer Stand fuer die Anzeige, z. B. "UAD-ng 61fda8b (2026-12-05)". */
    val versionLabel: String get() = "$source ${commit.take(7)} ($fetched)"

    companion object {
        const val ASSET = "debloat/uad_lists.json"

        @Volatile private var cached: DebloatList? = null

        /** Aus dem Asset laden (einmal pro Prozess; ~1 MB, daher nicht im Haupt-Thread aufrufen). */
        fun load(context: Context): DebloatList = cached ?: synchronized(this) {
            cached ?: context.applicationContext.assets.open(ASSET).bufferedReader(Charsets.UTF_8)
                .use { parse(it.readText()) }.also { cached = it }
        }

        /**
         * Liest das kompakte Asset-Format von `scripts/sync-uad.py`. Unbekannte Stufen werden zu
         * [DebloatLevel.UNSAFE], kaputte Eintraege uebersprungen; ohne "packages" wird geworfen.
         */
        fun parse(json: String): DebloatList {
            val root = JSONObject(json)
            val pkgs = root.optJSONObject("packages") ?: throw IllegalArgumentException("packages fehlt")
            fun strings(a: JSONArray?): List<String> =
                a?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotEmpty() } } }
                    ?: emptyList()
            val out = LinkedHashMap<String, DebloatEntry>(pkgs.length() * 2)
            for (pkg in pkgs.keys()) {
                if (pkg.isEmpty() || pkg.length > 255) continue
                val e = pkgs.optJSONObject(pkg) ?: continue
                out[pkg] = DebloatEntry(
                    pkg = pkg,
                    origin = DebloatOrigin.parse(e.optString("l")),
                    level = DebloatLevel.parse(e.optString("r")),
                    description = e.optString("d"),
                    neededBy = strings(e.optJSONArray("n")),
                    dependencies = strings(e.optJSONArray("p"))
                )
            }
            return DebloatList(
                out,
                source = root.optString("source", "UAD-ng"),
                commit = root.optString("commit"),
                fetched = root.optString("fetched")
            )
        }
    }
}

/** Eine auf dem Geraet vorhandene App, wie sie die Oberflaeche aus dem PackageManager liest. */
data class InstalledApp(val pkg: String, val label: String, val system: Boolean, val enabled: Boolean)

/** Ein Treffer: Listeneintrag plus der Name, unter dem die App auf dem Geraet erscheint. */
data class DebloatCandidate(val entry: DebloatEntry, val label: String) {
    val pkg: String get() = entry.pkg
    val level: DebloatLevel get() = entry.level
}

object Debloat {

    /**
     * Welche Apps dieses Geraets die Liste kennt UND wir anbieten duerfen:
     *  - nur System-Apps (die Liste handelt von vorinstallierter Software; eine selbst installierte App mit
     *    gleichem Paketnamen fasst eine Sammelaktion nicht an),
     *  - nur aktivierte (schon deaktivierte erscheinen nicht noch einmal),
     *  - nie, was [isBlocked] schuetzt (kritische Systemteile, Launcher, Tastatur, Shizuku, diese App).
     * Sortiert nach Stufe, dann nach Name.
     */
    fun candidates(
        list: DebloatList,
        installed: Collection<InstalledApp>,
        isBlocked: (String) -> Boolean
    ): List<DebloatCandidate> = installed.asSequence()
        .filter { it.system && it.enabled }
        .mapNotNull { app -> list.entries[app.pkg]?.let { DebloatCandidate(it, app.label.ifBlank { app.pkg }) } }
        .filterNot { isBlocked(it.pkg) }
        .sortedWith(compareBy({ it.level }, { it.label.lowercase() }, { it.pkg }))
        .toList()

    /** Die Vorauswahl: nur [DebloatLevel.RECOMMENDED]. Alles Riskantere waehlt der Nutzer selbst an. */
    fun defaultSelection(candidates: Collection<DebloatCandidate>): Set<String> =
        candidates.filter { it.level == DebloatLevel.RECOMMENDED }.map { it.pkg }.toSet()

    /**
     * Zu jedem ausgewaehlten Paket die Apps, die laut Liste darauf angewiesen sind, aktiviert bleiben und
     * nicht mit abgeschaltet werden. Leer = kein Hinweis noetig. Nur Pakete, die auf dem Geraet wirklich
     * aktiviert sind ([enabled]), zaehlen.
     */
    fun dependentsStaying(list: DebloatList, selected: Set<String>, enabled: Set<String>): Map<String, List<String>> {
        val out = LinkedHashMap<String, List<String>>()
        for (pkg in selected) {
            val staying = list.dependentsOf(pkg).filter { it in enabled && it !in selected && it != pkg }.sorted()
            if (staying.isNotEmpty()) out[pkg] = staying
        }
        return out
    }

    /** Wie viele der ausgewaehlten Apps auf [DebloatLevel.UNSAFE] stehen (fuer die Extra-Rueckfrage). */
    fun unsafeCount(candidates: Collection<DebloatCandidate>, selected: Set<String>): Int =
        candidates.count { it.pkg in selected && it.level == DebloatLevel.UNSAFE }
}

/**
 * Auswahl-Zustand der Oberflaeche: welche Kandidaten angehakt sind. Gruppen-Schalter wirken nur auf das, was
 * gerade sichtbar ist (Filter), damit ein Filter nie versteckte Apps mit anhakt.
 */
class DebloatSelection(candidates: Collection<DebloatCandidate>, initial: Set<String> = emptySet()) {

    enum class GroupState { NONE, SOME, ALL }

    private val known: Set<String> = candidates.map { it.pkg }.toSet()
    private val chosen = LinkedHashSet<String>(initial.filter { it in known })

    val selected: Set<String> get() = chosen
    val size: Int get() = chosen.size

    fun isSelected(pkg: String) = pkg in chosen

    fun toggle(pkg: String) {
        if (pkg !in known) return
        if (!chosen.add(pkg)) chosen.remove(pkg)
    }

    fun setAll(pkgs: Collection<String>, on: Boolean) {
        for (p in pkgs) if (p in known) { if (on) chosen.add(p) else chosen.remove(p) }
    }

    /** Auswahl ersetzen (Vorlage laden); gibt zurueck, wie viele der Pakete es auf diesem Geraet gibt. */
    fun replaceWith(pkgs: Collection<String>): Int {
        chosen.clear()
        chosen.addAll(pkgs.filter { it in known })
        return chosen.size
    }

    fun clear() = chosen.clear()

    fun groupState(visible: Collection<DebloatCandidate>): GroupState {
        if (visible.isEmpty()) return GroupState.NONE
        val n = visible.count { it.pkg in chosen }
        return when (n) { 0 -> GroupState.NONE; visible.size -> GroupState.ALL; else -> GroupState.SOME }
    }
}

/** Gespeicherte Auswahl. Nur Paketnamen: auf einem anderen Geraet greift sie fuer das, was dort vorhanden ist. */
data class DebloatTemplate(val name: String, val packages: Set<String>, val created: Long)

object DebloatTemplates {
    const val MAX_TEMPLATES = 50
    const val MAX_NAME = 80
    const val MAX_PACKAGES = 2000

    fun toJson(list: List<DebloatTemplate>): String = JSONArray().also { arr ->
        list.forEach { t ->
            arr.put(JSONObject().put("name", t.name).put("created", t.created)
                .put("packages", JSONArray(t.packages.sorted())))
        }
    }.toString()

    /** Tolerant: kaputte Eintraege fallen weg, Namen und Mengen sind begrenzt. Leere/ungueltige Eingabe = leer. */
    fun fromJson(json: String?): List<DebloatTemplate> {
        if (json.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<DebloatTemplate>()
        for (i in 0 until minOf(arr.length(), MAX_TEMPLATES)) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name").trim().take(MAX_NAME)
            val pkgsArr = o.optJSONArray("packages") ?: continue
            if (name.isEmpty()) continue
            val pkgs = LinkedHashSet<String>()
            for (j in 0 until minOf(pkgsArr.length(), MAX_PACKAGES)) {
                pkgsArr.optString(j).takeIf { it.isNotEmpty() && it.length <= 255 }?.let { pkgs.add(it) }
            }
            out += DebloatTemplate(name, pkgs, o.optLong("created"))
        }
        return out.distinctBy { it.name }
    }

    /** Gleicher Name ersetzt die alte Vorlage; neueste zuerst. */
    fun put(list: List<DebloatTemplate>, t: DebloatTemplate): List<DebloatTemplate> =
        (listOf(t) + list.filterNot { it.name == t.name }).take(MAX_TEMPLATES)
}

class DebloatTemplateStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("debloat_templates", Context.MODE_PRIVATE)

    fun all(): List<DebloatTemplate> = DebloatTemplates.fromJson(prefs.getString(KEY, null))

    fun save(t: DebloatTemplate) {
        prefs.edit().putString(KEY, DebloatTemplates.toJson(DebloatTemplates.put(all(), t))).apply()
    }

    fun delete(name: String) {
        prefs.edit().putString(KEY, DebloatTemplates.toJson(all().filterNot { it.name == name })).apply()
    }

    private companion object { const val KEY = "list" }
}

/** Welche Apps WIR ueber den Debloat-Bildschirm deaktiviert haben (fuer "Wiederherstellen"). */
class DebloatStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("debloat_disabled", Context.MODE_PRIVATE)

    fun all(): Map<String, Long> = prefs.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
    fun add(pkg: String, at: Long) = prefs.edit().putLong(pkg, at).apply()
    fun remove(pkg: String) = prefs.edit().remove(pkg).apply()
}
