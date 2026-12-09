package de.minipc.appopsshizuku.stealth

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * addPermission-Test: ACCESS_NETWORK_STATE in ein Mini-Manifest einfuegen und
 * per aapt2 dump xmltree verifizieren (echter Android-Parser).
 */
class AddPermissionTest {

    @Test
    fun addPermissionWirdVonAapt2Erkannt() {
        val manifest = BinaryXmlTestData.miniManifest()
        val patched = BinaryXml.addPermission(manifest, "android.permission.ACCESS_NETWORK_STATE")
        assertTrue("Manifest muss sich aendern", !patched.contentEquals(manifest))
        val out = BinaryXmlTestData.xmltree(patched)
        assertTrue("aapt2 muss ACCESS_NETWORK_STATE zeigen, war:\n$out",
            out.contains("ACCESS_NETWORK_STATE"))
        assertTrue("uses-permission Element muss da sein", out.contains("uses-permission"))
    }

    @Test
    fun addPermissionIstIdempotent() {
        val manifest = BinaryXmlTestData.miniManifest()
        val once = BinaryXml.addPermission(manifest, "android.permission.ACCESS_NETWORK_STATE")
        val twice = BinaryXml.addPermission(once, "android.permission.ACCESS_NETWORK_STATE")
        // Interner Check: permissions() darf nur EINEN Eintrag liefern
        val perms = BinaryXml.permissions(twice)
        assertTrue("permissions() muss genau 1x ACCESS_NETWORK_STATE liefern, war: $perms",
            perms.count { it == "android.permission.ACCESS_NETWORK_STATE" } == 1)
        // aapt2 zaehlt: nur EIN uses-permission
        val count = Regex("E: uses-permission").findAll(BinaryXmlTestData.xmltree(twice)).count()
        assertTrue("nur 1 uses-permission-Element, war: $count", count == 1)
    }
}
