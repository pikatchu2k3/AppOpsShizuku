package de.minipc.appopsshizuku.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import de.minipc.appopsshizuku.R
import de.minipc.appopsshizuku.appops.AppOp

/** Typsichere Listen-Items: Kategorie-Header, Op-Zeile oder die eingeklappte Gruppe am Listenende. */
sealed class OpsListItem {
    data class CategoryHeader(val title: String) : OpsListItem()
    /** Kopf der Gruppe "nicht angefordert / nicht verfuegbar"; Tipp klappt auf/zu. */
    data class GroupToggle(val title: String, val expanded: Boolean) : OpsListItem()
    /** Berechtigung ohne Wirkung fuer diese App: nur Name + Grund, kein Dropdown. */
    data class InactiveItem(val opName: String, val label: String, val reason: String) : OpsListItem()
    /** Hinweiszeile (z.B. "keine Treffer" bei aktivem Filter). */
    data class Note(val text: String) : OpsListItem()
    /**
     * [accessText] = fertig formulierte Zeile des Zugriffsprotokolls (null = keine anzeigen),
     * [suggested] = Empfehlung "kann entzogen werden" (Zeile wird hervorgehoben).
     */
    data class OpItem(
        val op: AppOp,
        val currentMode: String?,
        val accessText: CharSequence? = null,
        val suggested: Boolean = false
    ) : OpsListItem()
}

