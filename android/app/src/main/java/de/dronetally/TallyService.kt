package de.dronetally

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import io.socket.client.Socket
import org.json.JSONObject
import kotlin.math.max

/**
 * Hält die Verbindung zu Tally Arbiter, wertet den Tally aus und zeigt den Rahmen
 * (selbst als App-Overlay oder über die Bedienungshilfe, falls aktiv).
 */
class TallyService : Service(), TallyBus.Listener, SharedPreferences.OnSharedPreferenceChangeListener {

    companion object {
        const val ACTION_START = "de.dronetally.START"
        const val ACTION_STOP = "de.dronetally.STOP"
        private const val CHANNEL_ID = "tally"
        private const val NOTIFICATION_ID = 1
        private const val FGS_TYPE_SPECIAL_USE = 0x40000000 // ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        const val LISTENER_TYPE = "DJI RC Pro 2 (Drone Tally)"

        fun start(ctx: Context) {
            val i = Intent(ctx, TallyService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, TallyService::class.java))
        }
    }

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    private var socket: Socket? = null
    private var serverUrl = ""
    private var connected = false
    private var busOptions: List<TallyClient.BusOption> = emptyList()
    private var activeBusIds: Set<String> = emptySet()
    private var renderer: OverlayRenderer? = null

    private val reconnectRunnable = Runnable { if (TallyBus.serviceRunning) connect() }

    /** Sobald WLAN/Hotspot wieder da ist: sofort neu verbinden statt auf den nächsten Versuch zu warten. */
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private fun registerNetworkCallback() {
        if (Build.VERSION.SDK_INT < 24 || networkCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handler.post {
                    if (TallyBus.serviceRunning && !connected) {
                        handler.removeCallbacks(reconnectRunnable)
                        handler.postDelayed(reconnectRunnable, 1500)
                    }
                }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        try {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        if (!TallyBus.serviceRunning) {
            TallyBus.serviceRunning = true
            prefs.register(this)
            TallyBus.add(this)
            connect()
            registerNetworkCallback()
        }
        updateRenderer()
        TallyBus.renderersChanged()
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterNetworkCallback()
        handler.removeCallbacks(reconnectRunnable)
        prefs.unregister(this)
        TallyBus.remove(this)
        disconnectSocket()
        TallyBus.serviceRunning = false
        renderer?.detach()
        renderer = null
        TallyBus.serviceRendererAttached = false
        TallyBus.setDisplay(TallyDisplay.hidden())
        TallyBus.setStatus("Gestoppt")
        TallyBus.renderersChanged()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- Verbindung

    private fun connect() {
        disconnectSocket()
        connected = false
        busOptions = emptyList()
        activeBusIds = emptySet()

        serverUrl = TallyClient.normalizeServer(prefs.server)
        if (serverUrl.isEmpty()) {
            TallyBus.setStatus("Keine Serveradresse eingetragen")
            publish()
            return
        }
        val s = try {
            TallyClient.createSocket(serverUrl, prefs.username, prefs.password)
        } catch (e: Exception) {
            TallyBus.setStatus("Ungültige Adresse: ${e.message}")
            publish()
            return
        }

        s.on(Socket.EVENT_CONNECT) {
            handler.post { if (socket === s) onConnected(s) }
        }
        s.on(Socket.EVENT_DISCONNECT) { args ->
            handler.post {
                if (socket === s) {
                    connected = false
                    val reason = args.firstOrNull()?.toString() ?: ""
                    TallyBus.setStatus("Verbindung getrennt ($reason) – verbinde neu …")
                    publish()
                    // Bei Trennung durch den Server verbindet socket.io nicht selbst neu
                    if (reason == "io server disconnect") {
                        handler.postDelayed({ if (socket === s) s.connect() }, 2000)
                    }
                }
            }
        }
        s.on(Socket.EVENT_CONNECT_ERROR) { args ->
            val msg = TallyClient.describeError(args)
            handler.post {
                if (socket === s) {
                    connected = false
                    TallyBus.setStatus("Keine Verbindung: $msg")
                    publish()
                }
            }
        }
        s.on("bus_options") { args ->
            val parsed = TallyClient.parseBusOptions(args.firstOrNull())
            handler.post {
                if (socket === s && parsed.isNotEmpty()) {
                    busOptions = parsed
                    publish()
                }
            }
        }
        s.on("device_states") { args ->
            val arg = args.firstOrNull()
            handler.post {
                if (socket === s) {
                    activeBusIds = TallyClient.parseActiveBusIds(arg, prefs.deviceId)
                    publish()
                }
            }
        }
        s.on("devices") { args ->
            val list = TallyClient.parseDevices(args.firstOrNull())
            handler.post {
                val match = list.firstOrNull { it.id == prefs.deviceId }
                if (match != null) prefs.deviceName = match.name
            }
        }
        s.on("flash") {
            TallyBus.flash()
        }
        s.on("reassign") { args ->
            // Tally Arbiter: reassign(oldDeviceId, newDeviceId, internalId)
            val newId = args.getOrNull(1)?.toString()
            handler.post {
                if (socket === s && !newId.isNullOrEmpty() && newId != prefs.deviceId) {
                    prefs.deviceName = ""
                    prefs.deviceId = newId // löst über den Prefs-Listener eine neue Verbindung aus
                }
            }
        }
        s.on("error") { args ->
            val msg = args.firstOrNull()?.toString() ?: return@on
            handler.post { TallyBus.setStatus("Tally Arbiter: $msg") }
        }

        socket = s
        TallyBus.setStatus("Verbinde mit $serverUrl …")
        publish()
        s.connect()
    }

    private fun onConnected(s: Socket) {
        connected = true
        val obj = JSONObject()
        obj.put("deviceId", prefs.deviceId.ifEmpty { "null" })
        obj.put("internalId", prefs.clientId)
        obj.put("listenerType", LISTENER_TYPE)
        obj.put("canBeReassigned", true)
        obj.put("canBeFlashed", true)
        obj.put("supportsChat", false)
        s.emit("listenerclient_connect", obj)
        TallyBus.setStatus("Verbunden mit $serverUrl")
        publish()
    }

    private fun disconnectSocket() {
        val s = socket ?: return
        socket = null
        s.off()
        s.disconnect()
    }

    // ---------------------------------------------------------------- Anzeige

    private fun computeDisplay(): TallyDisplay {
        val thickness = prefs.thicknessDp
        if (!connected) {
            return if (prefs.showDisconnect) {
                TallyDisplay(true, TallyClient.COLOR_DISCONNECTED, true, max(3, thickness / 2), "Keine Verbindung")
            } else {
                TallyDisplay.hidden("Keine Verbindung")
            }
        }
        val best = busOptions
            .filter { it.id in activeBusIds }
            .filter { it.type != "preview" || prefs.showPreview }
            .maxByOrNull { it.priority }
            ?: return TallyDisplay.hidden("Kein Tally")
        return TallyDisplay(true, best.color, false, thickness, best.label)
    }

    private fun publish() {
        TallyBus.setDisplay(computeDisplay())
    }

    private fun updateRenderer() {
        val wantOwn = TallyBus.serviceRunning && !TallyBus.accessibilityActive
        if (wantOwn && renderer == null) {
            // Auch ohne sichtbare Freigabe probieren (legacy-Variante / per adb erteilt)
            val r = OverlayRenderer(applicationContext, OverlayPermission.appOverlayType(), trusted = false)
            if (r.attach()) {
                renderer = r
            } else {
                TallyBus.setStatus(
                    TallyBus.status + "\n⚠ Rahmen kann nicht angezeigt werden: Overlay-Freigabe fehlt " +
                        "und Bedienungshilfe ist aus."
                )
            }
        } else if (!wantOwn && renderer != null) {
            renderer?.detach()
            renderer = null
        }
        TallyBus.serviceRendererAttached = renderer != null
    }

    override fun onRenderersChanged() {
        if (TallyBus.serviceRunning) {
            val before = renderer != null
            updateRenderer()
            if (before != (renderer != null)) TallyBus.renderersChanged()
        }
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        if (key in Prefs.CONNECTION_KEYS) {
            handler.removeCallbacks(reconnectRunnable)
            handler.postDelayed(reconnectRunnable, 400)
        } else {
            handler.post { publish() }
        }
    }

    // ---------------------------------------------------------------- Benachrichtigung

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL_ID, "Tally aktiv", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    @Suppress("DEPRECATION")
    private fun startInForeground() {
        val immutable = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        val stopIntent = Intent(this, TallyService::class.java).setAction(ACTION_STOP)
        val stopPi = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or immutable)
        val openPi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or immutable
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        builder.setSmallIcon(R.drawable.ic_tally)
            .setContentTitle("Drone Tally aktiv")
            .setContentText("Tally-Rahmen wird über DJI Fly angezeigt")
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(0, "Stopp", stopPi)
        val notification = builder.build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, FGS_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }
}
