package de.minipc.appopsshizuku

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import de.minipc.appopsshizuku.appops.NetControl
import de.minipc.appopsshizuku.appops.NetStore
import de.minipc.appopsshizuku.appops.NetSwitch
import de.minipc.appopsshizuku.appops.TrackerCodeScan
import de.minipc.appopsshizuku.appops.TrackerDatabase
import de.minipc.appopsshizuku.shizuku.NoopBackend
import de.minipc.appopsshizuku.shizuku.ShellBackend
import de.minipc.appopsshizuku.shizuku.ShizukuBackend
import java.io.File
import java.util.concurrent.Executors
import de.minipc.appopsshizuku.ui.lifecycleHandler
import de.minipc.appopsshizuku.ui.lifecycleExecutor

/**
 * Reiter "Netz & Tracker": Diagnose der Tracker-Bausteine (nur lesen) + drei Netz-Schalter.
 * Der Ist-Zustand der Schalter wird bei jedem Oeffnen frisch vom System gelesen; der
 * [NetStore] merkt nur, was WIR aktiviert haben (fuer "Alles zuruecksetzen").
 */
class NetFragment : Fragment() {

    companion object {
        private const val ARG_PACKAGE = "pkg"
        private const val LOG_TAG = "TrackerCodeScan"

        fun newInstance(packageName: String) = NetFragment().apply {
            arguments = Bundle().apply { putString(ARG_PACKAGE, packageName) }
        }
    }

    private val executor = lifecycleExecutor()
    private val handler = lifecycleHandler()
    private lateinit var appContext: Context
    private lateinit var backend: ShellBackend
    private lateinit var net: NetControl
    private lateinit var store: NetStore
    private lateinit var packageName: String
    private var uid = -1
    private var root: View? = null
    private val switches = mutableMapOf<NetSwitch, MaterialSwitch>()

    /**
     * Schalter, die dieses Geraet nicht anbietet: "Komplett offline" verweigert Android fuer
     * System-Apps ("Can't set package firewall rule for system app ... with appId 1000",
     * am Redmi gemessen). Statt einen Schalter anzubieten, der immer scheitert: sperren + sagen.
     */
    private val locked = mutableSetOf<NetSwitch>()

    /** Manifest-Befund: Namen der Treffer in [database] (null = Komponenten nicht lesbar), einmal pro Fragment geladen. */
    private var manifestHits: Set<String>? = null
    private var database: TrackerDatabase? = null

    /** Fuer die erweiterte Suche: Manifest-Angaben der App und das Ergebnis (null = noch nicht gestartet). */
    private var discoveryFacts: DiscoveryFacts? = null
    private var discovery: DiscoveryOutcome? = null
    private var discoveryRunningMb: Long? = null
    private var discoveryFailed = false

    /** Code-Scan: [codeResult] = Ergebnis (null = noch keins), [codeRunningMb] = APK-Groesse waehrend des Laufs. */
    private var codeResult: TrackerCodeScan.Result? = null
    private var codeRunningMb: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appContext = requireContext().applicationContext
        packageName = requireArguments().getString(ARG_PACKAGE).orEmpty()
        val info = runCatching { appContext.packageManager.getApplicationInfo(packageName, 0) }.getOrNull()
        uid = info?.uid ?: -1
        if (info != null && (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0) locked.add(NetSwitch.OFFLINE)
        val shizukuOn = runCatching {
            ShizukuBackend().let { it.isAvailable() && it.hasPermission() }
        }.getOrDefault(false)
        backend = if (shizukuOn) ShizukuBackend() else NoopBackend()
        net = NetControl(backend)
        store = NetStore(appContext)
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_net, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Erklaertexte hinter Info-Kreise neben den Ueberschriften legen
        de.minipc.appopsshizuku.ui.Hints.install(view)
        root = view
        val list = view.findViewById<ViewGroup>(R.id.netSwitches)
        switches.clear()
        addSwitchRow(list, NetSwitch.BG_DATA, R.string.net_bg_data, R.string.net_bg_data_hint)
        addSwitchRow(
            list, NetSwitch.OFFLINE, R.string.net_offline,
            if (NetSwitch.OFFLINE in locked) R.string.net_offline_system_app else R.string.net_offline_hint
        )
        addSwitchRow(list, NetSwitch.BG_RESTRICT, R.string.net_bg_restrict, R.string.net_bg_restrict_hint)
        view.findViewById<MaterialButton>(R.id.netResetButton).setOnClickListener { resetAll() }
        view.findViewById<MaterialButton>(R.id.netToPatchButton).setOnClickListener {
            (activity as? AppDetailActivity)?.showTab(AppDetailActivity.TAB_STEALTH)
        }
        view.findViewById<MaterialButton>(R.id.netDiscoverButton).setOnClickListener { startDiscovery() }
        if (manifestHits == null) loadTrackers() else renderTrackers()
        renderDiscovery()
    }

