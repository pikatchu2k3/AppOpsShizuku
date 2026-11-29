package de.minipc.appopsshizuku.vault

import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import de.minipc.appopsshizuku.R
import java.text.DecimalFormatSymbols

/**
 * Eingebauter Vault: sieht aus wie ein Taschenrechner (Icon "Rechner", activity-alias).
 * PIN + "=" zeigt die versteckten Apps; jede andere Eingabe wird einfach ausgerechnet.
 */
class CalculatorActivity : AppCompatActivity() {

    private val calc = Calculator()
    private lateinit var display: TextView
    private val decimal = DecimalFormatSymbols.getInstance().decimalSeparator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keine Vorschau in "Zuletzt verwendet", keine Screenshots der App-Liste
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        // FLAG_SECURE allein haelt nicht jede Vorschau fern (am Geraet: screencap zeigte den Rechner)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        setContentView(R.layout.activity_calculator)
        display = findViewById(R.id.calcDisplay)
        buildKeypad(findViewById(R.id.calcKeypad))
        render()
    }

    private fun buildKeypad(pad: LinearLayout) {
        val rows = listOf("C⌫%÷", "789×", "456−", "123+", "±0.=")
        for (row in rows) {
            val line = LinearLayout(this)
            pad.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            for (key in row) {
                val style = if (key.isDigit() || key == '.' || key == '±') com.google.android.material.R.attr.materialButtonOutlinedStyle
                    else com.google.android.material.R.attr.materialButtonStyle
                val b = MaterialButton(this, null, style).apply {
                    text = if (key == '.') decimal.toString() else key.toString()
                    textSize = 24f
                    insetTop = 0; insetBottom = 0
                    when (key) {
                        '⌫' -> contentDescription = getString(R.string.calc_backspace)
                        '±' -> contentDescription = getString(R.string.calc_negate)
                    }
                    setOnClickListener { onKey(key) }
                }
                line.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(6, 6, 6, 6) })
            }
        }
    }

    private fun onKey(key: Char) {
        when (key) {
            'C' -> calc.clear()
            '⌫' -> calc.backspace()
            '=' -> onEquals()
            else -> calc.press(key)
        }
        render()
    }

    private fun onEquals() {
        val input = calc.expr
        if (VaultPin.isValid(input) && VaultStore.entries(this).isNotEmpty() && VaultStore.checkPin(this, input)) {
            calc.clear()
            showVault()
            return
        }
        if (calc.evaluate() == null && input.isNotEmpty()) display.text = getString(R.string.calc_error)
    }

    private fun render() {
        display.text = calc.expr.ifEmpty { "0" }.replace('.', decimal)
    }

    private fun showVault() {
        val entries = VaultStore.entries(this)
        if (entries.isEmpty()) return
        val pm = packageManager
        val infos = entries.map { e -> runCatching { pm.getApplicationInfo(e.pkg, 0) }.getOrNull() }
        val adapter = object : ArrayAdapter<VaultEntry>(this, android.R.layout.simple_list_item_1, entries) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                val info = infos[position]
                v.text = info?.loadLabel(pm) ?: getString(R.string.vault_not_installed_label, entries[position].pkg)
                val icon = info?.loadIcon(pm)
                val size = (40 * resources.displayMetrics.density).toInt()
                icon?.setBounds(0, 0, size, size)
                v.setCompoundDrawablesRelative(icon, null, null, null)
                v.compoundDrawablePadding = size / 3
                return v
            }
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.vault_title)
            .setAdapter(adapter) { _, which ->
                if (infos[which] == null) confirmRemove(entries[which], notInstalled = true)
                else launch(entries[which])
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .create()
        dialog.listView.setOnItemLongClickListener { _, _, which, _ ->
            dialog.dismiss()
            confirmRemove(entries[which], notInstalled = infos[which] == null)
            true
        }
        dialog.show()
    }

    private fun launch(e: VaultEntry) {
        val intent = Intent().setComponent(ComponentName(e.pkg, e.cls))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        // Startbare Activity bevorzugt aus dem Paket selbst (falls die gemerkte Klasse nach einem Update fehlt)
        val fallback = packageManager.getLaunchIntentForPackage(e.pkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val ok = runCatching { startActivity(intent) }.isSuccess ||
            (fallback != null && runCatching { startActivity(fallback) }.isSuccess)
        if (ok) finishAndRemoveTask()
        else Toast.makeText(this, R.string.vault_launch_failed, Toast.LENGTH_LONG).show()
    }

    private fun confirmRemove(e: VaultEntry, notInstalled: Boolean) {
        val msg = buildString {
            if (notInstalled) append(getString(R.string.vault_not_installed, e.pkg)).append("\n\n")
            append(getString(R.string.vault_remove_warning))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.vault_remove)
            .setMessage(msg)
            .setNegativeButton(R.string.btn_cancel) { _, _ -> showVault() }
            .setPositiveButton(R.string.vault_remove) { _, _ ->
                VaultStore.remove(this, e.pkg)
                if (VaultStore.entries(this).isEmpty()) finishAndRemoveTask() else showVault()
            }
            .show()
    }
}
