package de.uekala.schichtwerk.bg

import de.uekala.schichtwerk.data.Ent
import de.uekala.schichtwerk.data.Ids
import de.uekala.schichtwerk.data.Snapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LiveAktionTest {

    private fun stand(druckt: Boolean, pausiert: Boolean) = Snapshot(
        mapOf(
            Ids.PRINTING to Ent(if (druckt) "on" else "off", null),
            Ids.PAUSED to Ent(if (pausiert) "on" else "off", null),
        )
    )

    @Before
    fun leeren() = LiveAktion.fehlgeschlagen()

    @Test
    fun pauseBleibtAngefordertBisDerDruckerPausiert() {
        assertTrue(LiveAktion.starte(LiveAktion.PAUSE))
        assertEquals("Pause angefordert …", LiveAktion.offen(stand(druckt = true, pausiert = false)))
        assertNull(LiveAktion.offen(stand(druckt = false, pausiert = true)))
        // Erledigt ist erledigt – auch ein späterer Stand ohne Pause holt den Hinweis nicht zurück.
        assertNull(LiveAktion.offen(stand(druckt = true, pausiert = false)))
    }

    @Test
    fun doppeltippenSchicktNichtZweimal() {
        assertTrue(LiveAktion.starte(LiveAktion.PAUSE))
        assertFalse(LiveAktion.starte(LiveAktion.PAUSE))
        assertFalse(LiveAktion.starte(LiveAktion.FORTSETZEN))
    }

    @Test
    fun nachFehlschlagDarfManErneutTippen() {
        assertTrue(LiveAktion.starte(LiveAktion.PAUSE))
        LiveAktion.fehlgeschlagen()
        assertNull(LiveAktion.offen(stand(druckt = true, pausiert = false)))
        assertTrue(LiveAktion.starte(LiveAktion.PAUSE))
    }

    @Test
    fun fortsetzenIstErledigtSobaldNichtMehrPausiert() {
        assertTrue(LiveAktion.starte(LiveAktion.FORTSETZEN))
        assertEquals("Fortsetzen angefordert …", LiveAktion.offen(stand(druckt = false, pausiert = true)))
        assertNull(LiveAktion.offen(stand(druckt = true, pausiert = false)))
    }

    @Test
    fun druckEndeBeendetAuchEinePauseAnforderung() {
        assertTrue(LiveAktion.starte(LiveAktion.PAUSE))
        assertNull(LiveAktion.offen(stand(druckt = false, pausiert = false)))
    }
}
