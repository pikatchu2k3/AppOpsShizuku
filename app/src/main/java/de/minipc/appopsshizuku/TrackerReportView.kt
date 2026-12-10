package de.minipc.appopsshizuku

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import de.minipc.appopsshizuku.appops.TrackerCodeScan
import de.minipc.appopsshizuku.appops.TrackerDatabase
import de.minipc.appopsshizuku.appops.TrackerHit
import de.minipc.appopsshizuku.appops.TrackerKind
import de.minipc.appopsshizuku.appops.TrackerReport

/**
 * Zeigt das Ergebnis einer Tracker-Suche (Netz-Reiter einer installierten App, APK-Pruefung): nur die
 * Treffer, nach Art gruppiert, dazu eine Zeile "geprueft gegen N Tracker". Antippen einer Zeile zeigt Details.
 */
object TrackerReportView {

    fun kindTitle(kind: TrackerKind): Int = when (kind) {
        TrackerKind.ADS -> R.string.net_group_ads
        TrackerKind.ANALYTICS -> R.string.net_group_analytics
        TrackerKind.ATTRIBUTION -> R.string.net_group_attribution
        TrackerKind.PROFILING -> R.string.net_group_profiling
        TrackerKind.LOCATION -> R.string.net_group_location
        TrackerKind.IDENTIFICATION -> R.string.net_group_identification
        TrackerKind.CRASH -> R.string.net_group_crash
        TrackerKind.OTHER -> R.string.net_group_other
    }

    private fun stateText(hit: TrackerHit): Int = when {
        hit.inManifest && hit.inCode -> R.string.net_found_both
        hit.inManifest -> R.string.net_found_manifest
        else -> R.string.net_found_code
    }

    /**
     * [code] = null und [runningMb] = null: es gibt nur den Manifest-Befund. [runningMb] != null: der
     * Code-Scan laeuft noch (Treffer aus dem Manifest stehen schon da). [isSelf] = die gepruefte App ist diese
     * App: ihr Code enthaelt den Katalog als Text, Treffer kommen dann aus dem Katalog.
     */
    fun render(
        context: Context,
        inflater: LayoutInflater,
        list: ViewGroup,
        db: TrackerDatabase,
        manifest: Set<String>,
        code: TrackerCodeScan.Result?,
        runningMb: Long?,
        isSelf: Boolean = false
    ) {
        list.removeAllViews()
        val hits = TrackerReport.hits(db, manifest, code?.found.orEmpty())
        // Zahl steht in den Gruppenkoepfen ("Werbung (2)"); eine eigene Statuszeile nur, wenn es
        // etwas anderes zu sagen gibt: Suche laeuft, nichts gefunden, oder der Code war nicht ganz lesbar.
        val summary = when {
            runningMb != null -> context.getString(R.string.net_code_running, runningMb)
            hits.isEmpty() -> context.getString(R.string.net_report_none)
            else -> null
        }
        val caveat = when {
            runningMb != null || code == null -> null
            code.truncated -> context.getString(R.string.net_code_truncated)
            !code.complete -> context.getString(R.string.net_code_unreadable)
            else -> null
        }
        if (summary != null || caveat != null) {
            val status = inflater.inflate(R.layout.item_net_tracker, list, false)
            status.findViewById<TextView>(R.id.trackerName).text = listOfNotNull(summary, caveat).joinToString(" ")
            list.addView(status)
        }
        for ((kind, group) in TrackerReport.grouped(hits)) {
            val header = inflater.inflate(R.layout.item_category_header, list, false) as TextView
            header.text = context.getString(R.string.net_group_count, context.getString(kindTitle(kind)), group.size)
            list.addView(header)
            for (hit in group) {
                val row = inflater.inflate(R.layout.item_net_tracker, list, false)
                row.findViewById<TextView>(R.id.trackerName).text = hit.entry.name
                row.findViewById<TextView>(R.id.trackerState).setText(stateText(hit))
                row.setOnClickListener { showDetails(context, hit) }
                list.addView(row)
            }
        }
        val foot = inflater.inflate(R.layout.item_tracker_footnote, list, false) as TextView
        foot.text = if (db.exodusCount > 0) {
            context.getString(R.string.net_report_checked, db.size, db.exodusFetched ?: "?")
        } else {
            context.getString(R.string.net_report_checked_own, db.size)
        }
        list.addView(foot)
        if (isSelf) {
            val self = inflater.inflate(R.layout.item_tracker_footnote, list, false) as TextView
            self.setText(R.string.net_self_note)
            list.addView(self)
        }
    }

    private fun showDetails(context: Context, hit: TrackerHit) {
        val e = hit.entry
        val lines = ArrayList<String>()
        if (e.categories.isNotEmpty()) lines += context.getString(R.string.net_tracker_categories, e.categories.joinToString(", "))
        lines += context.getString(stateText(hit))
        lines += context.getString(R.string.net_tracker_pattern, e.markers.take(3).joinToString(", ") { it.trim('/') })
        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(e.name)
            .setMessage(lines.joinToString("\n\n"))
            .setNegativeButton(android.R.string.ok, null)
        val site = e.website
        if (site != null) {
            builder.setPositiveButton(R.string.net_tracker_open_site) { _, _ ->
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(site)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                }
            }
        }
        builder.show()
    }
}
