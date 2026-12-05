package de.minipc.appopsshizuku

import android.content.Context
import android.content.pm.ApplicationInfo
import de.minipc.appopsshizuku.appops.ChangeLog
import de.minipc.appopsshizuku.appops.DebloatStore
import de.minipc.appopsshizuku.appops.DisableChain
import de.minipc.appopsshizuku.appops.InstalledApp
import de.minipc.appopsshizuku.appops.UserRemoval
import de.minipc.appopsshizuku.shizuku.ShellBackend

/**
 * Shell-Schicht fuer den Debloat-Bildschirm. Es wird nur DEAKTIVIERT (`pm disable-user`, notfalls
 * `disable-until-used`), nie deinstalliert: jede App bleibt komplett erhalten und laesst sich mit
 * `pm enable` zurueckholen. Erfolg zaehlt nur nach dem Zuruecklesen des Zustands, nicht nach dem Exit-Code.
 */
object DebloatManager {

    /** Ergebnis je App. [blocked] = geschuetzt, es wurde nichts angefasst. */
    data class Item(
        val pkg: String,
        val ok: Boolean,
        val step: DisableChain.Step? = null,
        val reason: String? = null,
        val blocked: Boolean = false
    )

    /** Alle fuer den Nutzer installierten Apps mit Namen, System-Flag und Aktiv-Zustand. Nicht im Haupt-Thread. */
    fun installedApps(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        val apps = runCatching { pm.getInstalledApplications(0) }.getOrDefault(emptyList())
        return apps.map { ai ->
            val state = runCatching { pm.getApplicationEnabledSetting(ai.packageName) }.getOrNull()
            InstalledApp(
                pkg = ai.packageName,
                label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(ai.packageName),
                system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                enabled = ai.enabled && !DisableChain.isDisabledState(state)
            )
        }
    }

    /** Pruefung "darf nicht angeboten werden" - Launcher und Tastatur werden einmal ermittelt, nicht je App. */
    fun blockCheck(context: Context, backend: ShellBackend?): (String) -> Boolean {
        val home = UserRemovalManager.homePackage(context)
        val keyboard = UserRemovalManager.keyboardPackage(context, backend)
        val own = context.packageName
        return { pkg -> UserRemoval.blockReason(pkg, own, home, keyboard) != null }
    }

    /**
     * Deaktiviert [pkgs] nacheinander. [onProgress] laeuft auf dem aufrufenden (Hintergrund-)Thread.
     * Faengt Fehler je App ab: eine abgelehnte App bricht den Rest nicht ab. [isCancelled] wird vor jeder
     * App geprueft; was schon deaktiviert ist, bleibt es (und steht im Ergebnis).
     */
    fun disable(
        context: Context,
        backend: ShellBackend,
        pkgs: List<String>,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int, total: Int, pkg: String) -> Unit = { _, _, _ -> }
    ): List<Item> {
        val store = DebloatStore(context)
        val results = ArrayList<Item>(pkgs.size)
        for ((i, pkg) in pkgs.withIndex()) {
            if (isCancelled()) break
            onProgress(i, pkgs.size, pkg)
            val item = runCatching {
                val attempts = UserRemovalManager.runChain(
                    context, backend, pkg, from = DisableChain.Step.DISABLE_USER, through = DisableChain.BULK_LAST_STEP
                )
                when {
                    attempts.isEmpty() -> Item(pkg, ok = false, blocked = true)
                    else -> {
                        val winner = DisableChain.winner(attempts)
                        if (winner != null) {
                            store.add(pkg, System.currentTimeMillis())
                            Item(pkg, ok = true, step = winner)
                        } else {
                            Item(pkg, ok = false, reason = attempts.lastOrNull { it.reason != null }?.reason)
                        }
                    }
                }
            }.getOrElse { Item(pkg, ok = false, reason = it.message) }
            results += item
        }
        onProgress(results.size, pkgs.size, "")
        val okCount = results.count { it.ok }
        if (okCount > 0) {
            runCatching {
                ChangeLog.recordInfo(context, context.getString(R.string.debloat_log_disabled, okCount))
            }
        }
        return results
    }

    data class Restored(val pkg: String, val ok: Boolean, val reason: String?)

    /** `pm enable --user 0`, danach zuruecklesen. Nur bei bestaetigtem Erfolg wird der Merker geloescht. */
    fun restore(context: Context, backend: ShellBackend, pkg: String): Restored {
        val res = backend.exec("pm", "enable", "--user", "0", pkg)
        val state = runCatching { context.packageManager.getApplicationEnabledSetting(pkg) }.getOrNull()
        val ok = state != null && !DisableChain.isDisabledState(state)
        if (ok) DebloatStore(context).remove(pkg)
        return Restored(pkg, ok, if (ok) null else UserRemoval.reason(res.stdout + "\n" + res.stderr))
    }

    /**
     * Apps, die wir ueber den Debloat-Bildschirm deaktiviert haben und die noch deaktiviert sind. Was der
     * Nutzer inzwischen anderswo wieder aktiviert oder deinstalliert hat, fliegt aus dem Merker.
     */
    fun disabledByUs(context: Context): List<Pair<InstalledApp, Long>> {
        val store = DebloatStore(context)
        val pm = context.packageManager
        val out = ArrayList<Pair<InstalledApp, Long>>()
        for ((pkg, at) in store.all()) {
            val ai = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
            val state = runCatching { pm.getApplicationEnabledSetting(pkg) }.getOrNull()
            if (ai == null || !(DisableChain.isDisabledState(state) || !ai.enabled)) {
                store.remove(pkg)
                continue
            }
            val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg)
            out += InstalledApp(pkg, label, (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0, enabled = false) to at
        }
        return out.sortedBy { it.first.label.lowercase() }
    }
}
