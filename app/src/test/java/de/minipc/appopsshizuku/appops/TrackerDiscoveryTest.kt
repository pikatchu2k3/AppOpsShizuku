package de.minipc.appopsshizuku.appops

import de.minipc.appopsshizuku.appops.TrackerDiscovery.ReasonKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackerDiscoveryTest {

    private val db = TrackerDatabase.curatedOnly()

    private fun input(
        own: String = "org.example.myapp",
        components: Set<String> = emptySet(),
        keys: Set<String> = emptySet(),
        libs: Set<String> = emptySet(),
        packages: Map<String, Int> = emptyMap(),
        hosts: Map<String, Int> = emptyMap()
    ) = TrackerDiscovery.Input(own, components, keys, libs, packages, hosts)

    private fun run(i: TrackerDiscovery.Input) = TrackerDiscovery.analyze(i, db)

    @Test fun leereEingabe_nichtsAuffaelliges() {
        val r = run(input())
        assertTrue(r.isEmpty)
        assertTrue(r.libraries.isEmpty())
        assertFalse(r.obfuscated)
    }

    @Test fun trackerWortImPaket_istAuffaellig() {
        val r = run(input(packages = mapOf("com/newvendor/analytics/core" to 12, "com/newvendor/analytics/net" to 4)))
        assertEquals(listOf("com.newvendor.analytics"), r.findings.map { it.root })
        assertEquals(ReasonKind.KEYWORD, r.findings[0].reasons[0].kind)
        assertEquals("analytic", r.findings[0].reasons[0].arg)
        assertTrue(r.libraries.isEmpty()) // steht schon bei den Auffaelligen
    }

    @Test fun eigeneApp_harmloseUndBekannteBibliotheken_werdenAbgezogen() {
        val r = run(
            input(
                own = "org.example.myapp",
                packages = mapOf(
                    "org/example/myapp/analytics" to 30,       // eigener Code
                    "org/example/tracking/x" to 5,             // gleicher Anbieter
                    "androidx/analytics/foo" to 9,             // Plattform
                    "okhttp3/internal/tracking" to 3,          // harmlose Bibliothek
                    "com/segment/analytics/integrations" to 9  // bekannter Tracker (Katalog)
                )
            )
        )
        assertTrue(r.findings.toString(), r.findings.isEmpty())
        assertTrue(r.libraries.isEmpty())
    }

    @Test fun eigenerBestandteil_mitAbweichendemNamensraum_zaehltAlsEigen() {
        // applicationId com.fsck.k9, Code unter app.k9mail: das Token "k9" steckt im Segment
        val r = run(input(own = "com.fsck.k9", packages = mapOf("app/k9mail/analytics" to 20)))
        assertTrue(r.findings.isEmpty())
    }

    @Test fun schluesselImManifest_passtZumPaket() {
        val r = run(
            input(
                keys = setOf("com.zorbo.sdk.API_KEY", "com.zorbo.sdk.mode"),
                packages = mapOf("com/zorbo/sdk/core" to 40, "com/zorbo/sdk/ui" to 10)
            )
        )
        assertEquals(1, r.findings.size)
        val f = r.findings[0]
        assertEquals("com.zorbo.sdk", f.root)
        assertTrue(f.reasons.any { it.kind == ReasonKind.KEY && it.arg == "com.zorbo.sdk.API_KEY" })
        assertTrue(r.sdkKeys.isEmpty())
    }

    @Test fun schluesselOhnePaket_stehtEinzeln_bekannteUndPlattformSchluesselNicht() {
        val r = run(
            input(
                keys = setOf(
                    "io.mystery.APP_TOKEN", "com.google.android.geo.API_KEY", "com.google.firebase.messaging.default_notification_icon",
                    "com.segment.write_key", "androidx.startup.token", "org.example.myapp.API_KEY", "com.zorbo.sdk.mode"
                )
            )
        )
        assertEquals(listOf("io.mystery.APP_TOKEN"), r.sdkKeys)
    }

    @Test fun trackerAdresse_passtZumPaket_oderStehtEinzeln() {
        val r = run(
            input(
                packages = mapOf("com/zorbo/sdk/core" to 40),
                hosts = mapOf("events.zorbo.com" to 3, "telemetry.other.net" to 2, "docs.sentry.io" to 4, "issuetracker.google.com" to 1, "api.example.com" to 9)
            )
        )
        assertEquals(listOf("com.zorbo.sdk"), r.findings.map { it.root })
        assertTrue(r.findings[0].reasons.any { it.kind == ReasonKind.HOST && it.arg == "events.zorbo.com" })
        assertEquals(listOf("telemetry.other.net"), r.hosts)
    }

    @Test fun hintergrundKomponente_ohneStarkesSignal_kommtInStufeZwei() {
        val r = run(
            input(
                components = setOf("com.fremd.sync.SyncService", "com.fremd.sync.Receiver", "androidx.work.impl.Foo", "org.example.myapp.Own"),
                packages = mapOf("com/fremd/sync/core" to 25)
            )
        )
        assertTrue(r.findings.isEmpty())
        assertEquals(listOf("com.fremd.sync"), r.components)
        assertTrue(r.libraries.any { it.first == "com.fremd.sync" })
        assertFalse(r.isEmpty)
    }

    @Test fun komponenteMitTrackerWort_istAuffaelligUndTraegtKomponentenGrund() {
        val r = run(input(components = setOf("com.newvendor.tracking.TrackService")))
        assertEquals("com.newvendor.tracking", r.findings.single().root)
        assertTrue(r.findings.single().reasons.any { it.kind == ReasonKind.COMPONENTS })
    }

    @Test fun nativeBibliothek_nurAlsZusatzBeiStarkemSignal() {
        val strong = run(input(packages = mapOf("com/zorbo/analytics/core" to 6), libs = setOf("zorbo-native")))
        assertTrue(strong.findings.single().reasons.any { it.kind == ReasonKind.NATIVE })
        val weak = run(input(packages = mapOf("com/zorbo/core/x" to 60), libs = setOf("zorbo-native")))
        assertTrue(weak.findings.isEmpty())
    }

    @Test fun verschleierung_wirdErkannt_undVerschleierteWerdenNichtBewertet() {
        val pk = HashMap<String, Int>()
        for (c in 'a'..'z') pk["a/b/$c"] = 10 // lauter kurze Segmente: 260 Typnamen
        pk["com/zorbo/core/x"] = 30
        val r = run(input(packages = pk))
        assertTrue(r.obfuscated)
        assertTrue(r.findings.isEmpty())
        assertTrue(r.libraries.none { it.first.startsWith("a.") })
    }

    @Test fun bestandsliste_nachGroesse_unddeckelung() {
        val pk = (1..200).associate { "com/lib$it/sdk/x" to it }
        val r = run(input(packages = pk))
        assertEquals(80, r.libraries.size)
        assertEquals("com.lib200.sdk", r.libraries.first().first)
        assertEquals(200, r.libraries.first().second)
        assertTrue(r.libraries.zipWithNext().all { (a, b) -> a.second >= b.second })
    }

    @Test fun reihenfolge_starkeVorSchwachen() {
        val r = run(
            input(
                keys = setOf("com.zorbo.APP_ID"),
                components = setOf("com.zorbo.sdk.S"),
                packages = mapOf("com/zorbo/sdk/a" to 9, "com/newvendor/tracking/x" to 3)
            )
        )
        assertEquals(listOf("com.zorbo.sdk", "com.newvendor.tracking"), r.findings.map { it.root })
        assertTrue(r.findings[0].score > r.findings[1].score)
    }

    @Test fun ohneEigenenPaketnamen_wirdNichtsAlsEigenAbgezogen() {
        // APK, deren Manifest nicht lesbar war: ownPackage = ""
        val r = run(input(own = "", keys = setOf("io.mystery.APP_TOKEN"), packages = mapOf("com/newvendor/analytics/core" to 5)))
        assertEquals(listOf("com.newvendor.analytics"), r.findings.map { it.root })
        assertEquals(listOf("io.mystery.APP_TOKEN"), r.sdkKeys)
    }

    @Test fun kurzerTeilDesEigenenNamens_nurAmSegmentAnfang() {
        // App "com.example.tv": "tv" darf "tvsdk" abziehen (Anfang), aber nicht "nativetracking" o. ae.
        val r = run(input(own = "com.acme.tv", packages = mapOf("com/tvsdk/analytics/x" to 5, "com/natvtracking/sdk/x" to 5)))
        assertEquals(listOf("com.natvtracking.sdk"), r.findings.map { it.root })
    }

    @Test fun eigenerSchluessel_mitPunktGrenze() {
        // "org.example.myappx.API_KEY" gehoert NICHT zu "org.example.myapp"
        val r = run(input(own = "org.example.myapp", keys = setOf("org.example.myapp.API_KEY", "org.example.myappx.API_KEY")))
        assertEquals(listOf("org.example.myappx.API_KEY"), r.sdkKeys)
    }
}
