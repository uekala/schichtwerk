package de.uekala.schichtwerk.bg

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import de.uekala.schichtwerk.MainActivity
import de.uekala.schichtwerk.R
import de.uekala.schichtwerk.data.Prefs
import de.uekala.schichtwerk.data.Snapshot

object Notifier {
    const val CH_LIVE = "live"
    const val CH_ALERT = "alerts"
    const val ID_LIVE = 1
    const val ID_ALERT = 2
    private const val ACCENT = 0xFFFF7A1A.toInt()

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_LIVE, "Laufender Druck", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Fortschritt, solange ein Druck läuft"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT, "Alarme", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Fehler, Pause und Druckende"
            }
        )
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun allowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            ctx, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

    /** Zeigt [n] an, wenn Benachrichtigungen erlaubt sind; eine gerade entzogene Berechtigung wird abgefangen. */
    private fun post(ctx: Context, id: Int, n: Notification) {
        if (!allowed(ctx)) return
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: SecurityException) {
            // Berechtigung zwischen Prüfung und Aufruf entzogen: dann eben ohne Anzeige.
        }
    }

    /** Dauerbenachrichtigung mit Fortschritt. [snap] = null zeigt nur "Verbinde …". */
    fun live(ctx: Context, snap: Snapshot?, stoerung: String? = null): Notification {
        val b = NotificationCompat.Builder(ctx, CH_LIVE)
            .setSmallIcon(R.drawable.ic_layers)
            .setColor(ACCENT)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (snap == null) {
            b.setContentTitle("Schichtwerk").setContentText(stoerung ?: "Verbinde mit Home Assistant …")
        } else if (stoerung != null) {
            // Letzter bekannter Stand, aber klar als veraltet gekennzeichnet.
            b.setContentTitle("${snap.title} · ${snap.progress} %")
                .setContentText("$stoerung · Stand von vorher")
                .setProgress(100, snap.progress, false)
        } else {
            b.setContentTitle("${snap.title} · ${snap.progress} %")
                .setContentText(if (snap.paused) "Pausiert · ${snap.summary}" else snap.summary)
                .setProgress(100, snap.progress, false)
        }
        return b.build()
    }

    fun showLive(ctx: Context, snap: Snapshot?, stoerung: String? = null) {
        post(ctx, ID_LIVE, live(ctx, snap, stoerung))
    }

    fun cancelLive(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(ID_LIVE)

    const val ID_UPDATE = 20
    const val ID_STOERUNG = 3
    private const val K_STOERUNG = "n_stoerung_gemeldet"

    /** Meldet eine Störung der Live-Anzeige einmal – erneut erst, nachdem wieder Daten kamen. */
    fun stoerung(ctx: Context, title: String, text: String) {
        val sp = Prefs.sp(ctx)
        if (sp.getBoolean(K_STOERUNG, false)) return
        sp.edit().putBoolean(K_STOERUNG, true).apply()
        alert(ctx, title, text, id = ID_STOERUNG)
    }

    fun stoerungBehoben(ctx: Context) {
        val sp = Prefs.sp(ctx)
        if (!sp.getBoolean(K_STOERUNG, false)) return
        sp.edit().remove(K_STOERUNG).apply()
        NotificationManagerCompat.from(ctx).cancel(ID_STOERUNG)
    }
    fun idSlot(i: Int) = 10 + i

    fun alert(
        ctx: Context,
        title: String,
        text: String,
        picture: android.graphics.Bitmap? = null,
        id: Int = ID_ALERT,
    ) {
        if (!Prefs.alerts(ctx) || !allowed(ctx)) return
        val style = if (picture != null) {
            NotificationCompat.BigPictureStyle().bigPicture(picture).setSummaryText(text)
        } else {
            NotificationCompat.BigTextStyle().bigText(text)
        }
        val n = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(R.drawable.ic_layers)
            .setColor(ACCENT)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(style)
            .apply { if (picture != null) setLargeIcon(picture) }
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .build()
        post(ctx, id, n)
    }
}