class AppOpsAdapter(
    private val onModeSelected: (AppOp, String) -> Unit,
    private val onGroupToggle: () -> Unit = {}
) : ListAdapter<OpsListItem, RecyclerView.ViewHolder>(OpsDiffCallback()) {

    companion object {
        const val TYPE_HEADER = 0
        const val TYPE_OP = 1
        const val TYPE_GROUP = 2
        const val TYPE_INACTIVE = 3
        const val TYPE_NOTE = 4
    }

    class GroupHolder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.groupTitle)
        val chevron: View = view.findViewById(R.id.groupChevron)
    }

    class InactiveHolder(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.inactiveLabel)
        val reason: TextView = view.findViewById(R.id.inactiveReason)
    }

    class NoteHolder(view: View) : RecyclerView.ViewHolder(view)

    class HeaderHolder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.categoryHeader)
    }

    class OpHolder(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.opLabel)
        val access: TextView = view.findViewById(R.id.opAccess)
        val spinner: AutoCompleteTextView = view.findViewById(R.id.opModeSpinner)
        val card: com.google.android.material.card.MaterialCardView = view as com.google.android.material.card.MaterialCardView
    }

    override fun getItemViewType(position: Int): Int =
        when (getItem(position)) {
            is OpsListItem.CategoryHeader -> TYPE_HEADER
            is OpsListItem.OpItem -> TYPE_OP
            is OpsListItem.GroupToggle -> TYPE_GROUP
            is OpsListItem.InactiveItem -> TYPE_INACTIVE
            is OpsListItem.Note -> TYPE_NOTE
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HEADER -> HeaderHolder(inflater.inflate(R.layout.item_category_header, parent, false))
            TYPE_GROUP -> GroupHolder(inflater.inflate(R.layout.item_op_group_toggle, parent, false))
            TYPE_INACTIVE -> InactiveHolder(inflater.inflate(R.layout.item_op_inactive, parent, false))
            TYPE_NOTE -> NoteHolder(inflater.inflate(R.layout.item_tracker_footnote, parent, false).apply {
                setPadding(dp(this, 16), paddingTop, dp(this, 16), paddingBottom)
            })
            else -> OpHolder(inflater.inflate(R.layout.item_appop, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is OpsListItem.CategoryHeader -> {
                (holder as HeaderHolder).title.text = item.title
            }
            is OpsListItem.GroupToggle -> {
                val h = holder as GroupHolder
                h.title.text = item.title
                h.chevron.rotation = if (item.expanded) 90f else 0f
                h.itemView.setOnClickListener { onGroupToggle() }
                h.itemView.contentDescription = item.title
            }
            is OpsListItem.InactiveItem -> {
                val h = holder as InactiveHolder
                h.label.text = item.label
                h.reason.text = item.reason
            }
            is OpsListItem.Note -> {
                (holder.itemView as TextView).text = item.text
            }
            is OpsListItem.OpItem -> {
                val h = holder as OpHolder
                h.label.text = item.op.label
                h.access.visibility = if (item.accessText.isNullOrEmpty()) View.GONE else View.VISIBLE
                h.access.text = item.accessText
                h.access.setTextColor(
                    com.google.android.material.color.MaterialColors.getColor(
                        h.access,
                        if (item.suggested) com.google.android.material.R.attr.colorTertiary
                        else com.google.android.material.R.attr.colorOnSurfaceVariant
                    )
                )
                // Permission-Ops (Kamera, Mic, Kontakte...): ignore ist wie deny (pm revoke)
                // und wird deshalb nicht als eigene Option angeboten. Ist der aktuelle
                // Zustand trotzdem ignore (z.B. Permission nicht granted), bleibt er sichtbar.
                // "in-use" = nur waehrend Nutzung (erteilt, solange die App vorne ist)
                // "reset" = entziehen und "nicht mehr fragen" loesen (die App darf neu fragen). Frueher stand hier
                // "default", das bei Berechtigungen aber ERTEILTE - ein irrefuehrendes "Standard".
                val baseModes = if (item.op.permissionName != null) {
                    listOf("reset", "allow", "deny", de.minipc.appopsshizuku.appops.WhileInUse.MODE)
                } else {
                    listOf("default", "allow", "ignore", "deny")
                }
                val current = item.currentMode
                val modes = if (current != null && current !in baseModes) baseModes + current else baseModes

                // Lesbare Namen statt allow/deny/ignore; die Auswahl bleibt ueber den Index beim technischen Wert
                val ctx = h.spinner.context
                val labels = modes.map { m -> ModeLabels.labelRes(m)?.let { ctx.getString(it) } ?: m }

                // Exposed Dropdown (Material): Adapter + Text + Item-Listener,
                // Tastatur unterdruecken (reines Auswahlfeld wie der alte Spinner)
                h.spinner.setAdapter(
                    ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, labels)
                )
                h.spinner.inputType = android.text.InputType.TYPE_NULL
                h.spinner.keyListener = null
                val shown = current ?: modes[0]
                h.spinner.setText(labels[modes.indexOf(shown).coerceAtLeast(0)], false)
                h.spinner.setOnItemClickListener { _, _, pos, _ ->
                    val mode = modes[pos]
                    if (mode != current) onModeSelected(item.op, mode)
                }

                // Zustand auf einen Blick: Rahmenfarbe nach blockiert / erlaubt / Standard
                val toneAttr = when (ModeLabels.tone(current)) {
                    ModeLabels.Tone.BLOCKED -> com.google.android.material.R.attr.colorPrimary
                    ModeLabels.Tone.ALLOWED -> R.attr.colorWarning
                    ModeLabels.Tone.NEUTRAL -> com.google.android.material.R.attr.colorOutlineVariant
                }
                h.card.strokeColor = com.google.android.material.color.MaterialColors.getColor(h.card, toneAttr)
                h.card.strokeWidth = ctx.resources.getDimensionPixelSize(
                    if (ModeLabels.tone(current) == ModeLabels.Tone.NEUTRAL) R.dimen.op_stroke_normal else R.dimen.op_stroke_strong
                )
            }
        }
    }

    private fun dp(v: View, value: Int): Int = (value * v.resources.displayMetrics.density).toInt()

    class OpsDiffCallback : DiffUtil.ItemCallback<OpsListItem>() {
        override fun areItemsTheSame(oldItem: OpsListItem, newItem: OpsListItem): Boolean =
            (oldItem is OpsListItem.OpItem && newItem is OpsListItem.OpItem && oldItem.op.opName == newItem.op.opName) ||
                (oldItem is OpsListItem.CategoryHeader && newItem is OpsListItem.CategoryHeader && oldItem.title == newItem.title) ||
                (oldItem is OpsListItem.GroupToggle && newItem is OpsListItem.GroupToggle) ||
                (oldItem is OpsListItem.InactiveItem && newItem is OpsListItem.InactiveItem && oldItem.opName == newItem.opName) ||
                (oldItem is OpsListItem.Note && newItem is OpsListItem.Note)

        override fun areContentsTheSame(oldItem: OpsListItem, newItem: OpsListItem): Boolean =
            when {
                oldItem is OpsListItem.CategoryHeader && newItem is OpsListItem.CategoryHeader ->
                    oldItem.title == newItem.title
                // Op-Zeilen IMMER neu binden: der Spinner ist ein interaktives Widget —
                // nach einer Auswahl (z.B. "deny") bleibt er sonst auf dem gewählten Text
                // stehen, auch wenn die Op vom System NICHT übernommen wurde (live 09/2026:
                // TURN_SCREEN_ON -> UI zeigte "deny", System war "default"). Durch das
                // Rebind zeigt der Spinner immer den echten Modus aus opStates.
                oldItem is OpsListItem.OpItem && newItem is OpsListItem.OpItem -> false
                else -> oldItem == newItem
            }
    }
}
