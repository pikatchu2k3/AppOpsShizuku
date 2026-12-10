package de.minipc.appopsshizuku

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.Chip
import com.google.android.material.progressindicator.LinearProgressIndicator
import de.minipc.appopsshizuku.appops.DesignSettings
import de.minipc.appopsshizuku.shizuku.NoopBackend
import de.minipc.appopsshizuku.shizuku.ShellBackend
import de.minipc.appopsshizuku.shizuku.ShizukuBackend
import de.minipc.appopsshizuku.shizuku.isFailure
import de.minipc.appopsshizuku.ui.ComponentListItem
import de.minipc.appopsshizuku.ui.ComponentsAdapter
import de.minipc.appopsshizuku.ui.lifecycleExecutor
import de.minipc.appopsshizuku.ui.lifecycleHandler

/**
 * Komponenten einer App (Launcher-Activities, Activities, Receiver mit Autostart-Markierung, Widgets) als
 * eigener Bildschirm. Frueher stand die Liste am Ende des Reiters "Verhalten" - in einer ScrollView ohne
 * Recycling, bei grossen Apps mit Hunderten Zeilen. Hier: volle Hoehe, echtes Recycling, Suche und Filter.
 * Geoeffnet aus "Verhalten -> Komponenten".
 */
class ComponentsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PACKAGE = "pkg"
        private const val BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED"
        private const val APPWIDGET_META = "android.appwidget.provider"
        private const val TAG = "ComponentsActivity"

        /** Zahl der Komponenten und davon deaktivierte, ohne die Liste aufzubauen (fuer die Karte in "Verhalten"). */
        fun count(pm: PackageManager, pkg: String): Pair<Int, Int>? = runCatching {
            val info = pm.getPackageInfoCompat(
                pkg,
                PackageManager.GET_ACTIVITIES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or
                    PackageManager.MATCH_DISABLED_COMPONENTS
            )
            val all = info.activities.orEmpty().toList() + info.receivers.orEmpty() +
                info.providers.orEmpty().filter { it.metaData?.containsKey(APPWIDGET_META) == true }
            val disabled = all.count { !isEnabled(pm, it) }
            all.size to disabled
        }.getOrNull()

        private fun isEnabled(pm: PackageManager, ci: ComponentInfo): Boolean =
            when (pm.getComponentEnabledSetting(ComponentName(ci.packageName, ci.name))) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER -> false
                else -> ci.enabled // DEFAULT -> Manifest-Zustand
            }
    }

    private val handler = lifecycleHandler()
    private val executor = lifecycleExecutor()
    private lateinit var backend: ShellBackend
    private lateinit var packageName: String
    private val adapter = ComponentsAdapter()

    /** Vollstaendige Liste (ungefiltert); gefiltert wird bei jeder Eingabe neu. */
    private var allItems: List<ComponentListItem> = emptyList()
    private var query = ""
    private var onlyDisabled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        DesignSettings.applyDynamicColorsIfEnabled(this)
        setContentView(R.layout.activity_components)
        de.minipc.appopsshizuku.ui.SpaceScreen.apply(this)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootLayout)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }
        setSupportActionBar(findViewById<MaterialToolbar>(R.id.toolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        packageName = intent.getStringExtra(EXTRA_PACKAGE) ?: run { finish(); return }
        supportActionBar?.subtitle = runCatching {
            packageManager.getApplicationInfo(packageName, 0).loadLabel(packageManager)
        }.getOrDefault(packageName)

        backend = runCatching {
            ShizukuBackend().takeIf { it.isAvailable() && it.hasPermission() }
        }.getOrNull() ?: NoopBackend()

        findViewById<RecyclerView>(R.id.componentsList).apply {
            layoutManager = LinearLayoutManager(this@ComponentsActivity)
            adapter = this@ComponentsActivity.adapter
        }
        findViewById<EditText>(R.id.componentsSearch).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty().trim()
                applyFilter()
            }
        })
        findViewById<Chip>(R.id.componentsOnlyDisabled).setOnCheckedChangeListener { _, checked ->
            onlyDisabled = checked
            applyFilter()
        }
        reload(showProgress = true)
    }

    override fun onDestroy() { executor.shutdown(); super.onDestroy() }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }

    private fun reload(showProgress: Boolean = false) {
        if (showProgress) findViewById<LinearProgressIndicator>(R.id.loadingBar).visibility = View.VISIBLE
        executor.execute {
            val items = buildComponentItems()
            handler.post {
                findViewById<LinearProgressIndicator>(R.id.loadingBar).visibility = View.GONE
                allItems = items
                applyFilter()
            }
        }
    }

    /**
     * Suche (Name oder voller Komponentenname) und "nur deaktivierte". Abschnitte ohne Treffer verschwinden
     * samt Kopf; "Alle aktivieren/deaktivieren" wirkt dann nur auf die sichtbaren Treffer.
     */
    private fun applyFilter() {
        val q = query.lowercase()
        val out = mutableListOf<ComponentListItem>()
        var header: ComponentListItem.SectionHeader? = null
        var section = mutableListOf<ComponentListItem.ComponentItem>()
        var total = 0
        var disabled = 0
        fun flush() {
            val h = header ?: return
            if (section.isNotEmpty()) {
                out += h.copy(components = section.map { c -> c.componentName })
                out += section
            }
        }
        for (item in allItems) {
            when (item) {
                is ComponentListItem.SectionHeader -> {
                    flush(); header = item; section = mutableListOf()
                }
                is ComponentListItem.ComponentItem -> {
                    total++
                    if (!item.enabled) disabled++
                    val matches = (q.isEmpty() || item.label.lowercase().contains(q) ||
                        item.componentName.lowercase().contains(q)) && (!onlyDisabled || !item.enabled)
                    if (matches) section += item
                }
            }
        }
        flush()
        adapter.submitList(out)
        findViewById<TextView>(R.id.componentsCount).text = getString(R.string.components_count, total, disabled)
        findViewById<View>(R.id.componentsEmpty).visibility =
            if (out.isEmpty() && allItems.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun buildComponentItems(): List<ComponentListItem> {
        val pm = packageManager
        val info = try {
            // MATCH_DISABLED_COMPONENTS: bereits deaktivierte Komponenten muessen in der Liste bleiben
            pm.getPackageInfoCompat(
                packageName,
                PackageManager.GET_ACTIVITIES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or
                    PackageManager.MATCH_DISABLED_COMPONENTS
            )
        } catch (e: PackageManager.NameNotFoundException) {
            return emptyList()
        }
        val items = mutableListOf<ComponentListItem>()
        fun addSection(title: Int, section: List<ComponentListItem.ComponentItem>) {
            if (section.isEmpty()) return
            items.add(
                ComponentListItem.SectionHeader(
                    title = getString(title),
                    components = section.map { it.componentName },
                    onToggleAll = ::toggleComponents
                )
            )
            items.addAll(section)
        }

        // Launcher-Activities (Icon ausblenden)
        val launcher = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_DISABLED_COMPONENTS
        ).filter { it.activityInfo.packageName == packageName }.map { it.activityInfo }
        addSection(R.string.components_launcher, launcher.map { toItem(it, isActivity = true, isLauncher = true) })

        // Weitere Activities
        val launcherNames = launcher.map { it.name }.toSet()
        addSection(
            R.string.components_activities,
            info.activities.orEmpty().filter { it.name !in launcherNames }.map { toItem(it, isActivity = true) }
        )

        // Receiver (Autostart-Markierung)
        val bootReceivers = findBootReceivers()
        addSection(
            R.string.components_receivers,
            info.receivers.orEmpty().map { toItem(it, isActivity = false, hasBoot = it.name in bootReceivers) }
        )

        // AppWidget-Provider
        addSection(
            R.string.components_widgets,
            info.providers.orEmpty().filter { it.metaData?.containsKey(APPWIDGET_META) == true }
                .map { toItem(it, isActivity = false) }
        )
        return items
    }

    private fun findBootReceivers(): Set<String> = try {
        packageManager.queryBroadcastReceivers(Intent(BOOT_COMPLETED).setPackage(packageName), 0)
            .map { it.activityInfo.name }.toSet()
    } catch (e: Exception) {
        emptySet()
    }

    private fun toItem(
        ci: ComponentInfo,
        isActivity: Boolean,
        isLauncher: Boolean = false,
        hasBoot: Boolean = false
    ): ComponentListItem.ComponentItem {
        val parts = mutableListOf<String>()
        if (isLauncher) parts.add(getString(R.string.components_launcher))
        if (!ci.exported) parts.add(getString(R.string.components_not_exported))
        if (isActivity) parts.add(getString(R.string.components_start))
        return ComponentListItem.ComponentItem(
            componentName = ComponentName(ci.packageName, ci.name).flattenToShortString(),
            label = ci.name.substringAfterLast('.'),
            subtitle = parts.joinToString(" · "),
            enabled = isEnabled(packageManager, ci),
            isActivity = isActivity,
            hasBootReceiver = hasBoot,
            isExported = ci.exported,
            onToggle = ::toggleComponent,
            onStart = ::startComponent
        )
    }

    private fun toggleComponent(component: String, enable: Boolean) = toggleComponents(listOf(component), enable)

    /** Aktiviert/deaktiviert Komponenten nacheinander; danach wird die Liste frisch gelesen (nie angenommen). */
    private fun toggleComponents(components: List<String>, enable: Boolean) {
        if (components.isEmpty()) return
        executor.execute {
            var failed = false
            var lastError = ""
            for (component in components) {
                val res = if (enable) backend.exec("pm", "enable", "--user", "0", component)
                else backend.exec("pm", "disable-user", "--user", "0", component)
                if (res.isFailure()) {
                    failed = true
                    lastError = res.stderr + res.stdout
                }
            }
            handler.post {
                if (failed) {
                    Toast.makeText(
                        this,
                        if (backend is NoopBackend) R.string.error_operation_failed
                        else R.string.components_no_component_permission,
                        Toast.LENGTH_LONG
                    ).show()
                    ErrorLog.w(TAG, "toggleComponents($enable) Fehler: $lastError")
                }
                reload()
            }
        }
    }

    private fun startComponent(component: String) {
        executor.execute {
            // 0x10800000 = FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS -> nicht im Verlauf
            val res = backend.exec("am", "start", "-n", component, "-f", "0x10800000")
            handler.post {
                if (res.exitCode != 0) Toast.makeText(this, R.string.error_start_activity, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