    override fun onResume() {
        super.onResume()
        refreshSwitches()
    }

    override fun onDestroyView() {
        root = null
        switches.clear()
        super.onDestroyView()
    }

    private fun addSwitchRow(parent: ViewGroup, sw: NetSwitch, title: Int, hint: Int) {
        val row = layoutInflater.inflate(R.layout.item_net_switch, parent, false)
        row.findViewById<TextView>(R.id.netSwitchHint).setText(hint)
        val toggle = row.findViewById<MaterialSwitch>(R.id.netSwitch)
        toggle.setText(title)
        toggle.isEnabled = false // bis der Ist-Zustand gelesen ist
        toggle.setOnClickListener { onToggle(sw, toggle.isChecked) }
        switches[sw] = toggle
        parent.addView(row)
    }

    private fun toast(res: Int) = Toast.makeText(appContext, res, Toast.LENGTH_LONG).show()

    private fun canRun(): Boolean {
        if (backend is NoopBackend || uid < 0) {
            toast(R.string.net_no_shizuku)
            refreshSwitches()
            return false
        }
        return true
    }

    /** Ist-Zustand frisch vom System lesen und anzeigen; nicht lesbar = Schalter gesperrt. */
    private fun refreshSwitches(after: (() -> Unit)? = null) {
        if (backend is NoopBackend || uid < 0) {
            switches.values.forEach { it.isEnabled = false }
            return
        }
        executor.execute {
            val states = net.readAll(packageName, uid)
            handler.post {
                if (!isAdded || root == null) return@post
                states.forEach { (sw, active) ->
                    switches[sw]?.apply {
                        isEnabled = active != null && sw !in locked
                        isChecked = active == true
                    }
                }
                renderSummary(states)
                after?.invoke()
            }
        }
    }

    /** Eine Zeile unter der Ueberschrift: welche Sperren gerade gelten (oder dass keine gilt). */
    private fun renderSummary(states: Map<NetSwitch, Boolean?>) {
        val summary = root?.findViewById<TextView>(R.id.netSummary) ?: return
        val active = listOf(
            NetSwitch.OFFLINE to R.string.net_offline,
            NetSwitch.BG_DATA to R.string.net_bg_data,
            NetSwitch.BG_RESTRICT to R.string.net_bg_restrict
        ).filter { states[it.first] == true }.map { getString(it.second) }
        summary.text = if (active.isEmpty()) getString(R.string.net_summary_none)
        else getString(R.string.net_summary_active, active.joinToString(" · "))
        (activity as? AppDetailActivity)?.setTabActive(AppDetailActivity.TAB_NET, active.isNotEmpty())
    }

