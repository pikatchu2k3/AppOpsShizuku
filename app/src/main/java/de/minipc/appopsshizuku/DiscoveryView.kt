package de.minipc.appopsshizuku

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import de.minipc.appopsshizuku.appops.DexHarvester
import de.minipc.appopsshizuku.appops.TrackerDatabase
import de.minipc.appopsshizuku.appops.TrackerDiscovery
import de.minipc.appopsshizuku.appops.TrackerDiscovery.ReasonKind
import java.io.File

/** Ergebnis der erweiterten Suche; [complete] = false, wenn Dateien nicht lesbar waren oder die Obergrenze griff. */
class DiscoveryOutcome(val result: TrackerDiscovery.Result, val complete: Boolean)

/** Eingaben aus dem Manifest. Nicht-Activity-Komponenten, damit UI-Bibliotheken nicht als Tracker-Kandidaten gelten. */
class DiscoveryFacts(val ownPackage: String, val backgroundComponents: Set<String>, val metaKeys: Set<String>)

object DiscoveryRunner {
    /** Blockierend: Dex lesen, auswerten. Nicht im Haupt-Thread. */
    fun run(db: TrackerDatabase, apks: List<File>, facts: DiscoveryFacts, log: (String) -> Unit = {}): DiscoveryOutcome {
        val h = DexHarvester.harvest(apks, log = log)
        val result = TrackerDiscovery.analyze(
            TrackerDiscovery.Input(facts.ownPackage, facts.backgroundComponents, facts.metaKeys, h.nativeLibs, h.packages, h.hosts), db
        )
        return DiscoveryOutcome(result, complete = !h.truncated && h.failedFiles.isEmpty() && apks.isNotEmpty())
    }
}

/** Zeigt die erweiterte Suche: erst die Auffaelligen, dann Komponenten, Schluessel, Adressen, Bestandsliste. */
object DiscoveryView {

    /** [runningMb] != null: laeuft noch. [failed]: die Suche ist abgebrochen. Sonst [outcome] (null = noch nicht gestartet). */
    fun render(
        context: Context,
        inflater: LayoutInflater,
        list: ViewGroup,
        outcome: DiscoveryOutcome?,
        runningMb: Long?,
        failed: Boolean
    ) {
        list.removeAllViews()
        fun note(text: String) {
            list.addView((inflater.inflate(R.layout.item_tracker_footnote, list, false) as TextView).also { it.text = text })
        }
        fun header(res: Int) {
            list.addView((inflater.inflate(R.layout.item_category_header, list, false) as TextView).also { it.setText(res) })
        }
        fun row(title: String, sub: String?, onClick: (() -> Unit)? = null) {
            val v = inflater.inflate(R.layout.item_discovery, list, false)
            v.findViewById<TextView>(R.id.discTitle).text = title
            v.findViewById<TextView>(R.id.discSub).apply {
                text = sub.orEmpty()
                visibility = if (sub.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            if (onClick != null) v.setOnClickListener { onClick() } else v.isClickable = false
            list.addView(v)
        }
        if (runningMb != null) return note(context.getString(R.string.discover_running, runningMb))
        if (failed) return note(context.getString(R.string.discover_error))
        val r = (outcome ?: return).result
        if (r.isEmpty) note(context.getString(R.string.discover_none))
        if (r.findings.isNotEmpty()) {
            header(R.string.discover_title_findings)
            for (f in r.findings) row(f.root, f.reasons.joinToString(" · ") { reasonText(context, it) })
        }
        if (r.components.isNotEmpty()) {
            header(R.string.discover_title_components)
            note(r.components.joinToString("\n"))
        }
        if (r.sdkKeys.isNotEmpty()) {
            header(R.string.discover_title_keys)
            note(r.sdkKeys.joinToString("\n"))
        }
        if (r.hosts.isNotEmpty()) {
            header(R.string.discover_title_hosts)
            note(r.hosts.joinToString("\n"))
        }
        if (r.libraries.isNotEmpty()) {
            row(context.getString(R.string.discover_libraries, r.libraries.size), null) { showLibraries(context, r.libraries) }
        }
        if (r.obfuscated) note(context.getString(R.string.discover_obfuscated))
        if (!outcome.complete) note(context.getString(R.string.discover_incomplete))
        note(context.getString(R.string.discover_footnote))
    }

    private fun reasonText(context: Context, r: TrackerDiscovery.Reason): String = when (r.kind) {
        ReasonKind.KEYWORD -> context.getString(R.string.discover_reason_keyword, r.arg)
        ReasonKind.KEY -> context.getString(R.string.discover_reason_key, r.arg)
        ReasonKind.HOST -> context.getString(R.string.discover_reason_host, r.arg)
        ReasonKind.COMPONENTS -> context.getString(R.string.discover_reason_components, r.arg)
        ReasonKind.NATIVE -> context.getString(R.string.discover_reason_native, r.arg)
    }

    fun showLibraries(context: Context, libs: List<Pair<String, Int>>) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.discover_libraries_title)
            .setMessage(libs.joinToString("\n") { (name, n) -> "$name  ($n)" })
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
