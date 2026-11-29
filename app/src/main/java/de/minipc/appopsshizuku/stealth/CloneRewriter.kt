package de.minipc.appopsshizuku.stealth

import java.io.File

/**
 * App-Cloning: Ziel-App mit NEUEM Paketnamen patchen (parallele Installation,
 * Original bleibt unangetastet). Arbeitet auf dem baksmali-Smali-Text.
 *
 * Die Klassen bleiben im Originalpaket (Gradle-Prinzip applicationId != namespace): Layouts, Ressourcen,
 * META-INF/services und Reflection nennen sie unter dem alten Namen. Das fruehere Verschieben aller Klassen
 * nach `<pkg>.stealth` lieferte installierte, aber nicht startbare Klone (ClassNotFoundException 11/2026).
 * Im Code werden nur String-Konstanten getauscht, die das Manifest ebenfalls umbenennt
 * ([BinaryXml.cloneRenames]: Autoritaeten, Berechtigungen) plus der exakte Paketname und Prefs-Praefix.
 *
 * Idempotent: Alle Muster verlangen eine Grenze hinter dem alten Wert, `<old>.stealth` passt nicht mehr.
 */
object CloneRewriter {

    /** Text-Rewrite auf einer Smali-Datei. [renames] = alte -> neue Manifest-Werte. Gibt neuen Text zurück. */
    fun rewriteSmaliText(text: String, oldPkg: String, newPkg: String, renames: Map<String, String> = emptyMap()): String {
        if (oldPkg == newPkg) return text
        var out = text
        // Prefs-Präfix (Unterstrich): de.baumann.browser_preferences -> de.baumann.browser.stealth_preferences
        val underscoreRe = Regex("""(?<![A-Za-z0-9_$.])${Regex.escape(oldPkg)}_""")
        out = underscoreRe.replace(out) { "${newPkg}_" }
        // Exakte Werte (Paketname, "content://<authority>/x", Berechtigung); Klassennamen ("<auth>.Foo") nicht
        for ((old, new) in renames + (oldPkg to newPkg)) {
            out = Regex("""(?<![\w.])${Regex.escape(old)}(?![\w.])""").replace(out) { new }
        }
        return out
    }

    /**
     * String-Rewrite des gesamten Smali-Baums (Dateien bleiben, wo sie sind).
     * @return Anzahl geänderter Dateien.
     */
    fun rewriteSmaliTree(smaliDir: File, oldPkg: String, newPkg: String, renames: Map<String, String> = emptyMap()): Int {
        if (!smaliDir.isDirectory || oldPkg == newPkg) return 0
        var changed = 0
        smaliDir.walkTopDown().filter { it.isFile && it.extension == "smali" }.forEach { f ->
            val before = f.readText(Charsets.UTF_8)
            val after = rewriteSmaliText(before, oldPkg, newPkg, renames)
            if (after != before) {
                f.writeText(after, Charsets.UTF_8)
                changed++
            }
        }
        return changed
    }

    /**
     * Startbare Activity der installierten App (bei Klon: neues Paket, Klasse unveraendert im alten Paket).
     * @return (Paket, voll qualifizierte Klasse) oder null ohne MAIN/LAUNCHER-Activity.
     */
    fun launcherComponent(originalManifest: ByteArray, clonePkg: String?): Pair<String, String>? {
        val oldPkg = BinaryXml.packageName(originalManifest) ?: return null
        val cls = BinaryXml.launcherActivityClass(originalManifest) ?: return null
        return (clonePkg ?: oldPkg) to BinaryXml.resolveClassName(cls, oldPkg)
    }

    /**
     * Manifest eines Split-APKs: `package` (und Pool-Strings mit `oldPkg.`-Praefix) auf den Klon
     * umstellen. Ohne das gehoert der Split nicht zur umbenannten base und die Installation scheitert.
     */
    fun renameSplitManifest(manifest: ByteArray, newPkg: String): ByteArray {
        val oldPkg = BinaryXml.packageName(manifest) ?: return manifest
        return if (oldPkg == newPkg) manifest else BinaryXml.renamePackage(manifest, oldPkg, newPkg)
    }

    private val DEX_NAME = Regex("classes\\d*\\.dex")

    /** Hat die APK eigenen Code (`classes*.dex` im Wurzelverzeichnis)? Config-Splits haben keinen. */
    fun apkHasDex(apk: File): Boolean = java.util.zip.ZipFile(apk).use { zf ->
        zf.entries().asSequence().any { DEX_NAME.matches(it.name) }
    }

    /** Manifest-Binär-XML: Paketnamen tauschen (delegiert an BinaryXml). */
    fun renamePackageInManifest(xmlBytes: ByteArray, oldPkg: String, newPkg: String): ByteArray =
        BinaryXml.renamePackage(xmlBytes, oldPkg, newPkg)
}
