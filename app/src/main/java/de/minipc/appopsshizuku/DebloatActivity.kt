package de.minipc.appopsshizuku

import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.CircularProgressIndicator
import de.minipc.appopsshizuku.appops.Debloat
import de.minipc.appopsshizuku.appops.DebloatCandidate
import de.minipc.appopsshizuku.appops.DebloatLevel
import de.minipc.appopsshizuku.appops.DebloatList
import de.minipc.appopsshizuku.appops.DebloatOrigin
import de.minipc.appopsshizuku.appops.DebloatSelection
import de.minipc.appopsshizuku.appops.DebloatTemplate
import de.minipc.appopsshizuku.appops.DebloatTemplateStore
import de.minipc.appopsshizuku.appops.DebloatTemplates
import de.minipc.appopsshizuku.appops.DesignSettings
import de.minipc.appopsshizuku.shizuku.NoopBackend
import de.minipc.appopsshizuku.shizuku.ShellBackend
import de.minipc.appopsshizuku.shizuku.ShizukuBackend
import de.minipc.appopsshizuku.ui.lifecycleExecutor
import de.minipc.appopsshizuku.ui.lifecycleHandler
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Debloat: vorinstallierte Apps gruppenweise deaktivieren, nach Stufen der UAD-ng-Liste (empfohlen /
 * fortgeschritten / Experte / unsicher). Jede App ist einzeln an- und abwaehlbar, die Gruppen-Schalter
 * wirken nur auf das Sichtbare. Es wird nur deaktiviert, nie deinstalliert ([DebloatManager]).
 *
 * Grundsatz: was du siehst, wird angewendet. Eine ausgeblendete Auswahl (Quellen-Filter, "unsichere
 * anzeigen" aus) zaehlt nie mit.
 */
class DebloatActivity : AppCompatActivity() {

    private sealed class Row {
        data class Header(val level: DebloatLevel, val items: List<DebloatCandidate>) : Row()
        data class App(val c: DebloatCandidate) : Row()
    }

    private val handler = lifecycleHandler()
    private val executor = lifecycleExecutor()
    private lateinit var backend: ShellBackend
    private val shizukuOn: Boolean get() = backend !is NoopBackend

    private var list: DebloatList? = null
    private var candidates: List<DebloatCandidate> = emptyList()
    private var enabledPkgs: Set<String> = emptySet()
    private var labels: Map<String, String> = emptyMap()
    private var selection = DebloatSelection(emptyList())

    /** null = alle Quellen. */
    private var originFilter: Set<DebloatOrigin>? = null
    private var originFilterIndex = 0
    private var showUnsafe = false
    private val collapsed = mutableSetOf(DebloatLevel.ADVANCED, DebloatLevel.EXPERT, DebloatLevel.UNSAFE)
    private val expandedDesc = mutableSetOf<String>()

    private var rows: List<Row> = emptyList()
    private var effective: List<DebloatCandidate> = emptyList()
    private var effectivePkgs: Set<String> = emptySet()
    private var busy = false
    private val adapter = Adapter()

    private lateinit var applyButton: MaterialButton
    private lateinit var countView: TextView
    private lateinit var loadingView: View
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        DesignSettings.applyDynamicColorsIfEnabled(this)
        setContentView(R.layout.activity_debloat)
        de.minipc.appopsshizuku.ui.SpaceScreen.apply(this)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootLayout)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }
        setSupportActionBar(findViewById<MaterialToolbar>(R.id.toolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        backend = runCatching {
            ShizukuBackend().takeIf { it.isAvailable() && it.hasPermission() }
        }.getOrNull() ?: NoopBackend()

        applyButton = findViewById(R.id.debloatApply)
        countView = findViewById(R.id.debloatSelectedCount)
        loadingView = findViewById(R.id.debloatLoading)
        emptyView = findViewById(R.id.debloatEmpty)
        findViewById<View>(R.id.debloatBanner).visibility = if (shizukuOn) View.GONE else View.VISIBLE
        findViewById<RecyclerView>(R.id.debloatList).apply {
            layoutManager = LinearLayoutManager(this@DebloatActivity)
            adapter = this@DebloatActivity.adapter
            (itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        }
        applyButton.setOnClickListener { onApply() }
        updateBar()
        load(keepSelection = false)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.debloat_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.debloatMenuShowUnsafe)?.isChecked = showUnsafe
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (busy && item.itemId != android.R.id.home) return true
        when (item.itemId) {
            android.R.id.home -> finish()
            R.id.debloatMenuFilter -> chooseOriginFilter()
            R.id.debloatMenuShowUnsafe -> setShowUnsafe(!showUnsafe)
            R.id.debloatMenuPresetRecommended -> preset(setOf(DebloatLevel.RECOMMENDED))
            R.id.debloatMenuPresetAdvanced -> preset(setOf(DebloatLevel.RECOMMENDED, DebloatLevel.ADVANCED))
            R.id.debloatMenuPresetNone -> { selection.clear(); refresh() }
            R.id.debloatMenuTemplateSave -> saveTemplate()
            R.id.debloatMenuTemplateLoad -> loadTemplate()
            R.id.debloatMenuRestore -> showRestore()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    // ------------------------------------------------------------------
    // Laden und Anzeige
    // ------------------------------------------------------------------

    private fun load(keepSelection: Boolean) {
        val previous = if (keepSelection) selection.selected.toSet() else null
        loadingView.visibility = View.VISIBLE
        emptyView.visibility = View.GONE
        executor.execute {
            val result = runCatching {
                val l = DebloatList.load(this)
                val installed = DebloatManager.installedApps(this)
                val blocked = DebloatManager.blockCheck(this, backend.takeIf { shizukuOn })
                Triple(l, installed, Debloat.candidates(l, installed, blocked))
            }
            handler.post {
                loadingView.visibility = View.GONE
                val r = result.getOrNull()
                if (r == null) {
                    list = null
                    candidates = emptyList()
                    emptyView.text = getString(R.string.error_operation_failed)
                    emptyView.visibility = View.VISIBLE
                    rebuild()
                    return@post
                }
                list = r.first
                labels = r.second.associate { it.pkg to it.label }
                enabledPkgs = r.second.filter { it.enabled }.map { it.pkg }.toSet()
                candidates = r.third
                selection = DebloatSelection(candidates, previous ?: Debloat.defaultSelection(candidates))
                findViewById<TextView>(R.id.debloatInfo).text = getString(R.string.debloat_footer, r.first.versionLabel)
                emptyView.text = getString(R.string.debloat_empty)
                rebuild()
            }
        }
    }

    private fun originMatches(c: DebloatCandidate): Boolean = originFilter?.contains(c.entry.origin) ?: true

    private fun visible(): List<DebloatCandidate> =
        candidates.filter { (showUnsafe || it.level != DebloatLevel.UNSAFE) && originMatches(it) }

    /** Struktur neu aufbauen (Laden, Auf-/Zuklappen, Filter). */
    private fun rebuild() {
        val vis = visible()
        val out = ArrayList<Row>()
        for (level in DebloatLevel.values()) {
            val items = vis.filter { it.level == level }
            if (items.isEmpty()) continue
            out += Row.Header(level, items)
            if (level !in collapsed) items.forEach { out += Row.App(it) }
        }
        rows = out
        emptyView.visibility = if (vis.isEmpty() && loadingView.visibility != View.VISIBLE) View.VISIBLE else View.GONE
        updateEffective()
        adapter.notifyDataSetChanged()
        updateBar()
    }

    /** Nur Haken/Zaehler neu zeichnen (Auswahl geaendert). */
    private fun refresh() {
        updateEffective()
        adapter.notifyItemRangeChanged(0, rows.size)
        updateBar()
    }

    private fun updateEffective() {
        effective = visible().filter { selection.isSelected(it.pkg) }
        effectivePkgs = effective.map { it.pkg }.toSet()
    }

    private fun updateBar() {
        countView.text = getString(R.string.debloat_selected_count, effective.size)
        applyButton.text = if (effective.isEmpty()) getString(R.string.debloat_confirm_action)
        else getString(R.string.debloat_apply, effective.size)
        applyButton.isEnabled = effective.isNotEmpty() && !busy
    }

    private fun setShowUnsafe(on: Boolean) {
        showUnsafe = on
        if (!on) {
            // Was nicht mehr zu sehen ist, darf nicht angehakt bleiben und spaeter wieder auftauchen
            selection.setAll(candidates.filter { it.level == DebloatLevel.UNSAFE }.map { it.pkg }, false)
        }
        invalidateOptionsMenu()
        rebuild()
    }

    private fun preset(levels: Set<DebloatLevel>) {
        selection.replaceWith(visible().filter { it.level in levels }.map { it.pkg })
        refresh()
    }

    private fun chooseOriginFilter() {
        val names = arrayOf(
            getString(R.string.debloat_origin_all), getString(R.string.debloat_origin_oem),
            getString(R.string.debloat_origin_google), getString(R.string.debloat_origin_aosp),
            getString(R.string.debloat_origin_carrier), getString(R.string.debloat_origin_misc)
        )
        val sets = listOf<Set<DebloatOrigin>?>(
            null, setOf(DebloatOrigin.OEM), setOf(DebloatOrigin.GOOGLE), setOf(DebloatOrigin.AOSP),
            setOf(DebloatOrigin.CARRIER), setOf(DebloatOrigin.MISC, DebloatOrigin.PENDING, DebloatOrigin.UNKNOWN)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.debloat_menu_filter)
            .setSingleChoiceItems(names, originFilterIndex) { d, which ->
                originFilterIndex = which
                originFilter = sets[which]
                d.dismiss()
                rebuild()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun levelName(l: DebloatLevel) = getString(
        when (l) {
            DebloatLevel.RECOMMENDED -> R.string.debloat_level_recommended
            DebloatLevel.ADVANCED -> R.string.debloat_level_advanced
            DebloatLevel.EXPERT -> R.string.debloat_level_expert
            DebloatLevel.UNSAFE -> R.string.debloat_level_unsafe
        }
    )

    private fun levelColorAttr(l: DebloatLevel): Int = when (l) {
        DebloatLevel.RECOMMENDED -> androidx.appcompat.R.attr.colorPrimary
        DebloatLevel.ADVANCED -> R.attr.colorWarning
        DebloatLevel.EXPERT, DebloatLevel.UNSAFE -> androidx.appcompat.R.attr.colorError
    }

    private fun levelDesc(l: DebloatLevel) = getString(
        when (l) {
            DebloatLevel.RECOMMENDED -> R.string.debloat_level_recommended_desc
            DebloatLevel.ADVANCED -> R.string.debloat_level_advanced_desc
            DebloatLevel.EXPERT -> R.string.debloat_level_expert_desc
            DebloatLevel.UNSAFE -> R.string.debloat_level_unsafe_desc
        }
    )

    private fun originName(o: DebloatOrigin) = getString(
        when (o) {
            DebloatOrigin.OEM -> R.string.debloat_origin_oem
            DebloatOrigin.GOOGLE -> R.string.debloat_origin_google
            DebloatOrigin.AOSP -> R.string.debloat_origin_aosp
            DebloatOrigin.CARRIER -> R.string.debloat_origin_carrier
            DebloatOrigin.MISC, DebloatOrigin.PENDING, DebloatOrigin.UNKNOWN -> R.string.debloat_origin_misc
        }
    )

    // ------------------------------------------------------------------
    // Anwenden
    // ------------------------------------------------------------------

    private fun onApply() {
        if (busy) return
        if (!shizukuOn) {
            Toast.makeText(this, R.string.status_no_permission, Toast.LENGTH_LONG).show()
            return
        }
        val l = list ?: return
        val chosen = effective.toList()
        if (chosen.isEmpty()) return
        val staying = Debloat.dependentsStaying(l, chosen.map { it.pkg }.toSet(), enabledPkgs)
        val message = listOfNotNull(
            getString(R.string.debloat_confirm_msg),
            staying.takeIf { it.isNotEmpty() }?.let { getString(R.string.debloat_confirm_deps, it.size) }
        ).joinToString("\n\n")
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.debloat_confirm_title, chosen.size))
            .setMessage(message)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.debloat_confirm_action) { _, _ ->
                val unsafe = Debloat.unsafeCount(chosen, chosen.map { it.pkg }.toSet())
                if (unsafe > 0) confirmUnsafe(chosen, unsafe) else runDisable(chosen)
            }
            .show()
    }

    /** Zweite, eigene Rueckfrage, sobald auch nur eine unsichere App dabei ist. */
    private fun confirmUnsafe(chosen: List<DebloatCandidate>, unsafe: Int) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.debloat_unsafe_title)
            .setMessage(getString(R.string.debloat_unsafe_msg, unsafe))
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.debloat_unsafe_action) { _, _ -> runDisable(chosen) }
            .show()
    }

    private fun runDisable(chosen: List<DebloatCandidate>) {
        busy = true
        updateBar()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val cancelled = AtomicBoolean(false)
        val view = layoutInflater.inflate(R.layout.dialog_progress, null)
        val ring = view.findViewById<CircularProgressIndicator>(R.id.progressRing)
        val percent = view.findViewById<TextView>(R.id.progressPercent)
        val text = view.findViewById<TextView>(R.id.progressText)
        ring.isIndeterminate = false
        ring.max = chosen.size
        ring.progress = 0
        percent.text = getString(R.string.stealth_progress_percent, 0)
        text.text = ""
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.debloat_progress_title)
            .setView(view)
            .setCancelable(false)
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
        // Der Knopf soll den Dialog nicht schliessen, sondern nur das Weitermachen stoppen
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            cancelled.set(true)
            it.isEnabled = false
        }
        val names = chosen.associate { it.pkg to it.label }
        executor.execute {
            val results = DebloatManager.disable(
                this, backend, chosen.map { it.pkg }, isCancelled = { cancelled.get() }
            ) { done, total, pkg ->
                handler.post {
                    ring.setProgressCompat(done, true)
                    percent.text = getString(R.string.stealth_progress_percent, if (total == 0) 0 else done * 100 / total)
                    if (pkg.isNotEmpty()) text.text = getString(R.string.debloat_progress_text, done + 1, total, names[pkg] ?: pkg)
                }
            }
            handler.post {
                dialog.dismiss()
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                busy = false
                showResult(results, notProcessed = chosen.size - results.size, names = names)
                load(keepSelection = false)
            }
        }
    }

    private fun showResult(results: List<DebloatManager.Item>, notProcessed: Int, names: Map<String, String>) {
        val failed = results.filter { !it.ok }
        val lines = ArrayList<String>()
        lines += getString(R.string.debloat_result_ok, results.count { it.ok })
        if (failed.isNotEmpty()) {
            lines += getString(R.string.debloat_result_failed, failed.size)
            failed.take(15).forEach {
                val why = it.reason?.takeIf { r -> r.isNotBlank() }
                    ?: getString(if (it.blocked) R.string.debloat_reason_protected else R.string.debloat_reason_refused)
                lines += "• ${names[it.pkg] ?: it.pkg}: $why"
            }
            if (failed.size > 15) lines += "…"
        }
        if (notProcessed > 0) lines += getString(R.string.debloat_result_cancelled, notProcessed)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.debloat_result_title)
            .setMessage(lines.joinToString("\n"))
            .setPositiveButton(R.string.btn_ok, null)
            .show()
    }

    // ------------------------------------------------------------------
    // Vorlagen
    // ------------------------------------------------------------------

    private fun saveTemplate() {
        if (effective.isEmpty()) {
            Toast.makeText(this, R.string.debloat_template_nothing, Toast.LENGTH_SHORT).show()
            return
        }
        val input = EditText(this).apply {
            hint = getString(R.string.debloat_template_name_hint)
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(DebloatTemplates.MAX_NAME))
        }
        val pad = (24 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(this).apply {
            setPadding(pad, pad / 3, pad, 0)
            addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.debloat_template_save_title)
            .setView(box)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_ok) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                val pkgs = effectivePkgs
                DebloatTemplateStore(this).save(DebloatTemplate(name, pkgs, System.currentTimeMillis()))
                Toast.makeText(this, getString(R.string.debloat_template_saved, name, pkgs.size), Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun loadTemplate() {
        val store = DebloatTemplateStore(this)
        val templates = store.all()
        if (templates.isEmpty()) {
            Toast.makeText(this, R.string.debloat_template_none, Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.debloat_template_pick_title)
            .setItems(templates.map { "${it.name} (${it.packages.size})" }.toTypedArray()) { _, which ->
                applyTemplate(templates[which])
            }
            .setNeutralButton(R.string.debloat_template_delete) { _, _ -> deleteTemplate(templates) }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun deleteTemplate(templates: List<DebloatTemplate>) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.debloat_template_delete)
            .setItems(templates.map { it.name }.toTypedArray()) { _, which ->
                DebloatTemplateStore(this).delete(templates[which].name)
                Toast.makeText(this, getString(R.string.debloat_template_deleted, templates[which].name), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    /**
     * Auswahl durch die Vorlage ersetzen. Damit nichts Unsichtbares mitgeht, werden Filter und "unsichere
     * anzeigen" so gestellt, dass alle gefundenen Apps der Vorlage zu sehen sind. Angewendet wird erst per Knopf.
     */
    private fun applyTemplate(t: DebloatTemplate) {
        val hits = candidates.filter { it.pkg in t.packages }
        if (hits.any { it.level == DebloatLevel.UNSAFE }) showUnsafe = true
        originFilter = null
        originFilterIndex = 0
        selection.replaceWith(hits.map { it.pkg })
        hits.map { it.level }.toSet().forEach { collapsed.remove(it) }
        invalidateOptionsMenu()
        rebuild()
        Toast.makeText(
            this, getString(R.string.debloat_template_loaded, hits.size, t.packages.size, t.name), Toast.LENGTH_LONG
        ).show()
    }

    // ------------------------------------------------------------------
    // Wiederherstellen
    // ------------------------------------------------------------------

    private fun showRestore() {
        executor.execute {
            val ours = DebloatManager.disabledByUs(this)
            handler.post {
                if (ours.isEmpty()) {
                    Toast.makeText(this, R.string.debloat_restore_none, Toast.LENGTH_SHORT).show()
                    return@post
                }
                val checked = BooleanArray(ours.size) { true }
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.debloat_restore_title)
                    .setMultiChoiceItems(
                        ours.map { "${it.first.label}\n${it.first.pkg}" }.toTypedArray(), checked
                    ) { _, which, on -> checked[which] = on }
                    .setNegativeButton(R.string.btn_cancel, null)
                    .setPositiveButton(R.string.debloat_restore_action) { _, _ ->
                        restore(ours.filterIndexed { i, _ -> checked[i] }.map { it.first.pkg })
                    }
                    .show()
            }
        }
    }

    private fun restore(pkgs: List<String>) {
        if (pkgs.isEmpty()) return
        if (!shizukuOn) {
            Toast.makeText(this, R.string.status_no_permission, Toast.LENGTH_LONG).show()
            return
        }
        executor.execute {
            val res = pkgs.map { DebloatManager.restore(this, backend, it) }
            handler.post {
                val ok = res.count { it.ok }
                val failed = res.size - ok
                val msg = listOfNotNull(
                    getString(R.string.debloat_restore_done, ok),
                    failed.takeIf { it > 0 }?.let { getString(R.string.debloat_restore_failed, it) }
                ).joinToString("\n")
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                load(keepSelection = false)
            }
        }
    }

    // ------------------------------------------------------------------
    // Liste
    // ------------------------------------------------------------------

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        inner class HeaderHolder(v: View) : RecyclerView.ViewHolder(v) {
            val check: MaterialCheckBox = v.findViewById(R.id.debloatGroupCheck)
            val title: TextView = v.findViewById(R.id.debloatGroupTitle)
            val desc: TextView = v.findViewById(R.id.debloatGroupDesc)
            val chevron: ImageView = v.findViewById(R.id.debloatChevron)
            val bar: View = v.findViewById(R.id.debloatLevelBar)
        }

        inner class AppHolder(v: View) : RecyclerView.ViewHolder(v) {
            val card: MaterialCardView = v.findViewById(R.id.debloatCard)
            val check: MaterialCheckBox = v.findViewById(R.id.debloatCheck)
            val label: TextView = v.findViewById(R.id.debloatLabel)
            val sub: TextView = v.findViewById(R.id.debloatSub)
            val desc: TextView = v.findViewById(R.id.debloatDesc)
            val neededBy: TextView = v.findViewById(R.id.debloatNeededBy)
        }

        override fun getItemCount() = rows.size

        override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == 0) HeaderHolder(inflater.inflate(R.layout.item_debloat_header, parent, false))
            else AppHolder(inflater.inflate(R.layout.item_debloat_app, parent, false))
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Header -> bindHeader(holder as HeaderHolder, row)
                is Row.App -> bindApp(holder as AppHolder, row.c)
            }
        }

        private fun bindHeader(h: HeaderHolder, row: Row.Header) {
            val selected = row.items.count { selection.isSelected(it.pkg) }
            h.title.text = "${levelName(row.level)} · ${getString(R.string.debloat_group_count, selected, row.items.size)}"
            h.desc.text = levelDesc(row.level)
            // Stufe auf einen Blick: Farbe von Streifen und Titel steigt mit dem Risiko
            val color = com.google.android.material.color.MaterialColors.getColor(h.itemView, levelColorAttr(row.level))
            h.bar.setBackgroundColor(color)
            h.title.setTextColor(color)
            val open = row.level !in collapsed
            h.chevron.rotation = if (open) 90f else 0f
            h.itemView.setOnClickListener {
                if (busy) return@setOnClickListener
                if (open) collapsed.add(row.level) else collapsed.remove(row.level)
                rebuild()
            }
            // Unsichere Apps gibt es nur einzeln: kein Gruppen-Haken
            if (row.level == DebloatLevel.UNSAFE) {
                h.check.visibility = View.GONE
                return
            }
            h.check.visibility = View.VISIBLE
            val state = selection.groupState(row.items)
            h.check.checkedState = when (state) {
                DebloatSelection.GroupState.NONE -> MaterialCheckBox.STATE_UNCHECKED
                DebloatSelection.GroupState.SOME -> MaterialCheckBox.STATE_INDETERMINATE
                DebloatSelection.GroupState.ALL -> MaterialCheckBox.STATE_CHECKED
            }
            h.check.setOnClickListener {
                if (busy) return@setOnClickListener
                selection.setAll(row.items.map { it.pkg }, state != DebloatSelection.GroupState.ALL)
                refresh()
            }
        }

        private fun bindApp(h: AppHolder, c: DebloatCandidate) {
            h.check.checkedState = if (selection.isSelected(c.pkg)) MaterialCheckBox.STATE_CHECKED
            else MaterialCheckBox.STATE_UNCHECKED
            h.label.text = c.label
            h.sub.text = "${c.pkg} · ${originName(c.entry.origin)}"
            val description = c.entry.description.trim()
            h.desc.visibility = if (description.isEmpty()) View.GONE else View.VISIBLE
            h.desc.text = description
            val expanded = c.pkg in expandedDesc
            h.desc.maxLines = if (expanded) Int.MAX_VALUE else 3
            h.desc.setOnClickListener {
                if (!expandedDesc.add(c.pkg)) expandedDesc.remove(c.pkg)
                h.bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION }?.let { notifyItemChanged(it) }
            }
            // Wer die App laut Liste braucht, aktiv bleibt und nicht mit abgewaehlt wird
            val l = list
            val staying = if (l == null) emptyList() else l.dependentsOf(c.pkg)
                .filter { it in enabledPkgs && it !in effectivePkgs && it != c.pkg }.sorted()
            h.neededBy.visibility = if (staying.isEmpty()) View.GONE else View.VISIBLE
            h.neededBy.text = getString(R.string.debloat_needed_by, staying.joinToString(", ") { labels[it] ?: it })
            h.card.setOnClickListener {
                if (busy) return@setOnClickListener
                selection.toggle(c.pkg)
                refresh()
            }
        }
    }
}
