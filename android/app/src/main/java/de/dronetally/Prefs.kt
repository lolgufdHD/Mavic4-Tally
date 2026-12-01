package de.dronetally

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

/** Gespeicherte Einstellungen der App. */
class Prefs(context: Context) {

    companion object {
        const val K_SERVER = "server"
        const val K_USER = "user"
        const val K_PASS = "pass"
        const val K_DEVICE = "deviceId"
        const val K_DEVICE_NAME = "deviceName"
        const val K_THICKNESS = "thicknessDp"
        const val K_PREVIEW = "showPreview"
        const val K_DISCONNECT = "showDisconnect"
        const val K_CLIENT_ID = "clientId"
        const val K_AUTOSTART = "autostart"

        /** Änderungen an diesen Schlüsseln erfordern eine neue Verbindung. */
        val CONNECTION_KEYS = setOf(K_SERVER, K_USER, K_PASS, K_DEVICE)
    }

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("drone_tally", Context.MODE_PRIVATE)

    private fun str(key: String): String = sp.getString(key, "") ?: ""

    private fun putStr(key: String, value: String) {
        if (str(key) != value) sp.edit().putString(key, value).apply()
    }

    var server: String
        get() = str(K_SERVER)
        set(value) = putStr(K_SERVER, value)

    var username: String
        get() = str(K_USER)
        set(value) = putStr(K_USER, value)

    var password: String
        get() = str(K_PASS)
        set(value) = putStr(K_PASS, value)

    var deviceId: String
        get() = str(K_DEVICE)
        set(value) = putStr(K_DEVICE, value)

    var deviceName: String
        get() = str(K_DEVICE_NAME)
        set(value) = putStr(K_DEVICE_NAME, value)

    var thicknessDp: Int
        get() = sp.getInt(K_THICKNESS, 12)
        set(value) {
            if (value != thicknessDp) sp.edit().putInt(K_THICKNESS, value).apply()
        }

    var showPreview: Boolean
        get() = sp.getBoolean(K_PREVIEW, true)
        set(value) {
            if (value != showPreview) sp.edit().putBoolean(K_PREVIEW, value).apply()
        }

    var showDisconnect: Boolean
        get() = sp.getBoolean(K_DISCONNECT, true)
        set(value) {
            if (value != showDisconnect) sp.edit().putBoolean(K_DISCONNECT, value).apply()
        }

    /** Beim Öffnen der App und beim Einschalten der Fernsteuerung automatisch starten. */
    var autostart: Boolean
        get() = sp.getBoolean(K_AUTOSTART, true)
        set(value) {
            if (value != autostart) sp.edit().putBoolean(K_AUTOSTART, value).apply()
        }

    /** Server eingetragen – genug, um automatisch zu verbinden. */
    val isConfigured: Boolean
        get() = server.isNotBlank()

    /** Feste Kennung dieses Geräts gegenüber Tally Arbiter (internalId). */
    val clientId: String
        get() {
            var id = str(K_CLIENT_ID)
            if (id.isEmpty()) {
                id = "rc-" + UUID.randomUUID().toString().take(8)
                sp.edit().putString(K_CLIENT_ID, id).apply()
            }
            return id
        }

    fun register(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.registerOnSharedPreferenceChangeListener(listener)

    fun unregister(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.unregisterOnSharedPreferenceChangeListener(listener)
}
