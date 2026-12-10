package de.minipc.appopsshizuku

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.google.android.material.materialswitch.MaterialSwitch
import android.content.Intent
import de.minipc.appopsshizuku.appops.PermissionStrip
import de.minipc.appopsshizuku.appops.StripGroup
import de.minipc.appopsshizuku.appops.TrackerCatalog
import de.minipc.appopsshizuku.appops.TrackerCodeScan
import de.minipc.appopsshizuku.appops.TrackerDisable
import de.minipc.appopsshizuku.appops.TrackerGroup
import de.minipc.appopsshizuku.shizuku.NoopBackend
import de.minipc.appopsshizuku.shizuku.ShellBackend
import de.minipc.appopsshizuku.shizuku.ShizukuBackend
import de.minipc.appopsshizuku.stealth.ApkModifier
import de.minipc.appopsshizuku.stealth.DeviceProfiles
import de.minipc.appopsshizuku.stealth.DeviceSpoofOptions
import de.minipc.appopsshizuku.stealth.StealthPhase
import de.minipc.appopsshizuku.stealth.StealthStealer
import de.minipc.appopsshizuku.vault.VaultStore
import java.io.File
import de.minipc.appopsshizuku.ui.lifecycleHandler

/**
 * Reiter "Tarnung" der App-Detailseite (umgezogen aus ComponentsActivity):
 * Klonen/Stealth-Patch mit allen Optionen (Recents, Icon entfernen, Secure Snapshot,
 * VPN-Guard, Vault, Label, Spoofing/Geraeteprofil), Apply und Restore.
 *
 * Der eigentliche Patch laeuft weiterhin im [StealthPatchService] (Foreground-Service);
 * dieses Fragment ist nur der Host der Fortschrittsanzeige (Companion-Kanal).
 */
class StealthFragment : Fragment() {

    companion object {
        const val ARG_PACKAGE = "pkg"
        private const val TAG = "StealthFragment"
        private const val REQ_NOTIF = 5001
        private const val STATE_OPEN = "stealth_open_sections"
        /** Eigene Prefs-Datei: "stealth" enthaelt nur Paketnamen (markStealth). */
        private const val UI_PREFS = "stealth_ui"
        private const val KEY_BETA_SEEN = "beta_seen"

        fun newInstance(packageName: String) = StealthFragment().apply {
            arguments = Bundle().apply { putString(ARG_PACKAGE, packageName) }
        }
    }

    private lateinit var packageName: String
    private lateinit var root: View
    private val handler = lifecycleHandler()

    private var backend: ShellBackend = NoopBackend()

    private var progressDialog: AlertDialog? = null
    private var progressDialogView: View? = null
    private var pendingVault = false
    private var pendingVaultPin: String? = null
    private var pendingClonePkg: String? = null
    private var pendingRestore = false

    private var stealthStealer: StealthStealer? = null
    private var originalApkFile: File? = null

    /** Gefundene Tracker-Bausteine / entfernbare Berechtigungen (null = noch nicht gelesen). */
    private var trackersFound: Int? = null
    private var strippableFound: Int? = null

