package de.minipc.appopsshizuku.ui

import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import de.minipc.appopsshizuku.R

data class AppItem(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val firstInstallTime: Long,
    val lastUpdateTime: Long,
    /** Fertiger Text der Status-Symbole (leer = nichts von uns geaendert). */
    val badges: String = "",
    /** Linke Verlaufsfarbe der Karte (aus der Icon-Farbe, Kontrast zu Weiss gesichert). */
    val cardColor: Int = CardColors.cardStart(null),
    /** Fuer diesen Nutzer entfernt (pm uninstall --user 0) - Tipp bietet Wiederherstellen an. */
    val removed: Boolean = false,
    /** Als Geraeteinhaber versteckt - Tipp bietet Wiederherstellen an. */
    val hidden: Boolean = false
)

class AppListAdapter(
    private val onItemClick: (AppItem) -> Unit
) : ListAdapter<AppItem, AppListAdapter.ViewHolder>(AppDiffCallback()) {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.itemIcon)
        val label: TextView = view.findViewById(R.id.itemLabel)
        val packageName: TextView = view.findViewById(R.id.itemPackage)
        val badges: TextView = view.findViewById(R.id.itemBadges)
        val card: View = view.findViewById(R.id.itemCard)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        holder.icon.setImageDrawable(item.icon)
        holder.label.text = item.label
        holder.packageName.text = item.packageName
        // Nur Abweichungen zeigen: bei unveraenderten Apps keine "Unveraendert"-Zeile (das waere fast ueberall
        // derselbe Text). Geaenderte Apps heben sich dadurch ab; der Paketname steht ohnehin darunter.
        holder.badges.text = item.badges
        holder.badges.visibility = if (item.badges.isEmpty()) View.GONE else View.VISIBLE
        holder.card.background = gradient(holder.card, item.cardColor)
        holder.itemView.setOnClickListener { onItemClick(item) }
    }

    companion object {
        /** Verlauf Icon-Farbe -> Nachtblau -> Petrol, runde Ecken, feiner heller Rand. */
        fun gradient(view: View, start: Int): android.graphics.drawable.GradientDrawable {
            val d = view.resources.displayMetrics.density
            return android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(start, CardColors.MID, CardColors.END)
            ).apply {
                cornerRadius = 28f * d
                setStroke((1f * d).toInt().coerceAtLeast(1),
                    androidx.core.content.ContextCompat.getColor(view.context, R.color.card_stroke))
            }
        }
    }

    class AppDiffCallback : DiffUtil.ItemCallback<AppItem>() {
        override fun areItemsTheSame(oldItem: AppItem, newItem: AppItem): Boolean =
            oldItem.packageName == newItem.packageName

        // Nur Datenfelder vergleichen: Das Drawable ist per Referenz immer
        // verschieden -> volles Rebind bei jedem Resume. Icon wird separat
        // in onBindViewHolder gesetzt.
        override fun areContentsTheSame(oldItem: AppItem, newItem: AppItem): Boolean =
            oldItem.packageName == newItem.packageName &&
                oldItem.label == newItem.label &&
                oldItem.lastUpdateTime == newItem.lastUpdateTime &&
                oldItem.badges == newItem.badges &&
                oldItem.cardColor == newItem.cardColor
    }
}
