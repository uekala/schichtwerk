package de.uekala.schichtwerk.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Schlanker Zugriff auf die REST-API von Home Assistant. Alle Aufrufe blockieren – nur im IO-Dispatcher nutzen. */
class HaClient(
    home: String,
    private val token: String,
    remote: String? = null,
    /** Wo das Handy gerade ist (eigenes WLAN, fremdes WLAN, mobile Daten). */
    private val lage: () -> Heimnetz.Lage = { Heimnetz.Lage.UNBEKANNT },
) {

    private val urls: List<String> = listOfNotNull(normalize(home), remote?.takeIf { it.isNotBlank() }?.let(::normalize)).distinct()

    /** Adresse, über die zuletzt eine Verbindung geklappt hat. */
    val baseUrl: String get() = working[urls.first()]?.takeIf { it in urls } ?: urls.first()

    /** True, wenn gerade die Adresse für unterwegs benutzt wird. */
    val usingRemote: Boolean get() = urls.size > 1 && baseUrl == urls[1]

    private fun request(path: String): Request.Builder =
        Request.Builder().url(baseUrl + path).header("Authorization", "Bearer $token")

    /**
     * Führt eine Anfrage aus; ist die aktuelle Adresse nicht erreichbar (z. B. Heimnetz-IP im
     * Mobilfunk), wird einmal mit der anderen Adresse wiederholt und diese gemerkt.
     *
     * Befehle ([wiederholbar] = false, z. B. Pause oder Abbrechen) werden nur wiederholt, wenn sie
     * sicher nicht angekommen sind – bei einer Zeitüberschreitung nach dem Senden könnte Home
     * Assistant den ersten Versuch schon ausgeführt haben.
     */
    private fun exec(wiederholbar: Boolean = true, make: () -> Request): okhttp3.Response {
        preferByNetwork()
        try {
            return http.newCall(make()).execute()
        } catch (e: IOException) {
            if (urls.size < 2 || !unreachable(e)) throw e
            failedAt[baseUrl] = System.currentTimeMillis()
            working[urls.first()] = urls.first { it != baseUrl }
            if (!wiederholbar && !nichtGesendet(e)) throw e
            return http.newCall(make()).execute()
        }
    }

    /**
     * Erkennt, wo das Handy ist: im eigenen WLAN zuerst die interne Adresse, über mobile Daten und in
     * fremden WLANs die externe (dort sperrt [Klartext] die interne ohnehin, wenn sie http ist). Eine Adresse, die gerade erst nicht erreichbar war, wird zwei Minuten lang nicht vorgezogen –
     * so bremst ein fremdes WLAN nicht jede Anfrage.
     */
    private fun preferByNetwork() {
        if (urls.size < 2) return
        val wanted = when (runCatching(lage).getOrNull()) {
            Heimnetz.Lage.HEIMNETZ -> urls[0]
            Heimnetz.Lage.FREMDES_WLAN, Heimnetz.Lage.MOBIL -> urls[1]
            else -> return
        }
        if (baseUrl == wanted) return
        val failed = failedAt[wanted]
        if (failed != null && System.currentTimeMillis() - failed < 120_000) return
        working[urls.first()] = wanted
    }

    private fun unreachable(e: IOException): Boolean =
        e is NichtImHeimnetz || e is java.net.ConnectException || e is java.net.SocketTimeoutException ||
            e is java.net.UnknownHostException || e is java.net.NoRouteToHostException ||
            e is javax.net.ssl.SSLException || e is java.io.InterruptedIOException

    private fun fail(code: Int): Nothing = throw HaFehler(code)

    /** Liest alle Drucker-Entitäten mit einer einzigen Anfrage. */
    fun snapshot(): Snapshot {
        val body = JSONObject().put("template", Snapshot.TEMPLATE).toString().toRequestBody(JSON)
        exec { request("/api/template").post(body).build() }.use { r ->
            if (!r.isSuccessful) fail(r.code)
            return Snapshot.parse(r.body.string())
        }
    }

    fun callService(domain: String, service: String, entityId: String, extra: JSONObject? = null) {
        val data = (extra ?: JSONObject()).put("entity_id", entityId)
        val body = data.toString().toRequestBody(JSON)
        exec(wiederholbar = false) { request("/api/services/$domain/$service").post(body).build() }.use { r ->
            if (!r.isSuccessful) fail(r.code)
        }
    }

    /** Dienst ohne Ziel-Entität, z. B. ein rest_command mit Variablen. */
    fun callPlainService(domain: String, service: String, data: JSONObject) {
        val body = data.toString().toRequestBody(JSON)
        exec(wiederholbar = false) { request("/api/services/$domain/$service").post(body).build() }.use { r ->
            if (r.code == 400 || r.code == 404) {
                throw IOException("Dienst $domain.$service fehlt in Home Assistant")
            }
            if (!r.isSuccessful) fail(r.code)
        }
    }

    /** Roh-JSON eines GET-Aufrufs. */
    private fun getText(path: String): String =
        exec { request(path).build() }.use { r ->
            if (!r.isSuccessful) fail(r.code)
            r.body.string()
        }

    /** Termine eines Kalenders, z. B. calendar.3d_drucke. */
    fun calendarEvents(calendar: String, start: java.time.OffsetDateTime, end: java.time.OffsetDateTime): org.json.JSONArray {
        val q = "start=" + enc(start.toString()) + "&end=" + enc(end.toString())
        return org.json.JSONArray(getText("/api/calendars/$calendar?$q"))
    }

    /** Verlauf mehrerer Entitäten als Liste von (Zeit in ms, Wert). */
    fun history(ids: List<String>, start: java.time.OffsetDateTime): Map<String, List<Pair<Long, Float>>> {
        val path = "/api/history/period/" + enc(start.toString()) +
            "?filter_entity_id=" + enc(ids.joinToString(",")) + "&minimal_response&no_attributes"
        val arr = org.json.JSONArray(getText(path))
        val out = HashMap<String, List<Pair<Long, Float>>>()
        for (i in 0 until arr.length()) {
            val list = arr.getJSONArray(i)
            if (list.length() == 0) continue
            val id = list.getJSONObject(0).optString("entity_id")
            val pts = ArrayList<Pair<Long, Float>>(list.length())
            for (j in 0 until list.length()) {
                val o = list.getJSONObject(j)
                val v = o.optString("state").toFloatOrNull() ?: continue
                val t = o.optString("last_changed").ifBlank { o.optString("last_updated") }
                val ms = runCatching { java.time.OffsetDateTime.parse(t).toInstant().toEpochMilli() }.getOrNull() ?: continue
                pts += ms to v
            }
            out[id] = pts
        }
        return out
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    fun press(buttonId: String) = callService("button", "press", buttonId)

    fun cameraImage(entityId: String): Bitmap? = image("/api/camera_proxy/$entityId")
    fun entityImage(entityId: String): Bitmap? = image("/api/image_proxy/$entityId")

    private fun image(path: String): Bitmap? =
        exec { request(path).build() }.use { r ->
            if (!r.isSuccessful) return null
            val bytes = r.body.bytes()
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val working = java.util.concurrent.ConcurrentHashMap<String, String>()
        private val failedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

        private val http: OkHttpClient = OkHttpClient.Builder()
            .addInterceptor(Klartext.interceptor)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()

        fun normalize(url: String): String {
            var u = url.trim().trimEnd('/')
            if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
            return u
        }
    }
}

/** Home Assistant hat mit einem Fehlercode geantwortet; 401/403 heißt: Token ungültig. */
class HaFehler(val code: Int) : IOException(
    when (code) {
        401 -> "Token wurde abgelehnt (401)"
        403 -> "Zugriff verweigert (403) – das Token braucht ein Admin-Konto"
        // Die Schnittstelle /api/… gibt es in jeder Installation. Fehlt sie, steht hinter dem Port meist
        // noch ein Pfad (z. B. /lovelace aus der Adresszeile des Browsers) – dort antwortet HA mit 404 oder 405.
        404, 405 -> "Schnittstelle nicht gefunden ($code) – Adresse nur bis zum Port eintragen, ohne Pfad wie /lovelace"
        // Typisch für den Fernzugriff über einen Proxy, solange Home Assistant neu startet oder ein Update einspielt.
        502, 503, 504 -> "Home Assistant gerade nicht erreichbar ($code) – startet vielleicht neu"
        else -> "Home Assistant antwortet mit Fehler $code"
    }
) {
    val tokenAbgelehnt: Boolean get() = code == 401 || code == 403
}

/**
 * True, wenn die Anfrage den Server sicher nicht erreicht hat: Name unbekannt, Verbindung
 * abgelehnt, kein Weg, Heimnetz-Sperre, TLS-Handshake oder Zeitüberschreitung beim Verbinden.
 */
fun nichtGesendet(e: IOException): Boolean =
    e is NichtImHeimnetz || e is java.net.UnknownHostException || e is java.net.ConnectException ||
        e is java.net.NoRouteToHostException || e is javax.net.ssl.SSLHandshakeException ||
        (e is java.net.SocketTimeoutException && e.message?.contains("connect", ignoreCase = true) == true)

data class PrinterAccess(val ip: String, val serial: String, val checkCode: String)

/** Lokale Schnittstelle des Druckers (Port 8898). Nur im Heimnetz oder über VPN erreichbar. */
object PrinterDirect {
    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .addInterceptor(Klartext.interceptor)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    fun setSpeed(a: PrinterAccess, percent: Int) {
        val body = JSONObject()
            .put("serialNumber", a.serial)
            .put("checkCode", a.checkCode)
            .put("payload", JSONObject().put("cmd", "printerCtl_cmd").put("args", JSONObject().put("speed", percent)))
            .toString().toRequestBody(JSON)
        val req = Request.Builder().url("http://${a.ip}:8898/control").post(body).build()
        val text = try {
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw IOException("Drucker antwortet mit Fehler ${r.code}")
                r.body.string()
            }
        } catch (e: java.net.ConnectException) {
            throw IOException("Drucker nicht erreichbar – nur im Heimnetz möglich")
        } catch (e: java.net.SocketTimeoutException) {
            throw IOException("Drucker nicht erreichbar – nur im Heimnetz möglich")
        } catch (e: java.net.UnknownHostException) {
            throw IOException("Drucker nicht erreichbar – nur im Heimnetz möglich")
        }
        val code = runCatching { JSONObject(text).optInt("code", -1) }.getOrDefault(-1)
        if (code != 0) {
            val msg = runCatching { JSONObject(text).optString("message") }.getOrDefault("")
            throw IOException("Drucker lehnt ab: ${msg.ifBlank { "Code $code" }} – Seriennummer und Prüfcode prüfen")
        }
    }
}
