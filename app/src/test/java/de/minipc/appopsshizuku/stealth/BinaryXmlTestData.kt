package de.minipc.appopsshizuku.stealth

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Erzeugt ein echtes binäres AndroidManifest.xml (via aapt2 link) für Tests.
 * Die Manifest-Quelle ist ein Minimal-Manifest mit einer Activity.
 */
object BinaryXmlTestData {

    val MANIFEST_XML = """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android"
            package="com.test.addperm">
            <application android:label="AddPerm">
                <activity android:name=".MainActivity" android:exported="true">
                    <intent-filter>
                        <action android:name="android.intent.action.MAIN"/>
                        <category android:name="android.intent.category.LAUNCHER"/>
                    </intent-filter>
                </activity>
            </application>
        </manifest>
    """.trimIndent()

    /** SDK-Wurzel aus ANDROID_HOME/ANDROID_SDK_ROOT, als Notnagel `sdk.dir` aus local.properties (wie Gradle). */
    private val sdkRoots: List<File> by lazy {
        val sdkDir = listOf(File("local.properties"), File("../local.properties")).firstOrNull { it.isFile }
            ?.let { f -> java.util.Properties().apply { f.inputStream().use(::load) }.getProperty("sdk.dir") }
        listOfNotNull(System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"), sdkDir)
            .map(::File).filter { it.isDirectory }.distinct()
    }

    /** Versionsvergleich "35.0.0" > "34.0.0-rc1", "android-36" > "android-35" (Zahlenfolgen, nicht Text). */
    private fun newest(dirs: List<File>): List<File> = dirs.sortedWith { a, b ->
        val x = Regex("\\d+").findAll(a.name).map { it.value.toInt() }.toList()
        val y = Regex("\\d+").findAll(b.name).map { it.value.toInt() }.toList()
        x.zip(y).map { (i, j) -> i.compareTo(j) }.firstOrNull { it != 0 } ?: x.size.compareTo(y.size)
    }.reversed()

    private fun sdkFile(sub: String, file: String, what: String): String =
        sdkRoots.asSequence()
            .flatMap { newest(File(it, sub).listFiles()?.filter(File::isDirectory).orEmpty()).asSequence() }
            .map { File(it, file) }
            .firstOrNull { it.isFile }?.absolutePath
            ?: throw IllegalStateException("$what nicht gefunden: ANDROID_HOME/ANDROID_SDK_ROOT setzen (gesucht in $sdkRoots/$sub/*/$file)")

    /** Hoechstes `build-tools/x/aapt2` des SDK. */
    val aapt2: String by lazy { sdkFile("build-tools", "aapt2", "aapt2") }

    /** Hoechstes `platforms/android-x/android.jar` des SDK. */
    val androidJar: String by lazy { sdkFile("platforms", "android.jar", "android.jar") }

    /** Baut die Mini-APK mit aapt2 und liest das AXML-Manifest heraus. */
    fun miniManifest(): ByteArray = compile(MANIFEST_XML)

    /** Kompiliert beliebigen Manifest-Quelltext mit aapt2 zu binaerem AXML. */
    fun compile(xml: String): ByteArray {
        val dir = createTempDir()
        try {
            val apk = link(xml, dir)
            return ZipFile(apk).use { zf -> zf.getInputStream(zf.getEntry("AndroidManifest.xml")).readBytes() }
        } finally {
            dir.deleteRecursively()
        }
    }

    /** `aapt2 link` eines Manifests zu einer APK in [dir]. */
    private fun link(xml: String, dir: File): File {
        val manifestFile = File(dir, "AndroidManifest.xml")
        manifestFile.writeText(xml)
        val apk = File(dir, "mini.apk")
        val proc = ProcessBuilder(
            aapt2, "link",
            "-o", apk.absolutePath,
            "-I", androidJar,
            "--manifest", manifestFile.absolutePath,
            "--min-sdk-version", "26",
            "--target-sdk-version", "35"
        ).redirectErrorStream(true).start()
        val err = proc.inputStream.bufferedReader().readText()
        proc.waitFor()
        check(apk.exists()) { "aapt2 link fehlgeschlagen: $err" }
        return apk
    }

    /** `aapt2 dump xmltree` - der echte Android-Parser muss das Manifest akzeptieren (sonst Exit != 0). */
    fun xmltree(manifest: ByteArray): String {
        val apk = manifestToApk(manifest)
        try {
            val proc = ProcessBuilder(
                aapt2, "dump", "xmltree", apk.absolutePath,
                "--file", "AndroidManifest.xml"
            ).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            check(proc.waitFor() == 0) { "aapt2 dump lehnt das Manifest ab:\n$out" }
            return out
        } finally {
            apk.delete()
        }
    }

    /** Packt ein Manifest in eine Mini-APK (für aapt2 dump). */
    fun manifestToApk(manifest: ByteArray): File {
        val apk = File.createTempFile("manifest_test", ".apk")
        ZipOutputStream(apk.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(manifest)
            zos.closeEntry()
        }
        return apk
    }

    // ---------------------------------------------- Ersatz fuer /tmp/foss_original.apk

    /** Launcher-Activity der Fixture-APK. */
    const val FIXTURE_ACTIVITY = "com.test.fixture.MainActivity"

    private val FIXTURE_MANIFEST = """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android"
            package="com.test.fixture">
            <uses-permission android:name="android.permission.INTERNET"/>
            <uses-permission android:name="android.permission.CAMERA"/>
            <application android:label="Fixture">
                <activity android:name=".MainActivity" android:exported="true">
                    <intent-filter>
                        <action android:name="android.intent.action.MAIN"/>
                        <category android:name="android.intent.category.LAUNCHER"/>
                    </intent-filter>
                </activity>
            </application>
        </manifest>
    """.trimIndent()

    private val FIXTURE_SMALI = """
        .class public Lcom/test/fixture/MainActivity;
        .super Landroid/app/Activity;

        .method public constructor <init>()V
            .locals 0
            invoke-direct {p0}, Landroid/app/Activity;-><init>()V
            return-void
        .end method

        .method protected onCreate(Landroid/os/Bundle;)V
            .locals 0
            invoke-super {p0, p1}, Landroid/app/Activity;->onCreate(Landroid/os/Bundle;)V
            return-void
        .end method
    """.trimIndent()

    /**
     * Mini-APK zur Laufzeit: echtes AXML-Manifest (aapt2, Launcher-Activity + 2 Permissions) und echte
     * classes.dex (smali). Keine Binaerdatei im Repo. Der Aufrufer loescht die Datei.
     */
    fun fixtureApk(): File {
        val dir = createTempDir()
        try {
            val linked = link(FIXTURE_MANIFEST, dir)
            val smaliDir = File(dir, "smali").apply { mkdirs() }
            File(smaliDir, "MainActivity.smali").writeText(FIXTURE_SMALI)
            val dex = File(dir, "classes.dex")
            assembleDex(smaliDir, dex)
            val out = File.createTempFile("fixture", ".apk")
            ZipOutputStream(out.outputStream()).use { zos ->
                ZipFile(linked).use { zf ->
                    zf.entries().asSequence().forEach { e ->
                        zos.putNextEntry(ZipEntry(e.name))
                        zf.getInputStream(e).use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write(dex.readBytes())
                zos.closeEntry()
            }
            return out
        } finally {
            dir.deleteRecursively()
        }
    }

    /** smali -> Dex (dieselbe Library wie in der App). */
    fun assembleDex(smaliDir: File, outDex: File) {
        runSmaliTool("org.jf.smali.AssembleCommand", mapOf("input" to listOf(smaliDir.absolutePath), "output" to outDex.absolutePath))
        check(outDex.length() > 0) { "smali lieferte kein Dex" }
    }

    /** Dex -> smali. */
    fun disassembleDex(dex: File, outDir: File) {
        runSmaliTool("org.jf.baksmali.DisassembleCommand", mapOf("inputList" to listOf(dex.absolutePath), "outputDir" to outDir.absolutePath))
        check(outDir.walkTopDown().any { it.isFile }) { "baksmali lieferte nichts" }
    }

    private fun runSmaliTool(className: String, fields: Map<String, Any>) {
        val cmd = Class.forName(className).getConstructor(List::class.java).newInstance(emptyList<Any>())
        (fields + mapOf("apiLevel" to 35, "jobs" to 1)).forEach { (name, value) ->
            var cls: Class<*>? = cmd.javaClass
            while (cls != null) {
                val f = runCatching { cls!!.getDeclaredField(name) }.getOrNull()
                if (f != null) { f.isAccessible = true; f.set(cmd, value); break }
                cls = cls.superclass
            }
            checkNotNull(cls) { "Feld $name fehlt in $className" }
        }
        cmd.javaClass.getMethod("run").invoke(cmd)
    }
}
