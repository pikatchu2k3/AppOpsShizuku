package de.minipc.appopsshizuku.ui

import android.content.Context
import android.widget.ArrayAdapter
import android.widget.Filter

/**
 * Adapter fuer Auswahlfelder (Exposed Dropdown): zeigt IMMER alle Eintraege.
 *
 * Ein normaler ArrayAdapter filtert die Liste nach dem Text im Feld. Stellt Android den Text wieder her
 * (Zurueck auf die Seite, Drehen, Wechsel Hell/Dunkel), bleibt nur der Eintrag uebrig, der gerade
 * ausgewaehlt ist - die anderen lassen sich dann nicht mehr waehlen.
 */
class NoFilterAdapter(context: Context, private val items: List<String>) :
    ArrayAdapter<String>(context, android.R.layout.simple_spinner_dropdown_item, items) {

    private val all = object : Filter() {
        override fun performFiltering(constraint: CharSequence?) =
            FilterResults().apply { values = items; count = items.size }

        override fun publishResults(constraint: CharSequence?, results: FilterResults?) = notifyDataSetChanged()

        override fun convertResultToString(resultValue: Any?) = resultValue as? String ?: ""
    }

    override fun getFilter(): Filter = all
}