    private fun onToggle(sw: NetSwitch, wanted: Boolean) {
        if (!canRun()) return
        if (sw in locked) {
            refreshSwitches()
            return
        }
        if (sw == NetSwitch.OFFLINE && wanted) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.net_offline_confirm_title)
                .setMessage(R.string.net_offline_hint)
                .setPositiveButton(R.string.net_offline_confirm_action) { _, _ -> applySwitch(sw, true) }
                .setNegativeButton(android.R.string.cancel) { _, _ -> refreshSwitches() }
                .setOnCancelListener { refreshSwitches() }
                .show()
        } else applySwitch(sw, wanted)
    }

    private fun applySwitch(sw: NetSwitch, wanted: Boolean) {
        switches.values.forEach { it.isEnabled = false }
        executor.execute {
            val ok = net.set(sw, packageName, uid, wanted)
            if (ok) {
                store.mark(packageName, sw, wanted)
                runCatching {
                    de.minipc.appopsshizuku.appops.ChangeLog.recordNet(appContext, packageName, sw, !wanted, wanted)
                }
                // Nur merken, wenn WIR die Firewall-Kette eingeschaltet haben (sonst nichts anfassen).
                if (sw == NetSwitch.OFFLINE && wanted && net.lastSetEnabledChain) store.setChainMarked(true)
            }
            handler.post {
                if (!isAdded) return@post
                if (!ok) toast(R.string.net_error)
                refreshSwitches()
            }
        }
    }

    /** Nimmt nur zurueck, was WIR gesetzt haben (laut [NetStore]); jeder Schritt wird zurueckgelesen. */
    private fun resetAll() {
        if (!canRun()) return
        switches.values.forEach { it.isEnabled = false }
        executor.execute {
            val ours = store.get(packageName)
            var failed = false
            for (sw in ours) {
                if (net.set(sw, packageName, uid, false)) store.mark(packageName, sw, false) else failed = true
            }
            // Firewall-Kette nur abschalten, wenn WIR sie eingeschaltet haben und sie niemand
            // mehr braucht - sonst wuerden fremde Deny-Regeln stillschweigend entschaerft.
            if (store.chainMarked() && store.packagesWithOffline().isEmpty()) {
                if (net.setChain(false)) store.setChainMarked(false) else failed = true
            }
            handler.post {
                if (!isAdded) return@post
                toast(if (failed) R.string.net_error else if (ours.isEmpty()) R.string.net_reset_nothing else R.string.net_reset_done)
                refreshSwitches()
            }
        }
    }

    private fun loadTrackers() {
        executor.execute {
            val db = TrackerData.get(appContext)
            var facts: DiscoveryFacts? = null
            val found = runCatching {
                val info = appContext.packageManager.getPackageInfoCompat(packageName, COMPONENT_FLAGS)
                val names = info.componentNames()
                facts = DiscoveryFacts(packageName, info.backgroundComponentNames(), info.metaDataKeys())
                db.matchComponents(names)
            }.getOrNull()
            handler.post {
                if (!isAdded) return@post
                database = db
                discoveryFacts = facts
                manifestHits = found
                renderTrackers()
                renderDiscovery()
                if (found != null) startCodeScan()
            }
        }
    }

    /**
     * Zweite Erkennung: Marker in den Dex-Dateien der APK(s). Laeuft im selben Einzel-Executor, also
     * nach dem Manifest-Scan. Die APK-Pfade kommen vom PackageManager (Basis + Splits).
     */
    private fun startCodeScan() {
        if (codeResult != null || codeRunningMb != null) return
        codeRunningMb = 0
        executor.execute {
            val db = TrackerData.get(appContext)
            val files = runCatching {
                val ai = appContext.packageManager.getApplicationInfo(packageName, 0)
                listOfNotNull(ai.sourceDir) + ai.splitSourceDirs.orEmpty()
            }.getOrDefault(emptyList()).map { File(it) }
            val mb = files.sumOf { it.length() } / (1024 * 1024)
            handler.post {
                codeRunningMb = mb
                if (isAdded) renderTrackers()
            }
            val t0 = SystemClock.elapsedRealtime()
            val result = TrackerCodeScan.scanWithInfo(files, db.matcher) { Log.w(LOG_TAG, it) }
            Log.i(
                LOG_TAG,
                "$packageName: ${SystemClock.elapsedRealtime() - t0} ms, ${files.size} APK ($mb MB), " +
                    "${result.bytesRead / (1024 * 1024)} MB Dex gelesen, gefunden=${result.found}, " +
                    "vollstaendig=${result.complete}"
            )
            // Ergebnis immer merken (auch ohne Ansicht): kein zweiter Scan beim Zurueckkehren.
            handler.post {
                codeResult = result
                codeRunningMb = null
                if (isAdded) renderTrackers()
            }
        }
    }

    private fun renderTrackers() {
        val list = root?.findViewById<ViewGroup>(R.id.netTrackers) ?: return
        val db = database
        val manifest = manifestHits
        if (db == null || manifest == null) {
            list.removeAllViews()
            list.addView(TextView(requireContext()).apply { setText(R.string.net_diag_unreadable) })
            return
        }
        TrackerReportView.render(
            requireContext(), layoutInflater, list, db, manifest, codeResult, codeRunningMb,
            isSelf = packageName == appContext.packageName
        )
    }

    /** Erweiterte Suche: Dex der APK(s) nach Paketen, Adressen und Bibliotheken durchsuchen. Nur auf Knopfdruck. */
    private fun startDiscovery() {
        val facts = discoveryFacts
        val db = database
        if (facts == null || db == null || discoveryRunningMb != null) return
        discoveryRunningMb = 0
        discoveryFailed = false
        renderDiscovery(reveal = true)
        executor.execute {
            val files = runCatching {
                val ai = appContext.packageManager.getApplicationInfo(packageName, 0)
                listOfNotNull(ai.sourceDir) + ai.splitSourceDirs.orEmpty()
            }.getOrDefault(emptyList()).map { File(it) }
            val mb = files.sumOf { it.length() } / (1024 * 1024)
            handler.post {
                discoveryRunningMb = mb
                renderDiscovery()
            }
            val outcome = runCatching { DiscoveryRunner.run(db, files, facts) { Log.w(LOG_TAG, it) } }
                .onFailure { Log.w(LOG_TAG, "erweiterte Suche: $it") }.getOrNull()
            handler.post {
                discovery = outcome
                discoveryFailed = outcome == null
                discoveryRunningMb = null
                renderDiscovery(reveal = true)
            }
        }
    }

    private fun renderDiscovery(reveal: Boolean = false) {
        val v = root ?: return
        val busy = discoveryRunningMb != null
        v.findViewById<MaterialButton>(R.id.netDiscoverButton).isEnabled = !busy && discoveryFacts != null
        val list = v.findViewById<ViewGroup>(R.id.netDiscovery)
        DiscoveryView.render(requireContext(), layoutInflater, list, discovery, discoveryRunningMb, discoveryFailed, reveal)
    }
}
