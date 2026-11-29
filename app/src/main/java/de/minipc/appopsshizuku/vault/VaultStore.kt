package de.minipc.appopsshizuku.vault

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import de.minipc.appopsshizuku.stealth.CloneRewriter
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Eine versteckte App im Vault: Paket + startbare Activity. */
data class VaultEntry(val pkg: String, val cls: String)

/** PIN nur als PBKDF2-Hash mit Salt, nie im Klartext. */
object VaultPin {
    const val DEFAULT = "12345"
    private const val ITERATIONS = 60_000

    fun isValid(pin: String) = pin.length in 4..10 && pin.all { it in '0'..'9' }

    fun newSalt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun hash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    // MessageDigest.isEqual vergleicht seit Java 6u17 in konstanter Zeit
    fun verify(pin: String, salt: ByteArray, expected: ByteArray) =
        isValid(pin) && MessageDigest.isEqual(hash(pin, salt), expected)
}

/** App-private Ablage des eingebauten Vaults (PIN-Hash + Eintraege) und Schalter fuer das Rechner-Icon. */
object VaultStore {
    private const val PREFS = "vault_store"
    private const val KEY_HASH = "pin_hash"
    private const val KEY_SALT = "pin_salt"
    private const val KEY_ENTRIES = "entries"

    // Paket- und Klassennamen enthalten nie '/' oder Zeilenumbrueche
    fun encode(entries: List<VaultEntry>) = entries.joinToString("\n") { "${it.pkg}/${it.cls}" }

    fun decode(s: String?): List<VaultEntry> = s.orEmpty().lines().mapNotNull { line ->
        val pkg = line.substringBefore('/', "")
        val cls = line.substringAfter('/', "")
        if (pkg.isBlank() || cls.isBlank()) null else VaultEntry(pkg, cls)
    }

    /** Neue Liste mit [entry]; ein schon vorhandenes Paket wird ersetzt (erneuter Patch). */
    fun withEntry(entries: List<VaultEntry>, entry: VaultEntry) = entries.filter { it.pkg != entry.pkg } + entry

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun entries(context: Context) = decode(prefs(context).getString(KEY_ENTRIES, null))

    /**
     * Nach erfolgreichem Vault-Patch: Ziel merken, PIN setzen, falls einer angegeben ist (sonst bleibt der
     * bisherige; beim ersten Mal [VaultPin.DEFAULT]) und Rechner-Icon einschalten.
     */
    fun add(context: Context, pkg: String, cls: String, pin: String?) {
        val p = prefs(context)
        val editor = p.edit()
            .putString(KEY_ENTRIES, encode(withEntry(entries(context), VaultEntry(pkg, cls))))
        // PIN nur setzen, wenn einer uebergeben wurde; sonst einen vorhandenen nicht ueberschreiben.
        val chosen = pin?.takeIf { VaultPin.isValid(it) }
        if (chosen != null || !p.contains(KEY_HASH) || !p.contains(KEY_SALT)) {
            val salt = VaultPin.newSalt()
            val enc = Base64.getEncoder()
            editor.putString(KEY_SALT, enc.encodeToString(salt))
                .putString(KEY_HASH, enc.encodeToString(VaultPin.hash(chosen ?: VaultPin.DEFAULT, salt)))
        }
        editor.commit()
        setAliasEnabled(context, true)
    }

    /** Nur speichern, was der Rechner auch starten kann: Activity existiert und ist von aussen startbar. */
    fun launchable(pm: PackageManager, pkg: String, cls: String): Boolean =
        pm.resolveActivity(Intent().setComponent(ComponentName(pkg, cls)), 0)?.activityInfo?.exported == true

    /** Ergebnis der Vault-Zielbestimmung, gemeinsam fuer Tarnung-Tab und App-Detail. */
    sealed interface Target {
        data class Ok(val pkg: String, val cls: String) : Target
        data class NotLaunchable(val pkg: String, val cls: String) : Target
        data object NoLauncher : Target
    }

    /** Ziel aus dem Original-Manifest: bei Klon neues Paket + Klasse im Originalpaket, vorher auf Startbarkeit geprueft. */
    fun resolveTarget(originalManifest: ByteArray, clonePkg: String?, launchable: (String, String) -> Boolean): Target {
        val (pkg, cls) = CloneRewriter.launcherComponent(originalManifest, clonePkg) ?: return Target.NoLauncher
        return if (launchable(pkg, cls)) Target.Ok(pkg, cls) else Target.NotLaunchable(pkg, cls)
    }

    fun remove(context: Context, pkg: String) {
        val left = entries(context).filter { it.pkg != pkg }
        prefs(context).edit().putString(KEY_ENTRIES, encode(left)).apply()
        // Leerer Vault: Rechner-Icon wieder verschwinden lassen
        if (left.isEmpty()) setAliasEnabled(context, false)
    }

    fun checkPin(context: Context, pin: String): Boolean {
        val p = prefs(context)
        val dec = Base64.getDecoder()
        val salt = p.getString(KEY_SALT, null) ?: return false
        val hash = p.getString(KEY_HASH, null) ?: return false
        return runCatching { VaultPin.verify(pin, dec.decode(salt), dec.decode(hash)) }.getOrDefault(false)
    }

    private fun setAliasEnabled(context: Context, on: Boolean) {
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context.packageName, "${context.packageName}.vault.CalculatorAlias"),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP
        )
    }
}
