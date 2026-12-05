package de.uekala.schichtwerk.bg

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.uekala.schichtwerk.data.Prefs
import de.uekala.schichtwerk.data.Snapshot

/**
 * Knöpfe der Live-Anzeige. Pause, Fortsetzen und Kamera laufen über [PrintMonitorService]: Ein
 * Vordergrunddienst darf nach dem Tippen auf eine Benachrichtigung starten und hat – anders als ein
 * BroadcastReceiver – keine 10-Sekunden-Grenze, falls Home Assistant langsam antwortet.
 */
object LiveAktion {
    const val PAUSE = "de.uekala.schichtwerk.live.PAUSE"
    const val FORTSETZEN = "de.uekala.schichtwerk.live.FORTSETZEN"
    const val KAMERA = "de.uekala.schichtwerk.live.KAMERA"
    private const val AUSGEBLENDET = "de.uekala.schichtwerk.live.AUSGEBLENDET"

    /** Wie lange „… angefordert“ stehen bleibt, bis der Drucker den neuen Zustand meldet. */
    private const val WARTEN_MS = 90_000L

    private const val K_AUSGEBLENDET = "live_ausgeblendet_fuer"

    fun befehl(ctx: Context, aktion: String): PendingIntent = PendingIntent.getForegroundService(
        ctx, aktion.hashCode(),
        Intent(ctx, PrintMonitorService::class.java).setAction(aktion),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun ausgeblendetIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 0,
        Intent(ctx, Ausgeblendet::class.java).setAction(AUSGEBLENDET),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    // ---- Befehl unterwegs -------------------------------------------------------------------

    private class Offen(val aktion: String, val seit: Long)

    @Volatile
    private var offen: Offen? = null

    /** Merkt einen Befehl als unterwegs; false, wenn schon einer läuft (Doppeltippen). */
    @Synchronized
    fun starte(aktion: String): Boolean {
        val o = offen
        if (o != null && System.currentTimeMillis() - o.seit < WARTEN_MS) return false
        offen = Offen(aktion, System.currentTimeMillis())
        return true
    }

    fun fehlgeschlagen() {
        offen = null
    }

    /**
     * Text für einen noch nicht sichtbaren Befehl, z. B. „Pause angefordert …“; null, sobald der
     * Drucker den Zustand meldet oder die Wartezeit um ist. Wiederholt wird dabei nie etwas.
     */
    fun offen(s: Snapshot): String? {
        val o = offen ?: return null
        val erledigt = when (o.aktion) {
            PAUSE -> s.paused || !s.active
            FORTSETZEN -> !s.paused
            else -> true
        }
        if (erledigt || System.currentTimeMillis() - o.seit >= WARTEN_MS) {
            offen = null
            return null
        }
        return if (o.aktion == PAUSE) "Pause angefordert …" else "Fortsetzen angefordert …"
    }

    // ---- Weggewischt ------------------------------------------------------------------------

    /** True, wenn die Anzeige für genau diesen Druck weggewischt wurde. */
    fun ausgeblendet(ctx: Context, s: Snapshot): Boolean =
        s.active && Prefs.sp(ctx).getString(K_AUSGEBLENDET, null) == s.title

    /** Beim nächsten Druck (oder wenn die Live-Anzeige neu eingeschaltet wird) erscheint sie wieder. */
    fun zuruecksetzen(ctx: Context) {
        Prefs.sp(ctx).edit().remove(K_AUSGEBLENDET).apply()
    }

    /** Merkt sich, dass die Anzeige weggewischt wurde (Android 14+ erlaubt das auch bei Vordergrunddiensten). */
    class Ausgeblendet : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action != AUSGEBLENDET) return
            val s = Notifier.zuletzt ?: return
            if (s.active) Prefs.sp(ctx).edit().putString(K_AUSGEBLENDET, s.title).apply()
        }
    }
}
