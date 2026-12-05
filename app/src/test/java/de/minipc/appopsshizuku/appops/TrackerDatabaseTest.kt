package de.minipc.appopsshizuku.appops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class TrackerDatabaseTest {

    private val asset = File("src/main/assets/trackers/exodus_trackers.json")
    private val real: TrackerDatabase by lazy { TrackerDatabase.parse(asset.readText()) }

    private fun small(vararg trackers: String) =
        """{"commit":"abc","fetched":"2026-01-01","trackers":[${trackers.joinToString(",")}]}"""

    @Test fun markerFor_uebersetztPunkteInSlashes() {
        assertEquals("com/foo/bar/", TrackerDatabase.markerFor("com.foo.bar."))
        assertEquals("com/foo/bar", TrackerDatabase.markerFor("com.foo.bar"))
        assertEquals("/tealium/", TrackerDatabase.markerFor(".tealium."))
        assertEquals("/LigatusManager", TrackerDatabase.markerFor(".LigatusManager"))
        assertEquals("com/foo/Bar\$Inner", TrackerDatabase.markerFor("com.foo.Bar\$Inner"))
    }

    @Test fun markerFor_verwirftZuKurzesUndFremdzeichen() {
        assertNull(TrackerDatabase.markerFor("com."))
        assertNull(TrackerDatabase.markerFor("a.b"))
        assertNull(TrackerDatabase.markerFor("com.github.backtrace-labs."))
        assertNull(TrackerDatabase.markerFor("com.fo o."))
        assertNull(TrackerDatabase.markerFor(""))
    }

    @Test fun kindOf_prioritaet() {
        assertEquals(TrackerKind.ADS, TrackerDatabase.kindOf(listOf("Analytics", "Advertisement")))
        assertEquals(TrackerKind.ANALYTICS, TrackerDatabase.kindOf(listOf("Crash reporting", "Analytics")))
        assertEquals(TrackerKind.CRASH, TrackerDatabase.kindOf(listOf("Crash reporting")))
        assertEquals(TrackerKind.LOCATION, TrackerDatabase.kindOf(listOf("Location")))
        assertEquals(TrackerKind.OTHER, TrackerDatabase.kindOf(emptyList()))
        assertEquals(TrackerKind.OTHER, TrackerDatabase.kindOf(listOf("Unbekannt")))
    }

    @Test fun parse_kleinerBeispielDatensatz() {
        val db = TrackerDatabase.parse(
            small(
                """{"n":"Foo Ads","s":["com.foo.ads.",".fooads."],"c":["Advertisement"],"w":"https://foo.example"}""",
                """{"n":"Kaputt","s":["x"],"c":[]}""", // Praefix zu kurz -> Eintrag entfaellt
                """{"n":"Bar","s":["org.bar.sdk"]}"""
            ),
            curated = emptyList()
        )
        assertEquals(listOf("Foo Ads", "Bar"), db.entries.map { it.name })
        val foo = db.entry("Foo Ads")!!
        assertEquals(listOf("com/foo/ads/", "/fooads/"), foo.markers)
        assertEquals(TrackerKind.ADS, foo.kind)
        assertEquals("https://foo.example", foo.website)
        assertEquals(TrackerKind.OTHER, db.entry("Bar")!!.kind)
        assertEquals(2, db.exodusCount)
        assertEquals("abc", db.exodusCommit)
    }

    @Test fun parse_websiteNurHttp_undKaputtesJsonWirft() {
        val db = TrackerDatabase.parse(small("""{"n":"X Y","s":["com.xy.sdk."],"w":"javascript:alert(1)"}"""), emptyList())
        assertNull(db.entry("X Y")!!.website)
        try {
            TrackerDatabase.parse("{}", emptyList())
            org.junit.Assert.fail("erwartet: JSONException")
        } catch (_: org.json.JSONException) {
        }
    }

    @Test fun kuratierterEintrag_schluckt_ExodusAlias() {
        val curated = listOf(TrackerSdk("Mein Foo", TrackerGroup.ADS, setOf("com.foo.ads.FooActivity"), markers = listOf("com/foo/core")))
        val db = TrackerDatabase.parse(
            small(
                """{"n":"Foo Ads","s":["com.foo.ads."],"c":["Advertisement"],"w":"https://foo.example"}""",
                """{"n":"Anderes","s":["com.anderes.sdk."]}"""
            ),
            curated
        )
        // ohne Alias zwei getrennte Eintraege
        assertEquals(listOf("Mein Foo", "Foo Ads", "Anderes"), db.entries.map { it.name })
        assertEquals(TrackerKind.ADS, db.entry("Mein Foo")!!.kind)
    }

    @Test fun alias_verschmilzt_markerBeiderQuellen() {
        val curated = listOf(TrackerSdk("Sentry", TrackerGroup.ANALYTICS, setOf("io.sentry.android.core.SentryInitProvider"), markers = listOf("io/sentry/android/core")))
        val db = TrackerDatabase.parse(small("""{"n":"Sentry","s":["io.sentry.","com.joshdholtz.sentry"],"c":["Crash reporting"],"w":"https://sentry.io"}"""), curated)
        assertEquals(listOf("Sentry"), db.entries.map { it.name })
        val e = db.entry("Sentry")!!
        assertEquals(listOf("io/sentry/android/core", "io/sentry/", "com/joshdholtz/sentry"), e.markers)
        assertEquals("https://sentry.io", e.website)
        assertNotNull(e.curated)
    }

    @Test fun gleicherNameOhneAlias_wirdUnterscheidbar() {
        val curated = listOf(TrackerSdk("Foo", TrackerGroup.ADS, emptySet(), markers = listOf("com/foo/core")))
        val db = TrackerDatabase.parse(small("""{"n":"Foo","s":["org.other.foo."]}"""), curated)
        assertEquals(listOf("Foo", "Foo (Exodus)"), db.entries.map { it.name })
    }

    @Test fun matchComponents_manifestKlassen_markerUndKatalog() {
        val db = TrackerDatabase.parse(
            small("""{"n":"Foo Ads","s":["com.foo.ads."],"c":["Advertisement"]}"""),
            listOf(TrackerSdk("AF", TrackerGroup.ATTRIBUTION, setOf("com.appsflyer.SingleInstallBroadcastReceiver"), setOf("appsflyer.impl.AppsFlyerDeepLinkActivity")))
        )
        val hits = db.matchComponents(
            listOf("com.meine.App", "com.foo.ads.AdActivity", "com.appsflyer.SingleInstallBroadcastReceiver")
        )
        assertEquals(setOf("Foo Ads", "AF"), hits)
        assertEquals(setOf("AF"), db.matchComponents(listOf("com.meine.appsflyer.impl.AppsFlyerDeepLinkActivity")))
        assertTrue(db.matchComponents(listOf("com.meine.App", "com.foo.adsx.Y")).isEmpty())
        assertTrue(db.matchComponents(emptyList()).isEmpty())
    }

    // --- das echte Asset ---

    @Test fun asset_ladbar_undHatUmfang() {
        assertTrue("Asset fehlt: ${asset.absolutePath}", asset.exists())
        assertTrue("nur ${real.exodusCount}", real.exodusCount >= 400)
        assertTrue(real.size >= TrackerCatalog.sdks.size + 350)
        assertEquals(40, real.exodusCommit!!.length)
        assertNotNull(real.exodusFetched)
    }

    @Test fun asset_alleMarkerSauber_undNamenEindeutig() {
        assertEquals(real.entries.size, real.entries.map { it.name }.toSet().size)
        for (e in real.entries) {
            assertTrue(e.name, e.markers.isNotEmpty())
            for (m in e.markers) {
                assertTrue("${e.name}: $m", m.length >= 6)
                assertTrue("${e.name}: $m", m.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '/' || it == '_' || it == '$' })
                assertFalse("${e.name}: $m", m.contains("//"))
            }
        }
    }

    @Test fun asset_aliase_zeigenAufEchteEintraege_undKatalogBleibtErhalten() {
        val exodusNames = JsonNames.of(asset.readText())
        for ((own, theirs) in TrackerDatabase.ALIASES) {
            assertTrue("kein eigener Eintrag '$own'", TrackerCatalog.sdks.any { it.name == own })
            for (t in theirs) assertTrue("Exodus kennt '$t' nicht mehr (umbenannt?)", t in exodusNames)
            assertTrue(real.entry(own)!!.markers.size > TrackerCatalog.sdks.first { it.name == own }.markers.size)
            for (t in theirs.filter { it != own }) assertNull("'$t' darf nicht noch einmal einzeln auftauchen", real.entry(t))
        }
        for (sdk in TrackerCatalog.sdks) {
            val e = real.entry(sdk.name)!!
            assertTrue(e.markers.containsAll(sdk.markers))
            assertEquals(sdk, e.curated)
        }
    }

    @Test fun asset_keinUnbemerktesDuplikat_zumKuratiertenKatalog() {
        // Ein Exodus-Eintrag, dessen Marker einen eigenen Marker als Pfad-Praefix enthaelt (oder umgekehrt), meint
        // fast sicher dasselbe SDK und gehoert in ALIASES. Ausnahmen stehen hier mit Begruendung.
        val knownDifferent = setOf(
            "Google Tag Manager", // com/google/android/gms/tagmanager: eigenes Produkt, kein eigener Eintrag
            "Facebook Login", "Facebook Share", "Facebook Places", "Facebook Notifications", "Facebook Flipper",
            "AccountKit" // alle: andere Facebook-Bausteine als App-Events/Audience Network
        )
        val ownMarkers = TrackerCatalog.sdks.flatMap { s -> s.markers.map { it.trimEnd('/') to s.name } }
        val aliased = TrackerDatabase.ALIASES.values.flatten().toSet()
        val raw = TrackerDatabase.parse(asset.readText(), emptyList())
        val clashes = raw.entries.filter { it.name !in aliased && it.name !in knownDifferent }.mapNotNull { e ->
            val hit = e.markers.firstNotNullOfOrNull { m ->
                val mt = m.trimEnd('/')
                ownMarkers.firstOrNull { (o, _) -> mt == o || mt.startsWith("$o/") || o.startsWith("$mt/") }
            }
            hit?.let { "${e.name} ~ ${it.second}" }
        }
        assertTrue("Moegliche Duplikate zum eigenen Katalog, in ALIASES eintragen: $clashes", clashes.isEmpty())
    }

    @Test fun asset_erkenntBekannteSdks_imCode() {
        val dex = "Lcom/google/firebase/analytics/FirebaseAnalytics;\u0000Lcom/mixpanel/android/mpmetrics/X;\u0000Lcom/tealium/library/Tealium;\u0000Lcom/unity3d/ads/UnityAds;"
        val hits = real.matcher.find(ByteArrayInputStream(dex.toByteArray(Charsets.ISO_8859_1)))
        assertTrue(hits.toString(), "Firebase Analytics" in hits)
        assertTrue(hits.toString(), "Mixpanel" in hits)
        assertTrue(hits.toString(), "Tealium" in hits)
        assertTrue(hits.toString(), hits.any { it.contains("Unity", ignoreCase = true) })
    }

    @Test fun asset_eigeneKlassen_sindKeinTreffer() {
        val dex = listOf(
            "Lde/minipc/appopsshizuku/MainActivity;", "Lkotlin/jvm/internal/Intrinsics;", "Landroidx/appcompat/app/AppCompatActivity;",
            "Lcom/google/android/material/button/MaterialButton;", "Ljava/util/concurrent/Executors;", "Lrikka/shizuku/Shizuku;",
            "Lorg/jetbrains/annotations/NotNull;", "Lkotlinx/coroutines/Dispatchers;", "Landroid/os/Bundle;"
        ).joinToString("\u0000")
        val hits = real.matcher.find(ByteArrayInputStream(dex.toByteArray(Charsets.ISO_8859_1)))
        assertTrue(hits.toString(), hits.isEmpty())
    }

    /** Namen aus dem Asset ohne die Alias-/Merge-Logik. */
    private object JsonNames {
        fun of(json: String): Set<String> {
            val arr = org.json.JSONObject(json).getJSONArray("trackers")
            return (0 until arr.length()).mapTo(mutableSetOf()) { arr.getJSONObject(it).getString("n") }
        }
    }
}
