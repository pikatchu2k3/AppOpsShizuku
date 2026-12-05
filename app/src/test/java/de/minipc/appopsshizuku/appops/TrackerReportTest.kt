package de.minipc.appopsshizuku.appops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackerReportTest {

    private val db = TrackerDatabase.parse(
        """{"trackers":[
            {"n":"Zeta Ads","s":["com.zeta.ads."],"c":["Advertisement"]},
            {"n":"alpha Stats","s":["com.alpha.stats."],"c":["Analytics"]},
            {"n":"Beta Stats","s":["com.beta.stats."],"c":["Analytics"]},
            {"n":"Wo","s":["com.wo.loc."],"c":["Location"]},
            {"n":"Egal","s":["com.egal.sdk."]}
        ]}""",
        emptyList()
    )

    @Test fun nurTreffer_sortiertNachAbschnittUndName() {
        val hits = TrackerReport.hits(db, manifest = setOf("Beta Stats", "Nicht da"), code = setOf("alpha Stats", "Zeta Ads", "Egal"))
        assertEquals(listOf("Zeta Ads", "alpha Stats", "Beta Stats", "Egal"), hits.map { it.entry.name })
        assertTrue(hits.first { it.entry.name == "Beta Stats" }.inManifest)
        assertFalse(hits.first { it.entry.name == "Beta Stats" }.inCode)
        assertTrue(hits.first { it.entry.name == "alpha Stats" }.inCode)
    }

    @Test fun beides_wirdEinmalGelistet() {
        val hits = TrackerReport.hits(db, setOf("Wo"), setOf("Wo"))
        assertEquals(1, hits.size)
        assertTrue(hits[0].inManifest && hits[0].inCode)
    }

    @Test fun gruppen_lassenLeereWeg_undFolgenDerReihenfolge() {
        val g = TrackerReport.grouped(TrackerReport.hits(db, emptySet(), setOf("Egal", "Wo", "Zeta Ads")))
        assertEquals(listOf(TrackerKind.ADS, TrackerKind.LOCATION, TrackerKind.OTHER), g.map { it.first })
        assertTrue(TrackerReport.grouped(emptyList()).isEmpty())
    }

    @Test fun jedeArt_hatEinenPlatzInDerReihenfolge() {
        assertEquals(TrackerKind.values().toSet(), TrackerReport.KIND_ORDER.toSet())
        assertEquals(TrackerKind.values().size, TrackerReport.KIND_ORDER.size)
    }
}
