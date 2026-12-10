package de.minipc.appopsshizuku.ui

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import de.minipc.appopsshizuku.R

/**
 * Erklaertexte als kleine Info-Kreise: jede View mit android:tag="hint" ist ein reiner Erklaertext
 * (keine Zustandsanzeige, keine Warnung). Sie wird eingeklappt und hinter einen (i)-Knopf neben der
 * zugehoerigen Ueberschrift gelegt; ein Tipp klappt die Erklaerung auf bzw. wieder zu.
 *
 * Zugehoerige Ueberschrift = naechstes Geschwister DAVOR (im selben Eltern-Layout), das ist:
 *  - ein normaler Text (kein Knopf, kein Schalter, kein weiterer Erklaertext),
 *  - eine Checkbox (die Erklaerung gehoert dann zu ihr),
 *  - oder eine waagrechte Zeile "Titel + Schalter" (dann der Titel darin).
 * Mehrere Erklaerungen hintereinander teilen sich einen Info-Kreis.
 */
object Hints {
    const val TAG = "hint"

    /** Einmal nach dem Aufbau der Seite aufrufen (z.B. in onViewCreated). Mehrfachaufruf ist harmlos. */
    fun install(root: View) {
        val groups = LinkedHashMap<TextView, MutableList<View>>()
        collect(root, groups)
        for ((anchor, hints) in groups) attach(anchor, hints)
    }

    private fun collect(v: View, out: MutableMap<TextView, MutableList<View>>) {
        if (v.tag == TAG && v.parent is ViewGroup) {
            findAnchor(v)?.let { out.getOrPut(it) { mutableListOf() }.add(v) }
            return
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i), out)
    }

    private fun findAnchor(hint: View): TextView? {
        val parent = hint.parent as ViewGroup
        for (i in parent.indexOfChild(hint) - 1 downTo 0) {
            val c = parent.getChildAt(i)
            if (c.tag == TAG) continue
            if (c is CheckBox) return c
            if (c is TextView && c !is Button) return c
            if (c is LinearLayout && c.orientation == LinearLayout.HORIZONTAL) {
                val first = c.getChildAt(0)
                if (first is TextView && first !is Button) return first
            }
        }
        return null
    }

    /**
     * Einleitungstext oben auf einem Bildschirm (direkt unter der Werkzeugleiste, ohne Ueberschrift):
     * beim ersten Besuch sichtbar, danach eingeklappt hinter einem (i)-Knopf rechts in der Werkzeugleiste.
     * [key] merkt sich je Bildschirm, dass die Einleitung schon gezeigt wurde.
     */
    fun installIntro(toolbar: androidx.appcompat.widget.Toolbar, intro: View, key: String) {
        val ctx = toolbar.context
        val prefs = ctx.getSharedPreferences("hints_seen", android.content.Context.MODE_PRIVATE)
        val firstTime = !prefs.getBoolean(key, false)
        if (firstTime) prefs.edit().putBoolean(key, true).apply()
        val info = infoButton(toolbar)
        val normal = com.google.android.material.color.MaterialColors.getColor(
            toolbar, com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val active = com.google.android.material.color.MaterialColors.getColor(
            toolbar, com.google.android.material.R.attr.colorPrimary
        )
        fun render(open: Boolean) {
            intro.visibility = if (open) View.VISIBLE else View.GONE
            info.imageTintList = android.content.res.ColorStateList.valueOf(if (open) active else normal)
            info.contentDescription = ctx.getString(if (open) R.string.hint_hide else R.string.hint_show)
        }
        var open = firstTime
        info.setOnClickListener { open = !open; render(open) }
        render(open)
        val size = (48 * ctx.resources.displayMetrics.density).toInt()
        toolbar.addView(info, androidx.appcompat.widget.Toolbar.LayoutParams(size, size, android.view.Gravity.END))
    }

    private fun infoButton(anchor: View): ImageButton {
        val ctx = anchor.context
        val pad = (10 * ctx.resources.displayMetrics.density).toInt()
        return ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_info)
            setPadding(pad, pad, pad, pad)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            val ta = ctx.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
            background = ta.getDrawable(0)
            ta.recycle()
        }
    }

    private fun attach(anchor: TextView, hints: List<View>) {
        val parent = anchor.parent as? ViewGroup ?: return
        if (parent.getTag(R.id.hint_row) == true) return // schon eingerichtet
        val ctx = anchor.context
        val index = parent.indexOfChild(anchor)
        val lp = anchor.layoutParams
        parent.removeViewAt(index)

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setTag(R.id.hint_row, true)
        }
        row.addView(anchor, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val size = (40 * ctx.resources.displayMetrics.density).toInt()
        val normal = com.google.android.material.color.MaterialColors.getColor(
            anchor, com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val active = com.google.android.material.color.MaterialColors.getColor(
            anchor, com.google.android.material.R.attr.colorPrimary
        )
        val info = infoButton(anchor)
        fun render(open: Boolean) {
            hints.forEach { it.visibility = if (open) View.VISIBLE else View.GONE }
            info.imageTintList = android.content.res.ColorStateList.valueOf(if (open) active else normal)
            info.contentDescription = ctx.getString(if (open) R.string.hint_hide else R.string.hint_show)
        }
        var open = false
        info.setOnClickListener { open = !open; render(open) }
        render(false)
        row.addView(info, LinearLayout.LayoutParams(size, size))

        parent.addView(row, index, lp)
    }
}
