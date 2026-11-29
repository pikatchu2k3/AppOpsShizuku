package de.minipc.appopsshizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PackageSignerTest {
    @Test fun fingerabdruckIstStabilSortiertUndUnterscheidetZertifikate() {
        assertNull(PackageSigner.fingerprintOf(emptyList()))
        val a = byteArrayOf(1, 2, 3); val b = byteArrayOf(4, 5, 6)
        assertEquals(PackageSigner.fingerprintOf(listOf(a, b)), PackageSigner.fingerprintOf(listOf(b, a)))
        assertNotEquals(PackageSigner.fingerprintOf(listOf(a)), PackageSigner.fingerprintOf(listOf(b)))
        assertEquals(64, PackageSigner.fingerprintOf(listOf(a))!!.length)
    }
}
