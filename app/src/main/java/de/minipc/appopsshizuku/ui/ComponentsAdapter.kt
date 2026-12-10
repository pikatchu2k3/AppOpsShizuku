package de.minipc.appopsshizuku.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.materialswitch.MaterialSwitch
import de.minipc.appopsshizuku.R

/** Typsichere Listen-Items der Komponenten-Ansicht. */
sealed class ComponentListItem {
    /**
     * Abschnittskopf; [components] sind die gerade sichtbaren Eintraege des Abschnitts,
     * auf die "Alle aktivieren / deaktivieren" im Kopf-Menue wirkt.
     */
    data class SectionHeader(
        val title: String,
        val components: List<String> = emptyList(),
        val onToggleAll: ((List<String>, Boolean) -> Unit)? = null
    ) : ComponentListItem()
    data class ComponentItem(
        val componentName: String,
        val label: String,
        val subtitle: String,
        val enabled: Boolean,
        val isActivity: Boolean,
        val hasBootReceiver: Boolean,
        val isExported: Boolean,
        val onToggle: (String, Boolean) -> Unit,
        val onStart: (String) -> Unit
    ) : ComponentListItem()
}

class ComponentsAdapter : ListAdapter<ComponentListItem, RecyclerView.ViewHolder>(ComponentDiffCallback()) {

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_COMPONENT = 1
    }

    class HeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.componentHeader)
        val actions: View = view.findViewById(R.id.componentHeaderActions)
    }

    class ComponentViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.componentLabel)
        val subtitle: TextView = view.findViewById(R.id.componentSubtitle)
        val autostartChip: Chip = view.findViewById(R.id.componentAutostartChip)
        val startButton: ImageButton = view.findViewById(R.id.componentStartButton)
        val switch: MaterialSwitch = view.findViewById(R.id.componentSwitch)
    }

    override fun getItemViewType(position: Int): Int =
        when (getItem(position)) {
            is ComponentListItem.SectionHeader -> VIEW_TYPE_HEADER
            is ComponentListItem.ComponentItem -> VIEW_TYPE_COMPONENT
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> HeaderViewHolder(inflater.inflate(R.layout.item_component_header, parent, false))
            else -> ComponentViewHolder(inflater.inflate(R.layout.item_component, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is ComponentListItem.SectionHeader -> {
                val h = holder as HeaderViewHolder
                h.title.text = if (item.components.isEmpty()) item.title
                else "${item.title} (${item.components.size})"
                val toggleAll = item.onToggleAll
                h.actions.visibility = if (toggleAll != null && item.components.isNotEmpty()) View.VISIBLE else View.GONE
                h.actions.setOnClickListener { anchor ->
                    if (toggleAll == null) return@setOnClickListener
                    val menu = android.widget.PopupMenu(anchor.context, anchor)
                    menu.menu.add(0, 1, 0, R.string.components_enable_all)
                    menu.menu.add(0, 2, 1, R.string.components_disable_all)
                    menu.setOnMenuItemClickListener { mi ->
                        toggleAll(item.components, mi.itemId == 1)
                        true
                    }
                    menu.show()
                }
            }
            is ComponentListItem.ComponentItem -> {
                val h = holder as ComponentViewHolder
                h.label.text = item.label
                h.subtitle.text = item.subtitle
                h.subtitle.visibility = if (item.subtitle.isEmpty()) View.GONE else View.VISIBLE
                h.autostartChip.visibility = if (item.hasBootReceiver) View.VISIBLE else View.GONE
                h.startButton.visibility = if (item.isActivity) View.VISIBLE else View.GONE

                // Switch ohne Re-Trigger binden (RecyclerView-Recycling!)
                h.switch.setOnCheckedChangeListener(null)
                h.switch.isChecked = item.enabled
                h.switch.setOnCheckedChangeListener { _, checked ->
                    if (checked != item.enabled) item.onToggle(item.componentName, checked)
                }
                h.startButton.setOnClickListener { item.onStart(item.componentName) }
            }
        }
    }

    class ComponentDiffCallback : DiffUtil.ItemCallback<ComponentListItem>() {
        override fun areItemsTheSame(oldItem: ComponentListItem, newItem: ComponentListItem): Boolean =
            when {
                oldItem is ComponentListItem.ComponentItem && newItem is ComponentListItem.ComponentItem ->
                    oldItem.componentName == newItem.componentName
                oldItem is ComponentListItem.SectionHeader && newItem is ComponentListItem.SectionHeader ->
                    oldItem.title == newItem.title
                else -> false
            }

        // Datenvergleich ohne Lambdas (sonst immer ungleich -> permanentes Rebind)
        override fun areContentsTheSame(oldItem: ComponentListItem, newItem: ComponentListItem): Boolean =
            when {
                oldItem is ComponentListItem.ComponentItem && newItem is ComponentListItem.ComponentItem ->
                    oldItem.componentName == newItem.componentName &&
                        oldItem.label == newItem.label &&
                        oldItem.subtitle == newItem.subtitle &&
                        oldItem.enabled == newItem.enabled &&
                        oldItem.isActivity == newItem.isActivity &&
                        oldItem.hasBootReceiver == newItem.hasBootReceiver &&
                        oldItem.isExported == newItem.isExported
                oldItem is ComponentListItem.SectionHeader && newItem is ComponentListItem.SectionHeader ->
                    // List.equals vergleicht elementweise - Lint-Fehlalarm "DiffUtilEquals"
                    @Suppress("DiffUtilEquals")
                    (oldItem.title == newItem.title && oldItem.components == newItem.components)
                else -> false
            }
    }
}