    /** Einklappbare Bereiche: Kopf, Inhalt, Pfeil. */
    private val sections = listOf(
        Triple(R.id.stealthHeadHide, R.id.stealthBodyHide, R.id.stealthChevHide),
        Triple(R.id.stealthHeadClone, R.id.stealthBodyClone, R.id.stealthChevClone),
        Triple(R.id.stealthHeadTracker, R.id.stealthBodyTracker, R.id.stealthChevTracker),
        Triple(R.id.stealthHeadStrip, R.id.stealthBodyStrip, R.id.stealthChevStrip),
        Triple(R.id.stealthHeadSpoof, R.id.stealthBodySpoof, R.id.stealthChevSpoof),
    )
    private val hideSwitches = listOf(
        R.id.stealthExcludeFromRecentsSwitch, R.id.stealthRemoveLauncherIconSwitch,
        R.id.stealthSecureSnapshotSwitch, R.id.stealthRequireVpnSwitch, R.id.stealthVaultCalcSwitch
    )
    private val trackerBoxes = listOf(R.id.stealthTrackerAds, R.id.stealthTrackerAnalytics, R.id.stealthTrackerAttribution)
    private val spoofSwitches = listOf(
        R.id.stealthSpoofBuildSwitch, R.id.stealthSpoofAndroidIdSwitch, R.id.stealthSpoofTelephonySwitch
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_stealth, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Erklaertexte hinter Info-Kreise neben den Ueberschriften legen
        de.minipc.appopsshizuku.ui.Hints.install(view)
        root = view
        packageName = requireArguments().getString(ARG_PACKAGE).orEmpty()

        val shizukuOn = runCatching {
            ShizukuBackend().let { it.isAvailable() && it.hasPermission() }
        }.getOrDefault(false)
        backend = if (shizukuOn) ShizukuBackend() else NoopBackend()

        setupBetaNotice()
        setupSections(savedInstanceState)
        setupSelectionTracking()
        setupStealth()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::root.isInitialized || view == null) return
        outState.putIntArray(
            STATE_OPEN,
            sections.indices.filter { root.findViewById<View>(sections[it].second).visibility == View.VISIBLE }.toIntArray()
        )
    }

    // ------------------------------------------------------------------
    // Aufbau: Beta-Hinweis, einklappbare Bereiche, Auswahl-Zaehler
    // ------------------------------------------------------------------

    /** Beim ersten Mal ausfuehrlich mit "Verstanden"; danach eine Zeile, Antippen klappt sie auf. */
    private fun setupBetaNotice() {
        val prefs = requireContext().getSharedPreferences(UI_PREFS, android.content.Context.MODE_PRIVATE)
        val card = root.findViewById<View>(R.id.stealthBetaCard)
        val text = root.findViewById<TextView>(R.id.stealthBetaText)
        val ack = root.findViewById<MaterialButton>(R.id.stealthBetaAck)
        var expanded = !prefs.getBoolean(KEY_BETA_SEEN, false)
        fun render() {
            val seen = prefs.getBoolean(KEY_BETA_SEEN, false)
            text.setText(if (expanded) R.string.stealth_beta_notice else R.string.stealth_beta_short)
            ack.visibility = if (seen) View.GONE else View.VISIBLE
            card.isClickable = seen
        }
        ack.setOnClickListener {
            prefs.edit().putBoolean(KEY_BETA_SEEN, true).apply()
            expanded = false
            render()
        }
        card.setOnClickListener {
            if (prefs.getBoolean(KEY_BETA_SEEN, false)) { expanded = !expanded; render() }
        }
        render()
    }

    private fun setupSections(saved: Bundle?) {
        val open = saved?.getIntArray(STATE_OPEN)?.toSet().orEmpty()
        sections.forEachIndexed { i, (head, body, _) ->
            setSectionOpen(i, i in open)
            root.findViewById<View>(head).setOnClickListener {
                setSectionOpen(i, root.findViewById<View>(body).visibility != View.VISIBLE)
            }
        }
    }

    private fun setSectionOpen(index: Int, open: Boolean) {
        val (head, body, chevron) = sections[index]
        root.findViewById<View>(body).visibility = if (open) View.VISIBLE else View.GONE
        root.findViewById<View>(chevron).rotation = if (open) 90f else 0f
        androidx.core.view.ViewCompat.setStateDescription(
            root.findViewById(head), getString(if (open) R.string.a11y_expanded else R.string.a11y_collapsed)
        )
    }

    /** Jede Auswahl aktualisiert Kurzstand der Bereiche und die feste Aktionsleiste. */
    private fun setupSelectionTracking() {
        (hideSwitches + trackerBoxes + spoofSwitches + stripBoxes.values + R.id.stealthCloneSwitch).forEach { id ->
            root.findViewById<CompoundButton>(id).setOnCheckedChangeListener { _, _ -> updateSelection() }
        }
    }

    private fun checkedCount(ids: Collection<Int>): Int = ids.count { root.findViewById<CompoundButton>(it).isChecked }

    private fun updateSelection() {
        if (!::root.isInitialized || !isAdded) return
        val hide = checkedCount(hideSwitches)
        val clone = root.findViewById<CompoundButton>(R.id.stealthCloneSwitch).isChecked
        val tracker = checkedCount(trackerBoxes)
        val strip = checkedCount(stripBoxes.values)
        val spoof = checkedCount(spoofSwitches)
        fun sum(n: Int, found: Int? = null): String {
            val sel = if (n == 0) getString(R.string.stealth_sum_off) else getString(R.string.stealth_sum_count, n)
            return if (found != null && found > 0) sel + " · " + getString(R.string.stealth_sum_found, found) else sel
        }
        root.findViewById<TextView>(R.id.stealthSumHide).text = sum(hide)
        root.findViewById<TextView>(R.id.stealthSumClone).text =
            if (clone) getString(R.string.stealth_sum_clone, cloneTargetPkg().orEmpty()) else getString(R.string.stealth_sum_off)
        root.findViewById<TextView>(R.id.stealthSumTracker).text = sum(tracker, trackersFound)
        root.findViewById<TextView>(R.id.stealthSumStrip).text = sum(strip, strippableFound)
        root.findViewById<TextView>(R.id.stealthSumSpoof).text = sum(spoof)

        val total = hide + (if (clone) 1 else 0) + tracker + strip + spoof
        val noShizuku = backend is NoopBackend
        root.findViewById<TextView>(R.id.stealthSelectionCount).text = when {
            noShizuku -> getString(R.string.stealth_bar_no_shizuku)
            total == 0 -> getString(R.string.stealth_bar_none)
            else -> getString(R.string.stealth_bar_count, total)
        }
        root.findViewById<MaterialButton>(R.id.stealthApplyButton).isEnabled = !noShizuku && total > 0
    }

    /** "Wiederherstellen" nur zeigen, wenn es einen Rueckweg gibt (gesichertes Original). */
    private fun setRestoreAvailable(available: Boolean) {
        root.findViewById<MaterialButton>(R.id.stealthRestoreButton).apply {
            isEnabled = available
            visibility = if (available) View.VISIBLE else View.GONE
        }
    }

    /**
     * Verbindet sich mit dem laufenden StealthPatchService:
     * - Fortschritt vom Service -> lokaler Dialog (nur solange sichtbar)
     * - Nach App-Wechsel + Rückkehr: laufenden Patch im Dialog fortsetzen,
     *   fertigen Patch als Erfolgs-/Fehlerdialog anzeigen.
     */
    override fun onResume() {
        super.onResume()
        Log.d(TAG, "onResume: Listener setzen")
        StealthPatchService.progressListener = { phase, pct ->
            handler.post {
                // Ergebnis zuerst pruefen: Das letzte Signal vom Service kommt
                // NACH lastResult -> Erfolgs-/Fehlerdialog statt Progress-Update
                val res = StealthPatchService.lastResult
                if (res != null && !StealthPatchService.running) {
                    Log.d(TAG, "Listener: Ergebnis verarbeiten: ${res.message}")
                    StealthPatchService.lastResult = null
                    handlePatchResult(res)
                } else {
                    Log.d(TAG, "Listener: update $phase pct=$pct")
                    updateProgressDialog(phase, pct)
                }
            }
        }
        if (StealthPatchService.running) {
            Log.d(TAG, "onResume: Service laeuft, Dialog zeigen")
            showProgressDialog()
            updateProgressDialog(
                StealthPatchService.currentPhase ?: StealthPhase.EXTRACT,
                StealthPatchService.currentPercent
            )
        }
        StealthPatchService.lastResult?.let { res ->
            Log.d(TAG, "onResume: lastResult verarbeiten: ${res.message}")
            StealthPatchService.lastResult = null
            handlePatchResult(res)
        }
    }

    override fun onStop() {
        super.onStop()
        Log.d(TAG, "onStop: Listener nullen")
        StealthPatchService.progressListener = null
        dismissProgressDialog()
    }

    // ------------------------------------------------------------------
    // Stealth-Modus: Launcher-Icon per AXML-Surgery entfernen
    // ------------------------------------------------------------------

    private fun stealthWorkDir(): File = File(requireContext().cacheDir, "stealth_$packageName")

    /** Dauerhafter Aufbewahrungsort für Original-APKs (überlebt Cache-Leeren). */
    private fun stealthPreservedDir(): File = File(requireContext().filesDir, "stealth_$packageName")

    /** Original-APK auflösen: dauerhafter Ort zuerst, sonst Legacy-Cache. */
    private fun resolveOriginalApkFile(): File? {
        val preserved = File(stealthPreservedDir(), "original.apk")
        if (preserved.exists() && preserved.length() > 0) return preserved
        val cached = File(stealthWorkDir(), "original.apk")
        return if (cached.exists() && cached.length() > 0) cached else null
    }

    private fun setupStealth() {
        // Zusatzfelder ein-/ausblenden: auch ohne Shizuku, damit die Bereiche stimmig bleiben
        val vaultSwitch = root.findViewById<MaterialSwitch>(R.id.stealthVaultCalcSwitch)
        val pinLayout = root.findViewById<com.google.android.material.textfield.TextInputLayout>(
            R.id.stealthVaultPinLayout
        )
        vaultSwitch.setOnCheckedChangeListener { _, checked ->
            pinLayout.visibility = if (checked) View.VISIBLE else View.GONE
            updateSelection()
        }

        // Spoof-Switch: Build-Felder nur zeigen, wenn Build-Spoof aktiv
        val spoofBuildSwitch = root.findViewById<MaterialSwitch>(R.id.stealthSpoofBuildSwitch)
        val spoofBuildFields = root.findViewById<LinearLayout>(R.id.spoofBuildFields)
        spoofBuildSwitch.setOnCheckedChangeListener { _, checked ->
            spoofBuildFields.visibility = if (checked) View.VISIBLE else View.GONE
            updateSelection()
        }

        // Zufalls-Button: komplette Geräteprofil-Sets füllen
        root.findViewById<com.google.android.material.button.MaterialButton>(R.id.spoofRandomButton)
            .setOnClickListener { fillRandomProfile() }

        // Alle Tarn-Optionen gehoeren zur gewaehlten App: jede App-Detailseite baut ein neues Fragment
        // (Argument = Paket), alle Schalter starten AUS und werden nicht gespeichert. Der Klon-Schalter
        // stand frueher im Layout auf AN und erzeugte so bei jeder App ungewollt einen Klon (11/2026).
        // Clone-Switch: Paketname-Feld nur zeigen, wenn Clone aktiv
        val cloneSwitch = root.findViewById<MaterialSwitch>(R.id.stealthCloneSwitch)
        val clonePkgLayout = root.findViewById<com.google.android.material.textfield.TextInputLayout>(R.id.stealthClonePkgLayout)
        val cloneLabelLayout = root.findViewById<com.google.android.material.textfield.TextInputLayout>(R.id.stealthCloneLabelLayout)
        fun syncCloneViews() {
            val on = cloneSwitch.isChecked
            clonePkgLayout.visibility = if (on) View.VISIBLE else View.GONE
            cloneLabelLayout.visibility = if (on) View.VISIBLE else View.GONE
            updateCollisionHint()
            updateSelection()
        }
        syncCloneViews()
        cloneSwitch.setOnCheckedChangeListener { _, _ -> syncCloneViews() }
        root.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.stealthClonePkgInput)
            .doAfterTextChanged { updateCollisionHint(); updateSelection() }

        // Nur lesen (installierte APK), braucht kein Shizuku
        detectTrackers()
        detectStrippable()

        if (backend is NoopBackend) {
            // Ohne Shizuku keine APK-Manipulation
            setRestoreAvailable(false)
            updateSelection()
            return
        }
        stealthStealer = StealthStealer(backend, requireContext().applicationContext)
        originalApkFile = resolveOriginalApkFile()
        setRestoreAvailable(originalApkFile?.exists() == true)

        root.findViewById<MaterialButton>(R.id.stealthApplyButton).setOnClickListener {
            val removeIcon =
                root.findViewById<MaterialSwitch>(R.id.stealthRemoveLauncherIconSwitch).isChecked
            val vaultCalc =
                root.findViewById<MaterialSwitch>(R.id.stealthVaultCalcSwitch).isChecked
            stealthApply(removeIcon, vaultCalc)
        }
        root.findViewById<MaterialButton>(R.id.stealthRestoreButton).setOnClickListener { confirmRestore() }
        updateSelection()
    }

    /** Ziel-Paketname des Klons (null = kein Klon). Ohne Punkt wird `.stealth` angehaengt (Installer braucht 2 Segmente). */
    private fun cloneTargetPkg(): String? {
        if (!root.findViewById<MaterialSwitch>(R.id.stealthCloneSwitch).isChecked) return null
        val rawInput = root.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.stealthClonePkgInput)
            .text?.toString()?.trim().orEmpty().lowercase().replace(Regex("[^a-z0-9._]"), "")
        val base = rawInput.ifEmpty { "$packageName.stealth" }
        return if (base.contains('.')) base else "$base.stealth"
    }

    private fun isInstalled(pkg: String): Boolean = runCatching {
        requireContext().packageManager.getPackageInfo(pkg, 0); true
    }.getOrDefault(false)

    private fun isOurClone(pkg: String): Boolean =
        requireContext().getSharedPreferences("clones", android.content.Context.MODE_PRIVATE).getBoolean(pkg, false)

    /**
     * Kollision des Ziel-Paketnamens: belegt von einer anderen App (Original oder fremd) -> Fehlertext
     * (Installation wuerde mit Signaturkonflikt scheitern, Auto-Deinstallation gibt es beim Klon nie);
     * frueherer Klon von uns -> Hinweis auf Aktualisierung; sonst null.
     * @return (Text, blockiert)
     */
    private fun cloneCollision(): Pair<String, Boolean>? {
        val target = cloneTargetPkg() ?: return null
        if (!isInstalled(target)) return null
        return if (target != packageName && isOurClone(target)) {
            getString(R.string.stealth_clone_replace, target) to false
        } else {
            getString(R.string.stealth_clone_taken, target) to true
        }
    }

    private fun updateCollisionHint() {
        if (!::root.isInitialized) return
        val tv = root.findViewById<TextView>(R.id.stealthCloneCollision)
        val c = cloneCollision()
        tv.text = c?.first.orEmpty()
        tv.visibility = if (c != null) View.VISIBLE else View.GONE
    }

    /** Welche Tracker-Gruppen sind angekreuzt? */
    private fun selectedTrackerGroups(): Set<TrackerGroup> = buildSet {
        if (root.findViewById<CheckBox>(R.id.stealthTrackerAds).isChecked) add(TrackerGroup.ADS)
        if (root.findViewById<CheckBox>(R.id.stealthTrackerAnalytics).isChecked) add(TrackerGroup.ANALYTICS)
        if (root.findViewById<CheckBox>(R.id.stealthTrackerAttribution).isChecked) add(TrackerGroup.ATTRIBUTION)
    }

    /** Kaestchen -> Gruppe fuer "Berechtigungen entfernen". */
    private val stripBoxes = linkedMapOf(
        StripGroup.OFFLINE to R.id.stealthStripOffline,
        StripGroup.AD_ID to R.id.stealthStripAdId,
        StripGroup.APP_LIST to R.id.stealthStripAppList,
        StripGroup.LOCATION to R.id.stealthStripLocation,
        StripGroup.PHONE to R.id.stealthStripPhone,
        StripGroup.ACCOUNTS to R.id.stealthStripAccounts
    )

    private fun selectedStripGroups(): Set<StripGroup> =
        stripBoxes.filter { (_, id) -> root.findViewById<CheckBox>(id).isChecked }.keys

    /** Welche der entfernbaren Berechtigungen deklariert die installierte App ueberhaupt? (nur lesen) */
    private fun detectStrippable() {
        val appContext = requireContext().applicationContext
        val pkg = packageName
        val view = root.findViewById<TextView>(R.id.stealthStripDeclared)
        Thread {
            val names = runCatching {
                val manifest = ApkModifier.extractManifest(File(appContext.packageManager.getApplicationInfo(pkg, 0).sourceDir))
                PermissionStrip.present(manifest, StripGroup.values().toSet()).map(PermissionStrip::shortName)
            }.getOrNull()
            handler.post {
                if (!isAdded) return@post
                strippableFound = names?.size
                updateSelection()
                view.text = when {
                    names == null -> getString(R.string.strip_declared_unreadable)
                    names.isEmpty() -> getString(R.string.strip_declared_none)
                    else -> getString(R.string.strip_declared, names.joinToString(", "))
                }
            }
        }.start()
    }

    /** "Erkannte Bausteine dieser App": Manifest + Code-Scan der installierten APK(s), im Hintergrund. */
    private fun detectTrackers() {
        val appContext = requireContext().applicationContext
        val pkg = packageName
        val view = root.findViewById<TextView>(R.id.stealthTrackerDetected)
        Thread {
            val names = runCatching {
                val ai = appContext.packageManager.getApplicationInfo(pkg, 0)
                val files = (listOfNotNull(ai.sourceDir) + ai.splitSourceDirs.orEmpty()).map(::File)
                val found = TrackerDisable.detectInManifest(ApkModifier.extractManifest(files.first())) +
                    TrackerCodeScan.scan(files, TrackerCatalog.probes)
                TrackerCatalog.sdks.map { it.name }.filter { it in found }
            }.getOrNull()
            handler.post {
                if (!isAdded) return@post
                trackersFound = names?.size
                updateSelection()
                view.text = when {
                    names == null -> getString(R.string.stealth_tracker_detected_unreadable)
                    names.isEmpty() -> getString(R.string.stealth_tracker_detected_none)
                    else -> getString(R.string.stealth_tracker_detected, names.joinToString(", "))
                }
            }
        }.start()
    }

    private fun readSpoofOptions(): DeviceSpoofOptions {
        val spoofBuild = root.findViewById<MaterialSwitch>(R.id.stealthSpoofBuildSwitch).isChecked
        val spoofAndroidId = root.findViewById<MaterialSwitch>(R.id.stealthSpoofAndroidIdSwitch).isChecked
        val spoofTelephony = root.findViewById<MaterialSwitch>(R.id.stealthSpoofTelephonySwitch).isChecked
        val modelInput = root.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.spoofModelInput)
        val manufacturerInput = root.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.spoofManufacturerInput)
        val fingerprintInput = root.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.spoofFingerprintInput)
        // Brand/Device/Product aus dem Fingerprint ableiten ("<brand>/<product>/<device>:...")
        // — so bleibt das Set konsistent, wenn der User ein Profil wählt oder editiert.
        val fingerprint = fingerprintInput.text?.toString()?.trim().orEmpty()
        val fpParts = fingerprint.split(":")
        val slashParts = fpParts.firstOrNull()?.split("/").orEmpty()
        return DeviceSpoofOptions(
            fakeModel = modelInput.text?.toString()?.trim().orEmpty(),
            fakeManufacturer = manufacturerInput.text?.toString()?.trim().orEmpty(),
            fakeFingerprint = fingerprint,
            fakeBrand = slashParts.getOrNull(0).orEmpty(),
            fakeDevice = slashParts.getOrNull(2).orEmpty(),
            spoofBuild = spoofBuild,
            spoofAndroidId = spoofAndroidId,
            spoofTelephony = spoofTelephony
        )
    }

    /** Füllt die drei Build-Spoof-Felder mit einem zufälligen Geräteprofil. */
    private fun fillRandomProfile() {
        val profile = DeviceProfiles.random()
        root.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.spoofModelInput)
            .setText(profile.model)
        root.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.spoofManufacturerInput)
            .setText(profile.manufacturer)
        root.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.spoofFingerprintInput)
            .setText(profile.fingerprint)
        Toast.makeText(
            requireContext(),
            "Profil: ${profile.model} (${profile.manufacturer})",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun stealthApply(removeLauncherIcon: Boolean, vaultCalc: Boolean) {
        val excludeRecents =
            root.findViewById<MaterialSwitch>(R.id.stealthExcludeFromRecentsSwitch).isChecked
        val secureSnapshot =
            root.findViewById<MaterialSwitch>(R.id.stealthSecureSnapshotSwitch).isChecked
        val requireVpn =
            root.findViewById<MaterialSwitch>(R.id.stealthRequireVpnSwitch).isChecked
        val spoofOptions = readSpoofOptions()
        val cloneSwitch = root.findViewById<MaterialSwitch>(R.id.stealthCloneSwitch).isChecked
        val clonePkgInput = root.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.stealthClonePkgInput)
        val trackerGroups = selectedTrackerGroups()
        val stripGroups = selectedStripGroups()
        if (!excludeRecents && !removeLauncherIcon && !secureSnapshot && !requireVpn && !vaultCalc && !spoofOptions.anyEnabled && !cloneSwitch &&
            trackerGroups.isEmpty() && stripGroups.isEmpty()
        ) {
            Toast.makeText(requireContext(), R.string.stealth_need_launcher, Toast.LENGTH_SHORT).show()
            return
        }
        // Paketname schon belegt? Vor dem langen Patch melden, nicht erst bei der Installation.
        val collision = cloneCollision()
        if (collision?.second == true) {
            updateCollisionHint()
            Toast.makeText(requireContext(), collision.first, Toast.LENGTH_LONG).show()
            return
        }
        // Vault-PIN validieren (falls aktiv): nur Ziffern, 4-10 Stellen
        var vaultPin: String? = null
        if (vaultCalc) {
            val pinInput = root.findViewById<com.google.android.material.textfield.TextInputEditText>(
                R.id.stealthVaultPinInput
            )
            val pin = pinInput.text?.toString()?.trim().orEmpty()
            if (pin.isEmpty()) {
                // Leer = Default-PIN "12345"
                vaultPin = null
            } else if (!pin.all { it.isDigit() } || pin.length < 4 || pin.length > 10) {
                Toast.makeText(requireContext(), R.string.stealth_vault_pin_invalid, Toast.LENGTH_LONG).show()
                return
            } else {
                vaultPin = pin
            }
        }
        // Clone-Paketnamen berechnen (Standard: <original>.stealth)
        // WICHTIG: Android-Paketnamen brauchen mindestens einen Punkt (2 Segmente).
        // Eingabe ohne Punkt ("test") -> "test.stealth" anhängen, sonst schlägt der
        // Installer mit "Installation fehlgeschlagen" fehl (realer User-Fall 08/2026).
        val cloneNewPkg: String? = cloneTargetPkg()
        // Clone-Label: eigener Name (Feld) > sprechender Teil des Paketnamens (test.stealth -> "test")
        // > Standard "<Original> (Kopie)" (unterscheidbar, kein doppeltes "FOSS Browser")
        val cloneLabel: String? = if (cloneSwitch) {
            val labelInput = root.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.stealthCloneLabelInput)
                .text?.toString()?.trim().orEmpty()
            val rawInput = clonePkgInput.text?.toString()?.trim().orEmpty()
            when {
                labelInput.isNotEmpty() -> labelInput
                rawInput.isNotEmpty() -> rawInput.substringBeforeLast('.', rawInput).ifBlank { rawInput }
                else -> {
                    val origLabel = try {
                        requireContext().packageManager.getApplicationInfo(packageName, 0).loadLabel(requireContext().packageManager).toString()
                    } catch (e: Exception) { null }
                    if (origLabel.isNullOrBlank()) null else getString(R.string.stealth_clone_label, origLabel)
                }
            }
        } else null
        // Bestaetigung: Neu-Signierung + ggf. automatische Deinstallation des Originals.
        // App-Bundles (Split-APKs, z.B. Google Maps) bekommen einen Zusatz-Hinweis —
        // der Klon kopiert alle Splits mit (realer User-Fall 08/2026: MISSING_SPLIT).
        val splitWarning = if (hasSplitApks()) getString(R.string.stealth_confirm_split_warning) else null
        val message = buildString {
            append(getString(if (cloneNewPkg != null) R.string.stealth_confirm_message_clone else R.string.stealth_confirm_message))
            if (splitWarning != null) append("\n\n").append(splitWarning)
            if (cloneNewPkg != null) append("\n\n").append(getString(R.string.stealth_clone_limits))
            if (collision != null) append("\n\n").append(collision.first)
            if (trackerGroups.isNotEmpty()) append("\n\n").append(getString(R.string.stealth_confirm_tracker))
            if (stripGroups.isNotEmpty()) {
                append("\n\n").append(getString(R.string.stealth_confirm_strip))
                // Ohne Klon ersetzt die gepatchte App das Original (Daten weg) - Offline/Standort-Verlust inklusive
                if (cloneNewPkg == null) append("\n").append(getString(R.string.stealth_confirm_strip_no_clone))
            }
            append("\n\n").append(getString(R.string.stealth_beta_notice))
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.stealth_confirm_title)
            .setMessage(message)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.stealth_confirm_ok) { _, _ ->
                runStealth(excludeRecents, removeLauncherIcon, secureSnapshot, requireVpn, vaultCalc, vaultPin, spoofOptions, cloneNewPkg, cloneLabel, trackerGroups, stripGroups)
            }
            .show()
    }

    /** true, wenn die Ziel-App aus mehreren APKs besteht (App-Bundle, Split-APKs). */
    private fun hasSplitApks(): Boolean = runCatching {
        !requireContext().packageManager.getApplicationInfo(packageName, 0).splitNames.isNullOrEmpty()
    }.getOrDefault(false)

    private fun runStealth(
        excludeRecents: Boolean,
        removeLauncherIcon: Boolean,
        secureSnapshot: Boolean,
        requireVpn: Boolean,
        vaultCalc: Boolean,
        vaultPin: String?,
        spoofOptions: DeviceSpoofOptions = DeviceSpoofOptions(),
        cloneNewPkg: String? = null,
        cloneLabel: String? = null,
        trackerGroups: Set<TrackerGroup> = emptySet(),
        stripGroups: Set<StripGroup> = emptySet()
    ) {
        if (backend is NoopBackend) {
            Toast.makeText(requireContext(), R.string.status_no_permission, Toast.LENGTH_LONG).show()
            return
        }
        // Notification-Berechtigung (Android 13+): OHNE sie ist die
        // Fortschritts-Benachrichtigung im Shade versteckt. Der Schalter in den
        // Einstellungen existiert erst dank Manifest-Eintrag POST_NOTIFICATIONS
        // (realer User-Fall 08/2026) — hier aktiv nachfragen; der Patch laeuft
        // trotzdem weiter (Fortschritt im Dialog).
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                requireActivity(),
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQ_NOTIF
            )
        }
        // Zustand fuer den Ergebnis-Pfad merken (Vault-Konfiguration nach Erfolg)
        pendingVault = vaultCalc
        pendingVaultPin = vaultPin
        pendingClonePkg = cloneNewPkg
        pendingRestore = false
        // Patch im Foreground-Service starten: laeuft auch weiter, wenn der
        // User zu einer anderen App wechselt (OxygenOS-Freezer, Hintergrund-Cpuset)
        val intent = Intent(requireContext(), StealthPatchService::class.java).apply {
            action = StealthPatchService.ACTION_PATCH
            putExtra(StealthPatchService.EXTRA_PACKAGE, packageName)
            putExtra(StealthPatchService.EXTRA_EXCLUDE_RECENTS, excludeRecents)
            putExtra(StealthPatchService.EXTRA_REMOVE_ICON, removeLauncherIcon)
            putExtra(StealthPatchService.EXTRA_SECURE_SNAPSHOT, secureSnapshot)
            putExtra(StealthPatchService.EXTRA_REQUIRE_VPN, requireVpn)
            putExtra(StealthPatchService.EXTRA_VAULT, vaultCalc)
            cloneNewPkg?.let { putExtra(StealthPatchService.EXTRA_CLONE_PKG, it) }
            cloneLabel?.let { putExtra(StealthPatchService.EXTRA_CLONE_LABEL, it) }
            if (trackerGroups.isNotEmpty()) {
                putExtra(StealthPatchService.EXTRA_TRACKER_GROUPS, trackerGroups.map { it.name }.toTypedArray())
            }
            if (stripGroups.isNotEmpty()) {
                putExtra(StealthPatchService.EXTRA_STRIP_GROUPS, stripGroups.map { it.name }.toTypedArray())
            }
            spoofOptions.putInto(this)
        }
        ContextCompat.startForegroundService(requireContext(), intent)
        showProgressDialog()
    }

    // ------------------------------------------------------------------
    // Fortschrittsdialog (Progress-Circle + Phasentext + Prozent) + Ergebnis
    // ------------------------------------------------------------------

    private fun showProgressDialog() {
        dismissProgressDialog()
        // Solange der Patch-Dialog sichtbar ist, bleibt die App Vordergrund
        // (top-app cpuset + volle CPU-Takte — auf OxygenOS der zuverlaessigste
        // Boost; Qwen-Empfehlung 08/2026). Screen an, bis der Patch fertig ist.
        requireActivity().window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val view = layoutInflater.inflate(R.layout.dialog_progress, null)
        // View direkt merken: dialog.findViewById(android.R.id.custom) liefert
        // bei MaterialAlertDialogBuilder NULL (realer Bug 08/2026, E2E)!
        progressDialogView = view
        progressDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.stealth_working)
            .setView(view)
            .setCancelable(false)
            .show()
    }

    private fun updateProgressDialog(phase: StealthPhase, percent: Int?) {
        val dialog = progressDialog
        if (dialog == null) return
        if (!dialog.isShowing) return
        val view = progressDialogView ?: return
        val text = view.findViewById<TextView>(R.id.progressText)
        val pctView = view.findViewById<TextView>(R.id.progressPercent)
        val ring = view.findViewById<CircularProgressIndicator>(R.id.progressRing)
        text.text = StealthPatchService.phaseText(requireContext(), phase)
        // GESAMT-Fortschritt (ueber alle Phasen gewichtet) IN den Ring schreiben
        val overall = StealthPatchService.overallPercent(phase, percent)
        if (overall != null) {
            pctView.text = getString(R.string.stealth_progress_percent, overall)
            pctView.visibility = View.VISIBLE
            ring.isIndeterminate = false
            ring.setProgressCompat(overall, true)
        } else {
            // Unbestimmte Phase (z.B. Signieren): Ring dreht, kein % im Kreis
            pctView.text = ""
            pctView.visibility = View.VISIBLE
            ring.isIndeterminate = true
        }
    }

    private fun dismissProgressDialog() {
        progressDialog?.takeIf { it.isShowing }?.dismiss()
        progressDialog = null
        progressDialogView = null
        requireActivity().window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Erfolgs-/Fehlerdialog statt Toast (Toast ist zu kurz zum Lesen). */
    private fun showResultDialog(success: Boolean, message: String) {
        val title =
            if (success) R.string.stealth_dialog_success_title else R.string.stealth_dialog_error_title
        // Beta-/Signatur-Hinweis auch im Ergebnis (nicht beim Wiederherstellen)
        val text = if (pendingRestore) message else message + "\n\n" + getString(R.string.stealth_beta_notice)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton(R.string.btn_ok, null)
            .show()
    }

    private fun handlePatchResult(res: PatchResult) {
        // Progress-Dialog zuerst schliessen, sonst haengt er unter dem
        // Ergebnisdialog sichtbar im Baum (realer Bug 08/2026, E2E).
        dismissProgressDialog()
        // Klon merken (auch bei Startprobe-Absturz: er IST installiert). Die Kollisionspruefung liess nur
        // "nicht installiert" oder "frueherer Klon von uns" durch, also gehoert er jetzt uns.
        pendingClonePkg?.let { clone ->
            if (!pendingRestore && isInstalled(clone)) {
                requireContext().getSharedPreferences("clones", android.content.Context.MODE_PRIVATE)
                    .edit().putBoolean(clone, true).apply()
            }
        }
        // Der Patch legt original.apk erst an: beim ersten Patch war das Feld noch null und der Vault-Schritt fiel still aus
        originalApkFile = resolveOriginalApkFile()
        if (!res.success) {
            // Nach einem Fehler (auch Startprobe-Absturz) muss der Rueckweg offen bleiben
            setRestoreAvailable(originalApkFile != null)
        }
        if (res.success) {
            markStealth(!pendingRestore)
            setRestoreAvailable(!pendingRestore)
            // Vault: Ziel-Component + PIN im eingebauten Rechner merken, Rechner-Icon einschalten
            if (!pendingRestore && pendingVault) {
                val original = originalApkFile
                if (original != null && original.exists()) {
                    val pm = requireContext().packageManager
                    when (val t = VaultStore.resolveTarget(ApkModifier.extractManifest(original), pendingClonePkg) { p, c -> VaultStore.launchable(pm, p, c) }) {
                        is VaultStore.Target.NotLaunchable -> {
                            // Kaputtes Ziel nicht speichern: Rechner-Icon bleibt aus, Tippen wuerde nur den Rechner schliessen
                            showResultDialog(false, res.message + "\n\n" +
                                getString(R.string.stealth_vault_not_launchable, "${t.pkg}/${t.cls}"))
                            return
                        }
                        is VaultStore.Target.Ok -> {
                            VaultStore.add(requireContext(), t.pkg, t.cls, pendingVaultPin)
                            Toast.makeText(requireContext(), R.string.stealth_vault_added, Toast.LENGTH_LONG).show()
                        }
                        VaultStore.Target.NoLauncher -> Toast.makeText(
                            requireContext(),
                            R.string.stealth_vault_no_launcher,
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
            showResultDialog(true, res.message)
        } else {
            showResultDialog(false, res.message)
        }
    }

    /** Merkt sich gestealthte Pakete (Liste zeigt sie weiterhin an). */
    private fun markStealth(stealthy: Boolean) {
        requireContext().getSharedPreferences("stealth", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(packageName, stealthy).apply()
        (activity as? AppDetailActivity)?.setTabActive(AppDetailActivity.TAB_STEALTH, stealthy)
    }

    /** Restore deinstalliert bei Signaturkonflikt die gepatchte App (pm uninstall ohne -k) -> erst nachfragen. */
    private fun confirmRestore() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.restore_confirm_title)
            .setMessage(R.string.restore_confirm_message)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.stealth_restore) { _, _ -> stealthRestore() }
            .show()
    }

    private fun stealthRestore() {
        if (backend is NoopBackend) {
            Toast.makeText(requireContext(), R.string.status_no_permission, Toast.LENGTH_LONG).show()
            return
        }
        pendingRestore = true
        pendingVault = false
        val intent = Intent(requireContext(), StealthPatchService::class.java).apply {
            action = StealthPatchService.ACTION_RESTORE
            putExtra(StealthPatchService.EXTRA_PACKAGE, packageName)
        }
        ContextCompat.startForegroundService(requireContext(), intent)
        showProgressDialog()
    }
}
