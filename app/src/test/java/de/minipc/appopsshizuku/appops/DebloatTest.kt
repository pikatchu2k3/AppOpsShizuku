package de.minipc.appopsshizuku.appops

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebloatTest {

    private val json = """
        {"source":"UAD-ng","commit":"61fda8ba7b07aff0fb1351e705455ae3961fb868","fetched":"2026-12-05","count":6,
         "packages":{
          "com.a.rec":{"l":"Oem","r":"Recommended","d":"Bloat A"},
          "com.b.adv":{"l":"Google","r":"Advanced","d":"B","n":["com.c.exp"]},
          "com.c.exp":{"l":"Aosp","r":"Expert","d":"C","p":["com.b.adv"]},
          "com.d.unsafe":{"l":"Carrier","r":"Unsafe"},
          "com.e.weird":{"l":"Neu","r":"Irgendwas"},
          "com.f.norem":{"l":"Oem"},
          "kaputt":"kein Objekt"
         }}
    """.trimIndent()

    private val list = DebloatList.parse(json)

    private fun app(pkg: String, label: String = pkg, system: Boolean = true, enabled: Boolean = true) =
        InstalledApp(pkg, label, system, enabled)

    // ---- Parser ----

    @Test
    fun parserLiestFelderUndStufen() {
        val a = list.entries.getValue("com.a.rec")
        assertEquals(DebloatLevel.RECOMMENDED, a.level)
        assertEquals(DebloatOrigin.OEM, a.origin)
        assertEquals("Bloat A", a.description)
        assertEquals(DebloatLevel.ADVANCED, list.entries.getValue("com.b.adv").level)
        assertEquals(DebloatLevel.EXPERT, list.entries.getValue("com.c.exp").level)
        assertEquals(DebloatLevel.UNSAFE, list.entries.getValue("com.d.unsafe").level)
    }

    @Test
    fun unbekannteOderFehlendeStufeIstUnsafe() {
        // Im Zweifel nie vorauswaehlen und immer extra bestaetigen
        assertEquals(DebloatLevel.UNSAFE, list.entries.getValue("com.e.weird").level)
        assertEquals(DebloatLevel.UNSAFE, list.entries.getValue("com.f.norem").level)
        assertEquals(DebloatOrigin.UNKNOWN, list.entries.getValue("com.e.weird").origin)
    }

    @Test
    fun kaputteEintraegeWerdenUebersprungen() {
        assertFalse("kaputt" in list.entries)
        assertEquals(6, list.entries.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun ohnePackagesWirdGeworfen() {
        DebloatList.parse("""{"source":"x"}""")
    }

    @Test
    fun versionLabelIstKurz() {
        assertEquals("UAD-ng 61fda8b (2026-12-05)", list.versionLabel)
    }

    @Test
    fun abhaengigeAusBeidenRichtungen() {
        // b.adv: neededBy = [c.exp]; c.exp fuehrt b.adv zusaetzlich in dependencies
        assertEquals(setOf("com.c.exp"), list.dependentsOf("com.b.adv"))
        assertEquals(emptySet<String>(), list.dependentsOf("com.a.rec"))
        assertEquals(emptySet<String>(), list.dependentsOf("gibt.es.nicht"))
    }

    // ---- Kandidaten ----

    @Test
    fun kandidatenNurSystemUndAktiviertUndErlaubt() {
        val installed = listOf(
            app("com.a.rec", "Zeta"),
            app("com.b.adv", "Alpha"),
            app("com.c.exp", "Nutzer-App", system = false), // selbst installiert: nie anbieten
            app("com.d.unsafe", enabled = false),           // schon deaktiviert
            app("com.e.weird", "Gesperrt"),
            app("nicht.in.liste")
        )
        val c = Debloat.candidates(list, installed) { it == "com.e.weird" }
        assertEquals(listOf("com.a.rec", "com.b.adv"), c.map { it.pkg })
    }

    @Test
    fun kandidatenSortiertNachStufeDannName() {
        val installed = listOf(
            app("com.c.exp", "A"), app("com.b.adv", "Z"), app("com.a.rec", "M"), app("com.d.unsafe", "B")
        )
        val c = Debloat.candidates(list, installed) { false }
        assertEquals(
            listOf(DebloatLevel.RECOMMENDED, DebloatLevel.ADVANCED, DebloatLevel.EXPERT, DebloatLevel.UNSAFE),
            c.map { it.level }
        )
    }

    @Test
    fun kritischeUndGeschuetzteAppsKommenNieVor() {
        // Zusammenspiel mit UserRemoval: selbst wenn die Liste ein kritisches Paket "Recommended" nennt
        val crit = DebloatList.parse(
            """{"packages":{"com.android.systemui":{"l":"Aosp","r":"Recommended"},
                "com.x.ok":{"l":"Oem","r":"Recommended"},"com.me.app":{"l":"Oem","r":"Recommended"}}}"""
        )
        val installed = listOf(app("com.android.systemui"), app("com.x.ok"), app("com.me.app"))
        val c = Debloat.candidates(crit, installed) {
            UserRemoval.blockReason(it, "com.me.app", null, null) != null
        }
        assertEquals(listOf("com.x.ok"), c.map { it.pkg })
    }

    @Test
    fun leereNamenFallenAufPaketnamenZurueck() {
        val c = Debloat.candidates(list, listOf(app("com.a.rec", label = " "))) { false }
        assertEquals("com.a.rec", c.single().label)
    }

    @Test
    fun vorauswahlIstNurEmpfohlen() {
        val c = Debloat.candidates(
            list, listOf(app("com.a.rec"), app("com.b.adv"), app("com.c.exp"), app("com.d.unsafe"))
        ) { false }
        assertEquals(setOf("com.a.rec"), Debloat.defaultSelection(c))
    }

    // ---- Abhaengigkeits-Hinweise ----

    @Test
    fun hinweisNurFuerAbhaengigeDieAktivBleiben() {
        val enabled = setOf("com.b.adv", "com.c.exp")
        // b.adv ausgewaehlt, c.exp (braucht b.adv) bleibt -> Hinweis
        assertEquals(
            mapOf("com.b.adv" to listOf("com.c.exp")),
            Debloat.dependentsStaying(list, setOf("com.b.adv"), enabled)
        )
        // beide ausgewaehlt -> kein Hinweis
        assertTrue(Debloat.dependentsStaying(list, setOf("com.b.adv", "com.c.exp"), enabled).isEmpty())
        // Abhaengiger gar nicht aktiv -> kein Hinweis
        assertTrue(Debloat.dependentsStaying(list, setOf("com.b.adv"), setOf("com.b.adv")).isEmpty())
    }

    @Test
    fun unsafeZaehlung() {
        val c = Debloat.candidates(
            list, listOf(app("com.a.rec"), app("com.d.unsafe"), app("com.e.weird"))
        ) { false }
        assertEquals(2, Debloat.unsafeCount(c, setOf("com.a.rec", "com.d.unsafe", "com.e.weird")))
        assertEquals(0, Debloat.unsafeCount(c, setOf("com.a.rec")))
    }

    // ---- Auswahl ----

    private val cands = Debloat.candidates(
        list, listOf(app("com.a.rec"), app("com.b.adv"), app("com.c.exp")), { false }
    )

    @Test
    fun auswahlSchaltetEinzelneAppsAnUndAb() {
        val s = DebloatSelection(cands, Debloat.defaultSelection(cands))
        assertTrue(s.isSelected("com.a.rec"))
        s.toggle("com.a.rec")
        assertFalse(s.isSelected("com.a.rec"))
        s.toggle("com.b.adv")
        assertEquals(setOf("com.b.adv"), s.selected)
        s.toggle("unbekannt") // nicht bekannt: wirkungslos
        assertEquals(1, s.size)
    }

    @Test
    fun gruppenSchalterWirktNurAufSichtbares() {
        val s = DebloatSelection(cands)
        val visible = cands.filter { it.level != DebloatLevel.EXPERT }
        assertEquals(DebloatSelection.GroupState.NONE, s.groupState(visible))
        s.setAll(visible.map { it.pkg }, true)
        assertEquals(DebloatSelection.GroupState.ALL, s.groupState(visible))
        assertFalse("Verstecktes darf nicht mit angehakt werden", s.isSelected("com.c.exp"))
        s.toggle("com.a.rec")
        assertEquals(DebloatSelection.GroupState.SOME, s.groupState(visible))
        assertEquals(DebloatSelection.GroupState.NONE, s.groupState(emptyList()))
    }

    @Test
    fun vorlageErsetztAuswahlUndZaehltTreffer() {
        val s = DebloatSelection(cands, setOf("com.a.rec"))
        val matched = s.replaceWith(listOf("com.b.adv", "com.gibt.es.hier.nicht"))
        assertEquals(1, matched)
        assertEquals(setOf("com.b.adv"), s.selected)
    }

    @Test
    fun anfangsauswahlIgnoriertUnbekanntes() {
        assertEquals(setOf("com.a.rec"), DebloatSelection(cands, setOf("com.a.rec", "x.y")).selected)
    }

    // ---- Vorlagen ----

    @Test
    fun vorlagenJsonRundreise() {
        val t = listOf(
            DebloatTemplate("Basis", setOf("com.b", "com.a"), 5L),
            DebloatTemplate("Mehr", setOf("com.c"), 9L)
        )
        assertEquals(t, DebloatTemplates.fromJson(DebloatTemplates.toJson(t)))
    }

    @Test
    fun vorlagenParserIstTolerant() {
        assertTrue(DebloatTemplates.fromJson(null).isEmpty())
        assertTrue(DebloatTemplates.fromJson("").isEmpty())
        assertTrue(DebloatTemplates.fromJson("kein json").isEmpty())
        val t = DebloatTemplates.fromJson(
            """[{"name":"  ","packages":["a.b"]},{"packages":["a.b"]},{"name":"X"},
                {"name":"Ok","packages":["a.b","",5]},"muell"]"""
        )
        assertEquals(listOf("Ok"), t.map { it.name })
        assertEquals(setOf("a.b", "5"), t.single().packages) // Zahl wird zu Text, Leeres faellt weg
    }

    @Test
    fun vorlagenSindBegrenzt() {
        val longName = "n".repeat(500)
        val t = DebloatTemplates.fromJson(
            """[{"name":"$longName","packages":["a.b"]}]"""
        ).single()
        assertEquals(DebloatTemplates.MAX_NAME, t.name.length)
        val many = (1..DebloatTemplates.MAX_TEMPLATES + 10).joinToString(",", "[", "]") {
            """{"name":"t$it","packages":["a.b"]}"""
        }
        assertEquals(DebloatTemplates.MAX_TEMPLATES, DebloatTemplates.fromJson(many).size)
    }

    @Test
    fun gleicherNameErsetztDieVorlage() {
        val old = listOf(DebloatTemplate("A", setOf("x"), 1), DebloatTemplate("B", setOf("y"), 2))
        val out = DebloatTemplates.put(old, DebloatTemplate("B", setOf("z"), 3))
        assertEquals(listOf("B", "A"), out.map { it.name })
        assertEquals(setOf("z"), out.first().packages)
    }

    // ---- Ausweich-Kette fuer Sammelaktionen ----

    @Test
    fun sammelaktionBleibtBeimDeaktivieren() {
        val steps = DisableChain.steps(DisableChain.Step.DISABLE_USER, DisableChain.BULK_LAST_STEP)
        assertEquals(listOf(DisableChain.Step.DISABLE_USER, DisableChain.Step.DISABLE_UNTIL_USED), steps)
        // Nie ungefragt entfernen, verstecken oder neutralisieren
        assertFalse(DisableChain.Step.REMOVE_FOR_USER in steps)
        assertFalse(DisableChain.Step.HIDE_AS_OWNER in steps)
        assertFalse(DisableChain.Step.NEUTRALIZE in steps)
    }

    @Test
    fun ketteOhneGrenzeIstUnveraendert() {
        assertEquals(DisableChain.ORDER, DisableChain.steps())
        // Einzel-App-Weg (BehaviorFragment): ab "bis zur Nutzung" bis zum Ende
        assertEquals(
            DisableChain.ORDER.drop(1),
            DisableChain.steps(from = DisableChain.Step.DISABLE_UNTIL_USED)
        )
        assertTrue(DisableChain.steps(DisableChain.Step.NEUTRALIZE, DisableChain.Step.DISABLE_USER).isEmpty())
    }

    // ---- Das echte Asset (von scripts/sync-uad.py erzeugt) ----

    @Test
    fun echtesAssetIstGueltigUndPlausibel() {
        val f = File("src/main/assets/${DebloatList.ASSET}")
        assertTrue("Asset fehlt: ${f.absolutePath}", f.exists())
        val real = DebloatList.parse(f.readText())
        assertEquals("UAD-ng", real.source)
        assertTrue("Commit muss ein voller SHA sein", Regex("[0-9a-f]{40}").matches(real.commit))
        assertTrue("Datum fehlt", Regex("\\d{4}-\\d{2}-\\d{2}").matches(real.fetched))
        assertTrue("unplausibel wenige Eintraege: ${real.entries.size}", real.entries.size > 3000)
        // Jede Stufe kommt vor, und keine Stufe ist stillschweigend "Unsafe" geworden, weil sie unbekannt war
        val raw = org.json.JSONObject(f.readText()).getJSONObject("packages")
        val unsafeInFile = raw.keys().asSequence().count { raw.getJSONObject(it).optString("r") == "Unsafe" }
        assertEquals(unsafeInFile, real.entries.values.count { it.level == DebloatLevel.UNSAFE })
        assertTrue(DebloatLevel.values().all { lvl -> real.entries.values.any { it.level == lvl } })
        assertTrue(real.entries.values.none { it.origin == DebloatOrigin.UNKNOWN })
        assertNotNull(real.entries["com.android.systemui"])
    }

    @Test
    fun echtesAssetKritischeSystemteileWerdenNieAngeboten() {
        val real = DebloatList.parse(File("src/main/assets/${DebloatList.ASSET}").readText())
        // Alles, was UserRemoval als kritisch kennt, und stehe es in der Liste auf "Recommended": nie ein Kandidat
        val installed = UserRemoval.CRITICAL.map { InstalledApp(it, it, system = true, enabled = true) }
        val c = Debloat.candidates(real, installed) { UserRemoval.blockReason(it, "me", null, null) != null }
        assertTrue("Kritische Pakete im Angebot: ${c.map { it.pkg }}", c.isEmpty())
    }
}
