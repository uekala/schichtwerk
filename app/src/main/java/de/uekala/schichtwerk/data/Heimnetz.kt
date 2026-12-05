package de.uekala.schichtwerk.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.io.IOException

/**
 * Erkennt, ob das Handy im eigenen WLAN ist. Nur dort gehen Token und Prüfcode unverschlüsselt
 * (http://) an eine Adresse im Heimnetz. In einem fremden WLAN mit gleichem Adressbereich (Hotel,
 * Freunde) könnte unter 192.168.x.y sonst ein fremdes Gerät antworten und das Token mitlesen.
 *
 * Das Heim-WLAN erkennt die App am Namen (SSID). Den gibt Android nur mit Standortrecht heraus, und
 * im Hintergrund gar nicht. Deshalb merkt sich die App das WLAN-Netz, in dem sie zuletzt im
 * Vordergrund das Heim-WLAN erkannt hat; Dienst und Widget gelten dort als zuhause, bis die
 * WLAN-Verbindung neu aufgebaut wird. Sonst nehmen sie die externe Adresse.
 */
object Heimnetz {

    enum class Lage {
        /** Im eigenen WLAN – oder noch kein Heim-WLAN festgelegt (Verhalten wie bisher). */
        HEIMNETZ,

        /** WLAN, das nicht als Heim-WLAN bestätigt ist. */
        FREMDES_WLAN,

        /** Mobile Daten. */
        MOBIL,

        /** Kein Netz oder Art unbekannt. */
        UNBEKANNT,
    }

    private const val K_SSIDS = "home_wifi_ssids"
    private const val K_NETZ = "home_wifi_network"
    private const val K_BOOT = "home_wifi_boot"

    private var app: Context? = null

    fun init(ctx: Context) {
        app = ctx.applicationContext
    }

    // ------------------------------------------------------------------ Einstellungen

    fun ssids(ctx: Context): Set<String> = Prefs.sp(ctx).getStringSet(K_SSIDS, null).orEmpty()

    /** True, sobald mindestens ein Heim-WLAN gespeichert ist – erst dann gilt die Sperre. */
    fun festgelegt(ctx: Context): Boolean = ssids(ctx).isNotEmpty()

    fun merken(ctx: Context, ssid: String) {
        Prefs.sp(ctx).edit().putStringSet(K_SSIDS, ssids(ctx) + ssid).apply()
        lage(ctx)
    }

    fun vergessen(ctx: Context, ssid: String) {
        Prefs.sp(ctx).edit().putStringSet(K_SSIDS, ssids(ctx) - ssid).remove(K_NETZ).remove(K_BOOT).apply()
    }

    fun standortErlaubt(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Name des verbundenen WLANs, oder null (kein WLAN, kein Standortrecht, Standort aus). */
    fun aktuelleSsid(ctx: Context): String? {
        if (!standortErlaubt(ctx)) return null
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        val roh = runCatching { wm.connectionInfo?.ssid }.getOrNull() ?: return null
        return ssidBereinigen(roh)
    }

    // ------------------------------------------------------------------ Lage

    /** Wo das Handy gerade ist; bestätigt dabei das aktuelle WLAN-Netz, wenn es das Heim-WLAN ist. */
    fun lage(ctx: Context): Lage {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return Lage.UNBEKANNT
        val netz = cm.activeNetwork ?: return Lage.UNBEKANNT
        val caps = cm.getNetworkCapabilities(netz) ?: return Lage.UNBEKANNT
        val wlan = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val mobil = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val heim = ssids(ctx)
        val ssid = if (wlan && heim.isNotEmpty()) aktuelleSsid(ctx) else null
        val handle = netz.networkHandle
        val sp = Prefs.sp(ctx)
        val bestaetigt = sp.getLong(K_NETZ, 0L) == handle && sp.getInt(K_BOOT, -1) == bootNummer(ctx)
        val l = bewerten(wlan, mobil, heim, ssid, bestaetigt)
        if (l == Lage.HEIMNETZ && ssid != null && !bestaetigt) {
            sp.edit().putLong(K_NETZ, handle).putInt(K_BOOT, bootNummer(ctx)).apply()
        }
        return l
    }

    /** Darf gerade unverschlüsselt ins Heimnetz gesendet werden? */
    fun klartextErlaubt(): Boolean {
        val ctx = app ?: return true
        return lage(ctx) == Lage.HEIMNETZ
    }

    private fun bootNummer(ctx: Context): Int =
        runCatching { Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(0)

    // ------------------------------------------------------------------ Reine Logik (getestet)

    /**
     * Entscheidet die Lage. Ohne festgelegtes Heim-WLAN gilt jedes WLAN wie bisher als Heimnetz.
     * Mit Heim-WLAN zählt der Name; ist er nicht lesbar (Hintergrund, Standort aus), zählt das
     * zuletzt bestätigte Netz.
     */
    fun bewerten(wlan: Boolean, mobil: Boolean, heim: Set<String>, ssid: String?, netzBestaetigt: Boolean): Lage = when {
        !wlan -> if (mobil) Lage.MOBIL else Lage.UNBEKANNT
        heim.isEmpty() -> Lage.HEIMNETZ
        ssid != null -> if (ssid in heim) Lage.HEIMNETZ else Lage.FREMDES_WLAN
        netzBestaetigt -> Lage.HEIMNETZ
        else -> Lage.FREMDES_WLAN
    }

    /** "\"Mein WLAN\"" → "Mein WLAN"; "<unknown ssid>" und Leeres → null. */
    fun ssidBereinigen(roh: String): String? {
        val s = roh.trim().removeSurrounding("\"")
        return s.takeUnless { it.isBlank() || it == "<unknown ssid>" || it == "0x" }
    }
}

/** Unverschlüsselte Anfrage ins Heimnetz, während das Handy nicht im eigenen WLAN ist. */
class NichtImHeimnetz(host: String) :
    IOException("Nicht im eigenen WLAN – $host wird nur dort unverschlüsselt angesprochen, damit das Token nicht in fremde Netze geht")
