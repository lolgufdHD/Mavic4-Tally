package de.dronetally

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Base64
import io.socket.client.IO
import io.socket.client.Socket
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Verbindung zu Tally Arbiter (socket.io) und Auswertung der Daten. */
object TallyClient {

    data class DeviceInfo(val id: String, val name: String)

    data class BusOption(
        val id: String,
        val label: String,
        val type: String,
        val color: Int,
        val priority: Int,
    )

    /** "tally.domain.de" -> "https://tally.domain.de" */
    fun normalizeServer(input: String): String {
        var s = input.trim()
        while (s.endsWith("/")) s = s.dropLast(1)
        if (s.isEmpty()) return s
        if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) {
            s = "https://$s"
        }
        return s
    }

    fun createSocket(server: String, user: String, pass: String): Socket {
        val headers = HashMap<String, List<String>>()
        if (user.isNotEmpty() || pass.isNotEmpty()) {
            val token = Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            headers["Authorization"] = listOf("Basic $token")
        }
        val opts = IO.Options.builder()
            .setForceNew(true)
            .setReconnection(true)
            .setReconnectionDelay(1000)
            .setReconnectionDelayMax(5000)
            .setTimeout(10000)
            .setExtraHeaders(headers)
            .build()
        return IO.socket(URI.create(server), opts)
    }

    /** Holt einmalig die Geräteliste vom Server. Callback läuft auf dem Main-Thread. */
    fun fetchDevices(
        server: String,
        user: String,
        pass: String,
        callback: (List<DeviceInfo>?, String?) -> Unit,
    ) {
        val main = Handler(Looper.getMainLooper())
        val socket = try {
            createSocket(server, user, pass)
        } catch (e: Exception) {
            callback(null, "Ungültige Adresse: ${e.message}")
            return
        }
        var done = false
        fun finish(list: List<DeviceInfo>?, error: String?) {
            main.post {
                if (!done) {
                    done = true
                    socket.off()
                    socket.disconnect()
                    callback(list, error)
                }
            }
        }
        socket.on(Socket.EVENT_CONNECT) { socket.emit("devices") }
        socket.on("devices") { args -> finish(parseDevices(args.firstOrNull()), null) }
        socket.on(Socket.EVENT_CONNECT_ERROR) { args -> finish(null, describeError(args)) }
        main.postDelayed({ finish(null, "Zeitüberschreitung – Server nicht erreichbar") }, 12000)
        socket.connect()
    }

    fun describeError(args: Array<out Any?>): String {
        val e = args.firstOrNull()
        val msg = when (e) {
            is Throwable -> {
                val cause = e.cause?.message
                (e.message ?: e.javaClass.simpleName) + (if (cause != null) " ($cause)" else "")
            }
            null -> "unbekannter Fehler"
            else -> e.toString()
        }
        return "$msg – Adresse und Zugangsdaten prüfen"
    }

    fun parseDevices(arg: Any?): List<DeviceInfo> {
        val arr = arg as? JSONArray ?: return emptyList()
        val out = ArrayList<DeviceInfo>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isEmpty()) continue
            if (!o.optBoolean("enabled", true)) continue
            out.add(DeviceInfo(id, o.optString("name", id)))
        }
        return out
    }

    fun parseBusOptions(arg: Any?): List<BusOption> {
        val arr = arg as? JSONArray ?: return emptyList()
        val out = ArrayList<BusOption>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val type = o.optString("type")
            out.add(
                BusOption(
                    id = o.optString("id"),
                    label = o.optString("label", type),
                    type = type,
                    color = parseColor(o.optString("color"), type),
                    priority = o.optInt("priority", 0),
                )
            )
        }
        return out
    }

    /** Liefert die IDs aller Busse, auf denen das Gerät gerade aktiv ist. */
    fun parseActiveBusIds(arg: Any?, deviceId: String): Set<String> {
        val arr = arg as? JSONArray ?: return emptySet()
        val out = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o: JSONObject = arr.optJSONObject(i) ?: continue
            if (o.optString("deviceId") != deviceId) continue
            val sources = o.optJSONArray("sources")
            if (sources != null && sources.length() > 0) out.add(o.optString("busId"))
        }
        return out
    }

    fun parseColor(value: String, type: String): Int {
        if (value.isNotEmpty()) {
            try {
                return Color.parseColor(value)
            } catch (_: IllegalArgumentException) {
            }
        }
        return when (type) {
            "program" -> COLOR_PROGRAM
            "preview" -> COLOR_PREVIEW
            else -> COLOR_AUX
        }
    }

    const val COLOR_PROGRAM = 0xFFE43F5A.toInt()
    const val COLOR_PREVIEW = 0xFF3FE481.toInt()
    const val COLOR_AUX = 0xFF2F6BFF.toInt()
    const val COLOR_DISCONNECTED = 0xFFFF9800.toInt()
}
