package de.minipc.appopsshizuku.vault

import de.minipc.appopsshizuku.stealth.BinaryXmlTestData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class VaultPinTest {
    private val salt = ByteArray(16) { it.toByte() }

    @Test fun richtigePinPasstFalscheNicht() {
        val h = VaultPin.hash("12345", salt)
        assertTrue(VaultPin.verify("12345", salt, h))
        assertFalse(VaultPin.verify("12346", salt, h))
        assertFalse(VaultPin.verify("1234", salt, h))
    }

    @Test fun hashIstDeterministischUndSaltAbhaengig() {
        assertArrayEquals(VaultPin.hash("4711", salt), VaultPin.hash("4711", salt))
        assertFalse(VaultPin.hash("4711", salt).contentEquals(VaultPin.hash("4711", VaultPin.newSalt())))
        assertEquals(32, VaultPin.hash("4711", salt).size)
    }

    @Test fun pinFormat() {
        assertTrue(VaultPin.isValid("1234"))
        assertTrue(VaultPin.isValid("1234567890"))
        assertFalse(VaultPin.isValid("123"))
        assertFalse(VaultPin.isValid("12345678901"))
        assertFalse(VaultPin.isValid("12a4"))
        assertFalse(VaultPin.isValid("12.4"))
        // Ungueltiges Format wird gar nicht erst gehasht
        assertFalse(VaultPin.verify("123", salt, VaultPin.hash("123", salt)))
    }
}

class VaultStoreTest {
    private val a = VaultEntry("org.example.a", "org.example.a.MainActivity")
    private val b = VaultEntry("org.example.b.stealth", "org.example.b.stealth.Launch")

    @Test fun mehrereEintraegeUeberlebenHinUndRueck() =
        assertEquals(listOf(a, b), VaultStore.decode(VaultStore.encode(listOf(a, b))))

    @Test fun leerUndKaputtErgebenKeineEintraege() {
        assertEquals(emptyList<VaultEntry>(), VaultStore.decode(null))
        assertEquals(emptyList<VaultEntry>(), VaultStore.decode(""))
        assertEquals(listOf(a), VaultStore.decode("muell\n/nurklasse\nnurpaket/\n" + VaultStore.encode(listOf(a))))
    }

    @Test fun erneuterPatchErsetztEintragDesPakets() {
        val a2 = a.copy(cls = "org.example.a.Other")
        assertEquals(listOf(b, a2), VaultStore.withEntry(listOf(a, b), a2))
        assertEquals(listOf(a, b), VaultStore.withEntry(listOf(a), b))
    }

    private fun manifest(launcher: Boolean) = BinaryXmlTestData.compile(
        """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.example.app">
            <application>
                <activity android:name=".Main" android:exported="true">
                    ${if (launcher) """<intent-filter>
                        <action android:name="android.intent.action.MAIN"/>
                        <category android:name="android.intent.category.LAUNCHER"/>
                    </intent-filter>""" else ""}
                </activity>
            </application>
        </manifest>
        """.trimIndent()
    )

    @Test fun zielBeimKlonNeuesPaketOriginalKlasse() {
        val asked = mutableListOf<Pair<String, String>>()
        val t = VaultStore.resolveTarget(manifest(true), "com.example.app.stealth") { p, c -> asked += p to c; true }
        assertEquals(VaultStore.Target.Ok("com.example.app.stealth", "com.example.app.Main"), t)
        // Startbarkeit wird genau fuer das gespeicherte Ziel geprueft
        assertEquals(listOf("com.example.app.stealth" to "com.example.app.Main"), asked)
        assertEquals(VaultStore.Target.Ok("com.example.app", "com.example.app.Main"),
            VaultStore.resolveTarget(manifest(true), null) { _, _ -> true })
    }

    @Test fun nichtStartbarOderOhneLauncherKeinEintrag() {
        assertEquals(VaultStore.Target.NotLaunchable("com.example.app.stealth", "com.example.app.Main"),
            VaultStore.resolveTarget(manifest(true), "com.example.app.stealth") { _, _ -> false })
        assertEquals(VaultStore.Target.NoLauncher, VaultStore.resolveTarget(manifest(false), "com.example.app.stealth") { _, _ -> true })
    }
}

class CalculatorTest {
    private fun ev(s: String) = Calculator.eval(s)?.let { Calculator.format(it) }

    private fun type(keys: String) = Calculator().apply { keys.forEach { press(it) } }

    @Test fun punktVorStrich() {
        assertEquals("14", ev("2+3×4"))
        assertEquals("−10", ev("2−3×4"))
        assertEquals("5", ev("10÷4×2"))
        assertEquals("1.5", ev("1+1÷2"))
    }

    @Test fun vorzeichenProzentUndDezimal() {
        assertEquals("−6", ev("−2×3"))
        assertEquals("6", ev("−2×−3"))
        assertEquals("0.5", ev("50%"))
        assertEquals("0.3", ev("0.1+0.2"))
        assertEquals("0.333333333333", ev("1÷3"))
        assertEquals("1E+20", ev("10000000000×10000000000"))
    }

    @Test fun ungueltigeEingabenErgebenNull() {
        assertNull(Calculator.eval(""))
        assertNull(Calculator.eval("1÷0"))
        assertNull(Calculator.eval("2+"))
        assertNull(Calculator.eval("×2"))
        assertNull(Calculator.eval("1.2.3"))
        assertEquals(BigDecimal("12345"), Calculator.eval("12345"))
    }

    @Test fun tastenfolgen() {
        assertEquals("2+3", type("2++3").expr)
        assertEquals("2×3", type("2+×3").expr)
        assertEquals("0.5", type(".5").expr)
        assertEquals("1.5", type("1..5").expr)
        assertEquals("−", type("+−").expr)
        assertEquals("5+−3", type("5+3±").expr)
        assertEquals("5+3", type("5+3±±").expr)
        assertEquals("−7", type("7±").expr)
    }

    @Test fun nachGleichRechnetOperatorWeiterUndZifferBeginntNeu() {
        val c = type("2+3")
        assertEquals("5", c.evaluate())
        c.press('×'); c.press('2')
        assertEquals("10", c.evaluate())
        c.press('7')
        assertEquals("7", c.expr)
        c.backspace()
        assertEquals("", c.expr)
    }

    @Test fun fehlerLaesstEingabeStehen() {
        val c = type("1÷0")
        assertNull(c.evaluate())
        assertEquals("1÷0", c.expr)
    }
}
