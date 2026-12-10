package de.minipc.appopsshizuku

import android.content.ContentResolver
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.util.Log
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import de.minipc.appopsshizuku.appops.ApkInput
import de.minipc.appopsshizuku.appops.DesignSettings
import de.minipc.appopsshizuku.appops.TrackerCodeScan
import de.minipc.appopsshizuku.appops.TrackerDatabase
import de.minipc.appopsshizuku.ui.lifecycleExecutor
import de.minipc.appopsshizuku.ui.lifecycleHandler
import java.io.File
import java.io.IOException

/**
 * APK pruefen: Welche Tracker stecken in einer APK-Datei (oder einem `.apks`/`.xapk`/`.apkm`-Bundle), BEVOR sie
 * installiert wird? Die Datei wird nur gelesen - Manifest ueber den PackageManager, Code ueber [TrackerCodeScan] -
 * und nichts wird installiert oder ausgefuehrt. Gleiche Tracker-Datenbank wie der Netz-Reiter. Die Kopie im
 * Cache-Ordner bleibt nur so lange, wie die Seite offen ist (fuer die erweiterte Suche auf Knopfdruck), und wird
 * beim Verlassen, bei einer neuen Datei und bei Fehlern geloescht.
 */
class ApkScanActivity : AppCompatActivity() {

    private companion object {
        const val LOG_TAG = "ApkScan"
        const val WORK_DIR = "apkcheck"
        const val AD_ID = "com.google.android.gms.permission.AD_ID"
    }

    private val handler = lifecycleHandler()
    private val executor = lifecycleExecutor()

