package de.minipc.appopsshizuku

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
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

    /**
     * [runningMb] != null: laeuft noch. [failed]: die Suche ist abgebrochen. Sonst [outcome] (null = noch nicht gestartet).
     * Alles steht in einer eigenen Ergebnis-Karte. [reveal]: die Karte danach ins Bild scrollen (beim Start und beim
     * Fertigwerden der Suche, nicht bei jedem Neuzeichnen) - sonst merkt man nicht, dass unter dem Knopf etwas erschienen ist.
     */
    fun render(
        context: Context,
        inflater: LayoutInflater,
        list: ViewGroup,
        outcome: DiscoveryOutcome?,
        runningMb: Long?,
        failed: Boolean,
        reveal: Boolean = false
    ) {
        list.removeAllViews()
        if (runningMb == null && !failed && outcome == null) return
        val card = inflater.inflate(R.layout.view_discovery_result, list, false)
        list.addView(card)
        val body = card.findViewById<ViewGroup>(R.id.discResultBody)
        val summary = card.findViewById<TextView>(R.id.discResultSummary)
        val progress = card.findViewById<View>(R.id.discResultProgress)
        if (reveal) revealInScroll(card)

        fun note(text: String) {
            body.addView((inflater.inflate(R.layout.item_tracker_footnote, body, false) as TextView).also { it.text = text })
        }
        fun header(res: Int) {
            body.addView((inflater.inflate(R.layout.item_category_header, body, false) as TextView).also {
                it.setText(res)
                // Die Karte hat schon Innenabstand; Ueberschriften buendig mit dem uebrigen Text.
                it.setPadding(0, it.paddingTop, 0, it.paddingBottom / 2)
            })
        }
        fun row(title: String, sub: String?, onClick: (() -> Unit)? = null) {
            val v = inflater.inflate(R.layout.item_discovery, body, false)
            v.findViewById<TextView>(R.id.discTitle).text = title
            v.findViewById<TextView>(R.id.discSub).apply {
                text = sub.orEmpty()
                visibility = if (sub.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            if (onClick != null) v.setOnClickListener { onClick() } else v.isClickable = false
            body.addView(v)
        }

        if (runningMb != null) {
            progress.visibility = View.VISIBLE
            summary.text = context.getString(R.string.discover_running, runningMb)
            return
        }
        if (failed) {
            summary.text = context.getString(R.string.discover_error)
            return
        }
        val r = (outcome ?: return).result
        val notable = r.findings.size + r.components.size + r.sdkKeys.size + r.hosts.size
        summary.text = if (r.isEmpty) context.getString(R.string.discover_none)
        else context.getString(R.string.discover_summary, notable)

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

    /** Scrollt die naechste umgebende ScrollView so, dass [target] oben (mit etwas Luft) im Bild steht. */
    private fun revealInScroll(target: View) {
        target.post {
            var y = 0
            var v: View = target
            while (true) {
                y += v.top
                val parent = v.parent as? View ?: return@post
                if (parent is ScrollView) {
                    val margin = (16 * target.resources.displayMetrics.density).toInt()
                    parent.smoothScrollTo(0, (y - margin).coerceAtLeast(0))
                    return@post
                }
                v = parent
            }
        }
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
