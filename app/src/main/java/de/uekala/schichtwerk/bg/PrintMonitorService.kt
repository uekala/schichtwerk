package de.uekala.schichtwerk.bg

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import de.uekala.schichtwerk.data.HaFehler
import de.uekala.schichtwerk.data.Ids
import de.uekala.schichtwerk.data.NichtImHeimnetz
import de.uekala.schichtwerk.data.Prefs
import de.uekala.schichtwerk.data.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Läuft nur, solange ein Druck aktiv ist: fragt Home Assistant alle 15 Sekunden ab,
 * hält die Dauerbenachrichtigung und das Widget aktuell und beendet sich danach selbst.
 */
class PrintMonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    @Volatile
    private var last: Snapshot? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, Notifier.ID_LIVE, Notifier.live(this, last ?: Notifier.zuletzt), type)
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        if (job == null) job = scope.launch { loop() }
        when (intent?.action) {
            LiveAktion.PAUSE -> befehl(LiveAktion.PAUSE, Ids.BTN_PAUSE, "Pause")
            LiveAktion.FORTSETZEN -> befehl(LiveAktion.FORTSETZEN, Ids.BTN_RESUME, "Fortsetzen")
            LiveAktion.KAMERA -> scope.launch { kamera() }
        }
        return START_STICKY
    }

    /**
     * Schickt einen Knopfdruck aus der Live-Anzeige genau einmal an Home Assistant. Kein erneuter
     * Versuch – auch nicht bei Zeitüberschreitung, weil der erste schon angekommen sein kann.
     * Doppeltippen wird verworfen, solange der Befehl unterwegs ist.
     */
    private fun befehl(aktion: String, button: String, name: String) {
        if (!LiveAktion.starte(aktion)) return
        val vorher = last ?: Notifier.zuletzt
        Notifier.showLive(this, vorher)
        scope.launch {
            val client = Prefs.client(this@PrintMonitorService)
            if (client == null) {
                LiveAktion.fehlgeschlagen()
                Notifier.showLive(this@PrintMonitorService, vorher)
                return@launch
            }
            try {
                client.press(button)
                // Kurz warten und den neuen Stand holen, statt bis zur nächsten Runde zu warten.
                delay(3_000)
                runCatching { client.snapshot() }.getOrNull()?.takeIf { it.active }?.let { s ->
                    last = s
                    Notifier.showLive(this@PrintMonitorService, s)
                }
            } catch (e: Exception) {
                LiveAktion.fehlgeschlagen()
                Notifier.showLive(this@PrintMonitorService, last ?: vorher)
                Notifier.befehlFehlgeschlagen(
                    this@PrintMonitorService,
                    "$name hat nicht geklappt",
                    "${grund(e)}. Nichts wird automatisch wiederholt – bitte selbst nachsehen und ggf. erneut tippen.",
                )
            }
        }
    }

    /** Holt ein Kamerabild und zeigt es als eigene Benachrichtigung. */
    private suspend fun kamera() {
        val client = Prefs.client(this) ?: return
        val bild = runCatching { client.cameraImage(Ids.CAMERA) }.getOrNull()
        Notifier.kamera(this, bild, (last ?: Notifier.zuletzt)?.title ?: "Kamera")
    }

    private fun grund(e: Exception): String = when (e) {
        is NichtImHeimnetz -> "Nicht im eigenen WLAN und keine externe Adresse"
        is HaFehler -> e.message ?: "Home Assistant meldet einen Fehler"
        is java.net.SocketTimeoutException, is java.io.InterruptedIOException ->
            "Zeitüberschreitung – ob der Befehl ankam, ist unklar"
        else -> "Home Assistant nicht erreichbar"
    }

    private suspend fun loop() {
        var idle = 0
        var fehler = 0
        var seit: Long? = null
        while (scope.isActive) {
            val client = Prefs.client(this)
            if (client == null || !Prefs.live(this)) break
            try {
                val s = client.snapshot()
                fehler = 0
                seit = null
                Notifier.stoerungBehoben(this)
                Monitor.process(this, s, client)
                PrinterWidget.render(this, s)
                if (s.active) {
                    idle = 0
                    last = s
                    Notifier.showLive(this, s)
                } else if (s.online && ++idle >= 2) {
                    break
                }
            } catch (e: HaFehler) {
                if (e.tokenAbgelehnt) {
                    // Ein abgelehntes Token wird nicht von selbst wieder gültig – nicht weiter anfragen.
                    Notifier.stoerung(this, "Live-Anzeige beendet", "${e.message} – in der App neu verbinden")
                    break
                }
                val ab = seit ?: System.currentTimeMillis()
                seit = ab
                if (aufgeben(++fehler, ab)) break
            } catch (e: Exception) {
                // Netz kurz weg: Anzeige stehen lassen und weiter versuchen – aber nicht endlos.
                val ab = seit ?: System.currentTimeMillis()
                seit = ab
                if (aufgeben(++fehler, ab)) break
            }
            delay(15_000)
        }
        running = false
        job = null
        last = null
        LiveAktion.zuruecksetzen(this)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Nach [STOERUNG_ANZEIGEN] Fehlschlägen in Folge zeigt die Live-Anzeige, seit wann keine Daten
     * kommen; nach [STOERUNG_AUFGEBEN] (etwa 10 Minuten) beendet sich der Dienst und meldet das einmal.
     * Der 15-Minuten-Job startet ihn wieder, sobald Home Assistant antwortet und noch gedruckt wird.
     */
    private fun aufgeben(fehler: Int, seit: Long): Boolean {
        val uhr = java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY).format(java.util.Date(seit))
        if (fehler >= STOERUNG_AUFGEBEN) {
            Notifier.stoerung(this, "Live-Anzeige beendet", "Home Assistant antwortet seit $uhr nicht")
            return true
        }
        if (fehler >= STOERUNG_ANZEIGEN) Notifier.showLive(this, last, "Keine Verbindung seit $uhr")
        return false
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val STOERUNG_ANZEIGEN = 4
        private const val STOERUNG_AUFGEBEN = 40

        /** Startet den Dienst; gibt false zurück, wenn Android den Start aus dem Hintergrund verweigert. */
        @Volatile
        var running = false
            private set

        fun start(ctx: Context): Boolean = if (running) true else try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, PrintMonitorService::class.java))
            true
        } catch (e: Exception) {
            false
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, PrintMonitorService::class.java))
        }
    }
}