    private lateinit var pickButton: MaterialButton
    private lateinit var progress: View
    private lateinit var status: TextView
    private lateinit var info: TextView
    private lateinit var perms: TextView
    private lateinit var trackers: ViewGroup
    private lateinit var diagHint: View
    private lateinit var discoverButton: MaterialButton
    private lateinit var discoverHint: View
    private lateinit var discoveryList: ViewGroup

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) start(uri)
    }

    /** Alles, was die Pruefung ueber die Datei weiss; waechst waehrend des Laufs (erst Manifest, dann Code). */
    private class Report(
        val db: TrackerDatabase,
        val manifest: Set<String>,
        val infoText: String,
        val permsText: String?,
        val code: TrackerCodeScan.Result?,
        val codeMb: Long?,
        val isSelf: Boolean
    )

    private var report: Report? = null
    private var busy = false

    /** Arbeitsordner der geprueften Datei und was die erweiterte Suche daraus braucht. */
    @Volatile private var workDir: File? = null
    private var apks: List<File> = emptyList()
    private var facts: DiscoveryFacts? = null
    private var discovery: DiscoveryOutcome? = null
    private var discoveryRunningMb: Long? = null
    private var discoveryFailed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        DesignSettings.applyDynamicColorsIfEnabled(this)
        setContentView(R.layout.activity_apk_scan)
        de.minipc.appopsshizuku.ui.SpaceScreen.apply(this)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootLayout)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }
        setSupportActionBar(findViewById<MaterialToolbar>(R.id.toolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        pickButton = findViewById(R.id.apkPick)
        progress = findViewById(R.id.apkProgress)
        status = findViewById(R.id.apkStatus)
        info = findViewById(R.id.apkInfo)
        perms = findViewById(R.id.apkPerms)
        trackers = findViewById(R.id.apkTrackers)
        diagHint = findViewById(R.id.apkDiagHint)
        discoverButton = findViewById(R.id.apkDiscoverButton)
        discoverHint = findViewById(R.id.apkDiscoverHint)
        discoveryList = findViewById(R.id.apkDiscovery)
        discoverButton.setOnClickListener { startDiscovery() }
        pickButton.setOnClickListener { if (!busy) picker.launch(arrayOf("*/*")) }
        cleanWorkDir()
        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    /** "Teilen -> APK pruefen" aus einem Dateimanager. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND || busy) return
        val uri = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        }
        // Nur einmal pro Intent, auch nach Drehen/Neustart der Activity
        intent.action = null
        if (uri != null) start(uri)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun workRoot() = File(cacheDir, WORK_DIR)

    private fun cleanWorkDir() {
        // Reste eines frueheren, abgebrochenen Laufs
        executor.execute { runCatching { workRoot().deleteRecursively() } }
    }

    override fun onDestroy() {
        // Beim Drehen bleibt die Activity (configChanges); nur beim Verlassen wird die Kopie geloescht.
        if (isFinishing) {
            val dir = workDir
            if (dir != null) Thread { runCatching { dir.deleteRecursively() } }.start()
        }
        super.onDestroy()
    }

    private fun setBusy(on: Boolean, message: String? = null) {
        busy = on
        pickButton.isEnabled = !on
        progress.visibility = if (on) View.VISIBLE else View.GONE
        status.visibility = if (message != null) View.VISIBLE else View.GONE
        status.text = message.orEmpty()
    }

    private fun start(uri: Uri) {
        if (busy || discoveryRunningMb != null) return
        // Die Activity ist fuer "Teilen" exportiert: ein file://-Verweis wuerde mit den Rechten DIESER App
        // gelesen (auch ihre privaten Dateien). Nur Inhalte ueber einen ContentProvider annehmen.
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            setBusy(false, getString(R.string.apk_check_error))
            return
        }
        report = null
        discovery = null
        discoveryFailed = false
        render()
        setBusy(true, getString(R.string.apk_check_reading))
        executor.execute {
            runCatching { workDir?.deleteRecursively() }
            val dir = File(workRoot(), System.nanoTime().toString())
            workDir = dir
            try {
                dir.mkdirs()
                val src = File(dir, "input.bin")
                val bytes = contentResolver.openInputStream(uri)?.use { ApkInput.copyLimited(it, src) }
                    ?: throw IOException("Datei nicht lesbar")
                val displayName = queryName(uri)
                val prepared = ApkInput.prepare(src, File(dir, "parts"))
                val db = TrackerData.get(applicationContext)
                val pm = packageManager
                var archive: PackageInfo? = null
                var label: String? = null
                for (apk in prepared.apks) {
                    val i = archiveInfo(pm, apk.path) ?: continue
                    archive = i
                    label = runCatching {
                        i.applicationInfo?.let { ai ->
                            ai.sourceDir = apk.path
                            ai.publicSourceDir = apk.path
                            ai.loadLabel(pm).toString()
                        }
                    }.getOrNull()
                    break
                }
                val manifest = archive?.let { db.matchComponents(it.componentNames()) }.orEmpty()
                val infoText = buildInfo(archive, label ?: displayName, bytes, prepared)
                val permsText = archive?.let { permsText(pm, it) }
                val mb = prepared.apks.sumOf { it.length() } / (1024 * 1024)
                val discoveryFacts = DiscoveryFacts(
                    archive?.packageName.orEmpty(), archive?.backgroundComponentNames().orEmpty(), archive?.metaDataKeys().orEmpty()
                )
                handler.post {
                    apks = prepared.apks
                    facts = discoveryFacts
                    showReport(Report(db, manifest, infoText, permsText, null, mb, archive?.packageName == packageName))
                }

                val t0 = System.nanoTime()
                val result = TrackerCodeScan.scanWithInfo(prepared.apks, db.matcher) { Log.w(LOG_TAG, it) }
                Log.i(LOG_TAG, "${(System.nanoTime() - t0) / 1_000_000} ms, ${prepared.apks.size} APK, gefunden=${result.found}")
                handler.post {
                    showReport(Report(db, manifest, infoText, permsText, result, null, archive?.packageName == packageName))
                    setBusy(false, if (archive == null) getString(R.string.apk_check_no_manifest) else null)
                }
            } catch (e: ApkInput.TooBig) {
                fail(getString(R.string.apk_check_too_big, e.limitBytes / (1024 * 1024)))
            } catch (e: IOException) {
                Log.w(LOG_TAG, "nicht lesbar: ${e.message}")
                fail(getString(R.string.apk_check_error))
            } catch (e: SecurityException) {
                Log.w(LOG_TAG, "kein Zugriff: ${e.message}")
                fail(getString(R.string.apk_check_error))
            } catch (e: RuntimeException) { // kaputte Dateien duerfen die Pruefung nie haengen lassen
                Log.w(LOG_TAG, "unerwartet: $e")
                fail(getString(R.string.apk_check_error))
            }
        }
    }

    /** Erweiterte Suche auf Knopfdruck; braucht die Arbeitskopie, die deshalb stehen bleibt. */
    private fun startDiscovery() {
        val r = report
        val f = facts
        if (r == null || f == null || busy || discoveryRunningMb != null) return
        val files = apks
        discoveryRunningMb = files.sumOf { it.length() } / (1024 * 1024)
        discoveryFailed = false
        render(revealDiscovery = true)
        executor.execute {
            val outcome = runCatching { DiscoveryRunner.run(r.db, files, f) { Log.w(LOG_TAG, it) } }
                .onFailure { Log.w(LOG_TAG, "erweiterte Suche: $it") }.getOrNull()
            handler.post {
                discovery = outcome
                discoveryFailed = outcome == null
                discoveryRunningMb = null
                render(revealDiscovery = true)
            }
        }
    }

    private fun fail(message: String) {
        val dir = workDir
        if (dir != null) runCatching { dir.deleteRecursively() }
        handler.post {
            apks = emptyList()
            facts = null
            report = null
            render()
            setBusy(false, message)
        }
    }

    private fun showReport(r: Report) {
        report = r
        render()
    }

    private fun render(revealDiscovery: Boolean = false) {
        val r = report
        info.visibility = if (r != null) View.VISIBLE else View.GONE
        perms.visibility = if (r?.permsText != null) View.VISIBLE else View.GONE
        diagHint.visibility = if (r != null) View.VISIBLE else View.GONE
        val canDiscover = r?.code != null
        discoverButton.visibility = if (canDiscover) View.VISIBLE else View.GONE
        discoverHint.visibility = if (canDiscover) View.VISIBLE else View.GONE
        discoverButton.isEnabled = discoveryRunningMb == null
        pickButton.isEnabled = !busy && discoveryRunningMb == null
        if (r == null) {
            trackers.removeAllViews()
            discoveryList.removeAllViews()
            return
        }
        DiscoveryView.render(this, layoutInflater, discoveryList, discovery, discoveryRunningMb, discoveryFailed, revealDiscovery)
        info.text = r.infoText
        perms.text = r.permsText
        TrackerReportView.render(this, layoutInflater, trackers, r.db, r.manifest, r.code, r.codeMb, r.isSelf)
    }

    private fun queryName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    private fun archiveInfo(pm: PackageManager, path: String): PackageInfo? {
        val flags = COMPONENT_FLAGS or PackageManager.GET_PERMISSIONS
        return runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(path, flags)
            }
        }.getOrNull()
    }

    private fun buildInfo(archive: PackageInfo?, label: String?, bytes: Long, prepared: ApkInput.Prepared): String {
        val size = Formatter.formatFileSize(this, bytes)
        val head = if (archive == null) {
            label.orEmpty() + "\n" + size
        } else {
            @Suppress("DEPRECATION")
            val code = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else archive.versionCode.toLong()
            getString(
                R.string.apk_check_info, label ?: archive.packageName, archive.packageName,
                "${archive.versionName ?: "?"} ($code)", size
            )
        }
        return if (prepared.bundle) head + "\n" + getString(R.string.apk_check_bundle, prepared.apks.size) else head
    }

    /** "Angefordert: N, davon sensibel: M" plus die Namen; null = keine Berechtigungen. */
    private fun permsText(pm: PackageManager, archive: PackageInfo): String? {
        val requested = archive.requestedPermissions?.toList().orEmpty()
        if (requested.isEmpty()) return null
        val sensitive = requested.filter { name ->
            runCatching {
                @Suppress("DEPRECATION")
                (pm.getPermissionInfo(name, 0).protectionLevel and PermissionInfo.PROTECTION_MASK_BASE) ==
                    PermissionInfo.PROTECTION_DANGEROUS
            }.getOrDefault(false)
        }
        val sb = StringBuilder(getString(R.string.apk_check_perms, requested.size, sensitive.size))
        if (sensitive.isNotEmpty()) sb.append("\n").append(sensitive.joinToString(", ") { it.substringAfterLast('.') })
        if (AD_ID in requested) sb.append("\n").append(getString(R.string.apk_check_ad_id))
        return sb.toString()
    }
}
