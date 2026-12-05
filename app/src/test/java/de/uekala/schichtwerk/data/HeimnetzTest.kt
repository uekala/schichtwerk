package de.uekala.schichtwerk.data

import de.uekala.schichtwerk.data.Heimnetz.Lage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeimnetzTest {
    private val heim = setOf("Zuhause")

    @Test
    fun ohneHeimWlanGiltJedesWlanWieBisher() {
        assertEquals(Lage.HEIMNETZ, Heimnetz.bewerten(wlan = true, mobil = false, heim = emptySet(), ssid = "Hotel", netzBestaetigt = false))
        assertEquals(Lage.HEIMNETZ, Heimnetz.bewerten(wlan = true, mobil = false, heim = emptySet(), ssid = null, netzBestaetigt = false))
    }

    @Test
    fun heimWlanAmNamenErkannt() {
        assertEquals(Lage.HEIMNETZ, Heimnetz.bewerten(true, false, heim, "Zuhause", false))
        assertEquals(Lage.FREMDES_WLAN, Heimnetz.bewerten(true, false, heim, "Hotel", false))
        // Ein anderer Name zählt, auch wenn das Netz zuvor bestätigt war.
        assertEquals(Lage.FREMDES_WLAN, Heimnetz.bewerten(true, false, heim, "Hotel", true))
    }

    @Test
    fun ohneLesbarenNamenZaehltDasBestaetigteNetz() {
        assertEquals(Lage.HEIMNETZ, Heimnetz.bewerten(true, false, heim, null, true))
        assertEquals(Lage.FREMDES_WLAN, Heimnetz.bewerten(true, false, heim, null, false))
    }

    @Test
    fun mobilUndOhneNetz() {
        assertEquals(Lage.MOBIL, Heimnetz.bewerten(false, true, heim, null, true))
        assertEquals(Lage.UNBEKANNT, Heimnetz.bewerten(false, false, heim, null, false))
    }

    @Test
    fun ssidOhneAnfuehrungszeichen() {
        assertEquals("Mein WLAN", Heimnetz.ssidBereinigen("\"Mein WLAN\""))
        assertNull(Heimnetz.ssidBereinigen("<unknown ssid>"))
        assertNull(Heimnetz.ssidBereinigen("\"\""))
    }

    @Test
    fun tunnelAdressenBrauchenKeinHeimWlan() {
        for (h in listOf("100.71.35.44", "127.0.0.1", "localhost", "[::1]")) assertTrue(h, Klartext.getunnelt(h))
        for (h in listOf("192.168.50.13", "10.0.0.5", "homeassistant", "drucker.local", "100.128.0.1")) assertFalse(h, Klartext.getunnelt(h))
    }
}
