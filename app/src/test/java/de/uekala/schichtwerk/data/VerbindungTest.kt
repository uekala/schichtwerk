package de.uekala.schichtwerk.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class VerbindungTest {

    @Test
    fun befehlNurWiederholenWennErSicherNichtAnkam() {
        val nichtGesendet = listOf(
            UnknownHostException("ha.example"), ConnectException("refused"), NichtImHeimnetz("192.168.50.13"),
            SSLHandshakeException("handshake"), SocketTimeoutException("connect timed out"),
        )
        for (e in nichtGesendet) assertTrue(e.toString(), nichtGesendet(e))

        // Nach dem Senden: Home Assistant kann den Befehl schon ausgeführt haben.
        val vielleichtAngekommen = listOf(
            SocketTimeoutException("Read timed out"), SocketTimeoutException("timeout"),
            InterruptedIOException("timeout"), IOException("unexpected end of stream"),
        )
        for (e in vielleichtAngekommen) assertFalse(e.toString(), nichtGesendet(e))
    }

    @Test
    fun tokenAbgelehntNurBei401Und403() {
        assertTrue(HaFehler(401).tokenAbgelehnt)
        assertTrue(HaFehler(403).tokenAbgelehnt)
        assertFalse(HaFehler(404).tokenAbgelehnt)
        assertFalse(HaFehler(500).tokenAbgelehnt)
    }
}
