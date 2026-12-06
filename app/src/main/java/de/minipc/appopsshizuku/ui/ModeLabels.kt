package de.minipc.appopsshizuku.ui

import de.minipc.appopsshizuku.R
import de.minipc.appopsshizuku.appops.WhileInUse

/**
 * Lesbare Namen fuer die technischen Modi (allow/deny/ignore/...). Intern bleibt der technische Wert;
 * nur die Anzeige wechselt. deny/ignore behalten den Fachbegriff in Klammern, weil Warnhinweise ihn nennen.
 */
object ModeLabels {

    enum class Tone { BLOCKED, ALLOWED, NEUTRAL }

    /** String-Ressource fuer einen Modus, null = unbekannt (dann den Rohwert zeigen). */
    fun labelRes(mode: String): Int? = when (mode) {
        "allow" -> R.string.mode_label_allow
        "deny" -> R.string.mode_label_deny
        "ignore" -> R.string.mode_label_ignore
        "default" -> R.string.mode_label_default
        "reset" -> R.string.mode_label_reset
        "foreground" -> R.string.mode_label_foreground
        WhileInUse.MODE -> R.string.badge_while_in_use
        else -> null
    }

    /** Gleiche Einteilung wie die Statistik der Seite (deny/ignore = blockiert, allow = erlaubt). */
    fun tone(mode: String?): Tone = when (mode) {
        "deny", "ignore" -> Tone.BLOCKED
        "allow" -> Tone.ALLOWED
        else -> Tone.NEUTRAL
    }
}
