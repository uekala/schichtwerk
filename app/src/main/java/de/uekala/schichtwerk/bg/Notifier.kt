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
import androidx.core.graphics.drawable.IconCompat
import de.uekala.schichtwerk.MainActivity
import de.uekala.schichtwerk.R
import de.uekala.schichtwerk.data.Prefs
import de.uekala.schichtwerk.data.Snapshot

object Notifier {
    const val CH_LIVE = "live"
    const val CH_ALERT = "alerts"
    const val CH_KAMERA = "kamera"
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
        nm.createNotificationChannel(
            NotificationChannel(CH_KAMERA, "Kamerabild auf Abruf", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Bild, wenn du in der Live-Anzeige auf „Kamera“ tippst"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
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

    /**
     * Dauerbenachrichtigung mit Fortschritt. [snap] = null zeigt nur "Verbinde …".
     *
     * Ab Android 16 bittet sie um Hervorhebung als Live-Update (Chip in der Statusleiste, oben im
     * Sperrbildschirm) und zeigt den Fortschritt als ProgressStyle. Darunter bleibt es die gewohnte
     * Benachrichtigung mit Fortschrittsbalken – die Knöpfe Pause/Fortsetzen und Kamera gibt es überall.
     */
    fun live(ctx: Context, snap: Snapshot?, stoerung: String? = null): Notification {
        if (snap != null) zuletzt = snap
        val b = NotificationCompat.Builder(ctx, CH_LIVE)
            .setSmallIcon(R.drawable.ic_layers)
            .setColor(ACCENT)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(openApp(ctx))
            .setDeleteIntent(LiveAktion.ausgeblendetIntent(ctx))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setRequestPromotedOngoing(true)
        if (snap == null) {
            b.setContentTitle("Schichtwerk").setContentText(stoerung ?: "Verbinde mit Home Assistant …")
            return b.build()
        }
        b.setContentTitle("${snap.title} · ${snap.progress} %")
        fortschritt(ctx, b, snap.progress)
        val offen = LiveAktion.offen(snap)
        when {
            // Letzter bekannter Stand, aber klar als veraltet gekennzeichnet.
            stoerung != null -> b.setContentText("$stoerung · Stand von vorher")
            offen != null -> b.setContentText("$offen · ${snap.summary}")
            snap.paused -> b.setContentText("Pausiert · ${snap.summary}")
            else -> b.setContentText(snap.summary)
        }
        // Chip in der Statusleiste: höchstens etwa 6 Zeichen, sonst kürzt Android auf das Symbol.
        b.setShortCriticalText(if (snap.paused) "Pause" else "${snap.progress} %")

        // Knöpfe nur, wenn der Stand frisch ist und kein Befehl mehr unterwegs ist.
        if (stoerung == null && offen == null) {
            if (snap.paused) {
                b.addAction(
                    NotificationCompat.Action.Builder(R.drawable.ic_play, "Fortsetzen", LiveAktion.befehl(ctx, LiveAktion.FORTSETZEN))
                        // Fortsetzen nur entsperrt – am Sperrbildschirm soll niemand Fremdes den Druck anwerfen.
                        .setAuthenticationRequired(true)
                        .build()
                )
            } else if (snap.printing) {
                // Pause bewusst ohne Entsperren: Sie ist der Notgriff, wenn das Kamerabild Spaghetti zeigt.
                b.addAction(R.drawable.ic_pause, "Pause", LiveAktion.befehl(ctx, LiveAktion.PAUSE))
            }
        }
        b.addAction(R.drawable.ic_camera, "Kamera", LiveAktion.befehl(ctx, LiveAktion.KAMERA))
        return b.build()
    }

    /** Fortschrittsbalken: ab Android 16 als ProgressStyle in Akzentfarbe, davor klassisch. */
    private fun fortschritt(ctx: Context, b: NotificationCompat.Builder, progress: Int) {
        if (Build.VERSION.SDK_INT >= 36) {
            b.setStyle(
                NotificationCompat.ProgressStyle()
                    .setProgressSegments(listOf(NotificationCompat.ProgressStyle.Segment(100).setColor(ACCENT)))
                    .setProgress(progress)
                    .setProgressTrackerIcon(IconCompat.createWithResource(ctx, R.drawable.ic_layers))
            )
        } else {
            b.setProgress(100, progress, false)
        }
    }

    /** Letzter Stand, der in der Live-Anzeige stand – für sofortige Rückmeldung auf einen Knopfdruck. */
    @Volatile
    var zuletzt: Snapshot? = null
        private set

    fun showLive(ctx: Context, snap: Snapshot?, stoerung: String? = null) {
        // Hat man die Anzeige für diesen Druck weggewischt, kommt sie nicht alle 15 Sekunden wieder.
        val s = snap ?: zuletzt
        if (s != null && LiveAktion.ausgeblendet(ctx, s)) return
        post(ctx, ID_LIVE, live(ctx, snap, stoerung))
    }

    /** Ob Android 16 Live-Updates dieser App gerade hervorheben darf (in den Einstellungen abschaltbar). */
    fun liveUpdatesErlaubt(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 36 || NotificationManagerCompat.from(ctx).canPostPromotedNotifications()

    fun cancelLive(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(ID_LIVE)

    const val ID_KAMERA = 4
    const val ID_BEFEHL = 5

    /** Aktuelles Kamerabild auf Abruf aus der Live-Anzeige; verschwindet nach fünf Minuten von selbst. */
    fun kamera(ctx: Context, bild: android.graphics.Bitmap?, titel: String) {
        if (!allowed(ctx)) return
        val uhr = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.GERMANY).format(java.util.Date())
        val b = NotificationCompat.Builder(ctx, CH_KAMERA)
            .setSmallIcon(R.drawable.ic_camera)
            .setColor(ACCENT)
            .setContentTitle(titel)
            .setAutoCancel(true)
            .setTimeoutAfter(5 * 60_000L)
            .setContentIntent(openApp(ctx))
            .addAction(R.drawable.ic_camera, "Neu laden", LiveAktion.befehl(ctx, LiveAktion.KAMERA))
        if (bild != null) {
            b.setContentText("Kamerabild von $uhr")
                .setLargeIcon(bild)
                .setStyle(NotificationCompat.BigPictureStyle().bigPicture(bild).bigLargeIcon(null as android.graphics.Bitmap?))
                // Am gesperrten Handy nur der Hinweis, das Bild erst nach dem Entsperren.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(
                    NotificationCompat.Builder(ctx, CH_KAMERA)
                        .setSmallIcon(R.drawable.ic_camera)
                        .setColor(ACCENT)
                        .setContentTitle(titel)
                        .setContentText("Kamerabild von $uhr – entsperren zum Ansehen")
                        .build()
                )
        } else {
            b.setContentText("Kein Kamerabild – Home Assistant oder Kamera antwortet nicht")
        }
        post(ctx, ID_KAMERA, b.build())
    }

    /** Meldet, dass ein Befehl aus der Live-Anzeige nicht ankam. Kommt auch bei abgeschalteten Alarmen, weil man selbst getippt hat. */
    fun befehlFehlgeschlagen(ctx: Context, titel: String, text: String) {
        if (!allowed(ctx)) return
        val n = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(R.drawable.ic_layers)
            .setColor(ACCENT)
            .setContentTitle(titel)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .build()
        post(ctx, ID_BEFEHL, n)
    }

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
