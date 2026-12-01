package de.dronetally

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/** Einstellungsseite: Server, Gerät, Rahmen, Freigaben. */
class MainActivity : Activity(), TallyBus.Listener {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var statusView: TextView
    private lateinit var tallyView: TextView
    private lateinit var permView: TextView
    private lateinit var serverEdit: EditText
    private lateinit var userEdit: EditText
    private lateinit var passEdit: EditText
    private lateinit var deviceSpinner: Spinner
    private lateinit var thicknessLabel: TextView
    private lateinit var startButton: Button

    private var devices: List<TallyClient.DeviceInfo> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        setContentView(buildUi())
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(NOTIFICATION_PERMISSION) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(NOTIFICATION_PERMISSION), 1)
        }
        if (savedInstanceState == null) autoConnectOnOpen()
    }

    /** Beim Öffnen: Geräteliste holen und den Tally-Dienst direkt starten. */
    private fun autoConnectOnOpen() {
        if (!prefs.isConfigured) return
        loadDevices(silent = true)
        if (prefs.autostart && !TallyBus.serviceRunning) {
            TallyService.start(this)
        }
    }

    override fun onResume() {
        super.onResume()
        TallyBus.add(this)
        TallyBus.renderersChanged() // nach Rückkehr aus den Einstellungen neu prüfen
        refresh()
    }

    override fun onPause() {
        TallyBus.remove(this)
        super.onPause()
    }

    override fun onDisplay(display: TallyDisplay) = refresh()
    override fun onStatus(status: String) = refresh()
    override fun onRenderersChanged() = refresh()

    // ---------------------------------------------------------------- Oberfläche

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(32))
        }

        root.addView(heading("Drone Tally", 22f))
        statusView = text("")
        root.addView(statusView)
        tallyView = text("", 18f, bold = true)
        root.addView(tallyView)

        startButton = Button(this).apply { setOnClickListener { toggleService() } }
        root.addView(startButton)

        // Server
        root.addView(heading("Tally-Arbiter-Server"))
        serverEdit = EditText(this).apply {
            hint = "tally.domain.de"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(prefs.server)
        }
        root.addView(serverEdit)

        val authRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        userEdit = EditText(this).apply {
            hint = "Benutzer (optional)"
            setSingleLine()
            setText(prefs.username)
        }
        passEdit = EditText(this).apply {
            hint = "Passwort (optional)"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.password)
        }
        authRow.addView(userEdit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        authRow.addView(passEdit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(authRow)

        // Gerät
        root.addView(heading("Gerät (Device in Tally Arbiter)"))
        val deviceRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        deviceSpinner = Spinner(this)
        deviceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val d = devices.getOrNull(position) ?: return
                prefs.deviceName = d.name
                prefs.deviceId = d.id
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        val loadButton = Button(this).apply {
            text = "Geräte laden"
            setOnClickListener { loadDevices() }
        }
        deviceRow.addView(deviceSpinner, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        deviceRow.addView(loadButton)
        root.addView(deviceRow)
        showDevices(emptyList())

        // Rahmen
        root.addView(heading("Rahmen"))
        thicknessLabel = text("")
        root.addView(thicknessLabel)
        val seek = SeekBar(this).apply {
            max = 36
            progress = (prefs.thicknessDp - 4).coerceIn(0, 36)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                    prefs.thicknessDp = value + 4
                    updateThicknessLabel()
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(seek)
        updateThicknessLabel()

        root.addView(CheckBox(this).apply {
            text = "Preview (grün) anzeigen"
            isChecked = prefs.showPreview
            setOnCheckedChangeListener { _, checked -> prefs.showPreview = checked }
        })
        root.addView(CheckBox(this).apply {
            text = "Verbindungsabbruch anzeigen (orange blinkend)"
            isChecked = prefs.showDisconnect
            setOnCheckedChangeListener { _, checked -> prefs.showDisconnect = checked }
        })
        root.addView(CheckBox(this).apply {
            text = "Automatisch starten (beim Öffnen der App und beim Einschalten der Fernsteuerung)"
            isChecked = prefs.autostart
            setOnCheckedChangeListener { _, checked -> prefs.autostart = checked }
        })

        // Freigaben
        root.addView(heading("Anzeige über DJI Fly"))
        permView = text("")
        root.addView(permView)
        root.addView(Button(this).apply {
            text = "Overlay-Freigabe öffnen"
            setOnClickListener {
                if (!OverlayPermission.openOverlaySettings(this@MainActivity)) {
                    toast("Einstellungsseite auf diesem Gerät nicht verfügbar – Bedienungshilfe oder adb nutzen")
                }
            }
        })
        root.addView(Button(this).apply {
            text = "Bedienungshilfen öffnen (Alternative)"
            setOnClickListener {
                if (!OverlayPermission.openAccessibilitySettings(this@MainActivity)) {
                    toast("Bedienungshilfen auf diesem Gerät nicht verfügbar – adb nutzen")
                }
            }
        })
        root.addView(Button(this).apply {
            text = "Testrahmen anzeigen (rot, dann grün)"
            setOnClickListener { showTestFrame() }
        })
        root.addView(text(
            "Falls beide Einstellungsseiten fehlen, per USB und adb freischalten:\n" +
                "adb shell appops set $packageName SYSTEM_ALERT_WINDOW allow\n\n" +
                "oder als Bedienungshilfe:\n" +
                "adb shell settings put secure enabled_accessibility_services " +
                "$packageName/.TallyAccessibilityService\n" +
                "adb shell settings put secure accessibility_enabled 1",
            12f
        ).apply { setTextIsSelectable(true) })

        return ScrollView(this).apply { addView(root) }
    }

    private fun refresh() {
        if (!::statusView.isInitialized) return
        val running = TallyBus.serviceRunning
        statusView.text = "Status: " + (if (running) TallyBus.status else "Gestoppt")

        val d = TallyBus.display
        if (running) {
            tallyView.text = if (d.visible) "■ ${d.label}" else d.label.ifEmpty { "Kein Tally" }
            tallyView.setTextColor(if (d.visible) d.color else 0xFF9E9E9E.toInt())
        } else {
            tallyView.text = ""
        }
        startButton.text = if (running) "Stopp" else "Start"

        val canDraw = OverlayPermission.canDraw(this)
        val a11y = TallyBus.accessibilityActive
        val mode = when {
            a11y -> "über Bedienungshilfe ✓"
            TallyBus.serviceRendererAttached -> "über Overlay ✓"
            running -> "⚠ keine – Freigabe fehlt"
            else -> "–"
        }
        permView.text = "Overlay-Freigabe: " + (if (canDraw) "erteilt" else "fehlt") +
            "\nBedienungshilfe: " + (if (a11y) "aktiv" else "aus") +
            "\nRahmen wird angezeigt: " + mode
    }

    private fun updateThicknessLabel() {
        thicknessLabel.text = "Rahmenbreite: ${prefs.thicknessDp} dp"
    }

    // ---------------------------------------------------------------- Aktionen

    private fun saveConnectionFields() {
        prefs.server = serverEdit.text.toString().trim()
        prefs.username = userEdit.text.toString().trim()
        prefs.password = passEdit.text.toString()
    }

    private fun toggleService() {
        if (TallyBus.serviceRunning) {
            TallyService.stop(this)
            return
        }
        saveConnectionFields()
        if (prefs.server.isEmpty()) {
            toast("Bitte Serveradresse eintragen")
            return
        }
        if (prefs.deviceId.isEmpty()) {
            toast("Kein Gerät gewählt – Tally Arbiter nimmt das erste Gerät")
        }
        TallyService.start(this)
    }

    private fun loadDevices(silent: Boolean = false) {
        if (!silent) saveConnectionFields()
        val server = TallyClient.normalizeServer(prefs.server)
        if (server.isEmpty()) {
            if (!silent) toast("Bitte Serveradresse eintragen")
            return
        }
        if (!silent) toast("Lade Geräte von $server …")
        TallyClient.fetchDevices(server, prefs.username, prefs.password) { list, error ->
            if (isFinishing) return@fetchDevices
            when {
                // beim automatischen Laden steht ein Fehler ohnehin im Status
                list == null -> if (!silent) toast(error ?: "Fehler beim Laden")
                list.isEmpty() -> toast("Keine Geräte in Tally Arbiter angelegt")
                else -> {
                    showDevices(list)
                    if (!silent) toast("${list.size} Geräte geladen")
                }
            }
        }
    }

    private fun showDevices(list: List<TallyClient.DeviceInfo>) {
        var shown = list
        if (shown.isEmpty() && prefs.deviceId.isNotEmpty()) {
            shown = listOf(TallyClient.DeviceInfo(prefs.deviceId, prefs.deviceName.ifEmpty { prefs.deviceId }))
        }
        devices = shown
        val names = if (shown.isEmpty()) listOf("– erst „Geräte laden“ –") else shown.map { it.name }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, names)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        deviceSpinner.adapter = adapter
        val idx = shown.indexOfFirst { it.id == prefs.deviceId }
        if (idx >= 0) deviceSpinner.setSelection(idx)
    }

    private fun showTestFrame() {
        val thickness = prefs.thicknessDp
        var temp: OverlayRenderer? = null
        if (!TallyBus.accessibilityActive && !TallyBus.serviceRendererAttached) {
            val r = OverlayRenderer(applicationContext, OverlayPermission.appOverlayType(), trusted = false)
            if (!r.attach()) {
                toast("Kein Rahmen möglich: Overlay-Freigabe erteilen oder Bedienungshilfe aktivieren")
                return
            }
            temp = r
        }
        TallyBus.showTest(TallyDisplay(true, TallyClient.COLOR_PROGRAM, false, thickness, "Test Program"), 3000)
        handler.postDelayed({
            TallyBus.showTest(TallyDisplay(true, TallyClient.COLOR_PREVIEW, false, thickness, "Test Preview"), 3000)
        }, 3000)
        handler.postDelayed({ temp?.detach() }, 6200)
    }

    // ---------------------------------------------------------------- Helfer

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun heading(s: String, size: Float = 16f): TextView = text(s, size, bold = true).apply {
        setPadding(0, dp(18), 0, dp(4))
    }

    private fun text(s: String, size: Float = 14f, bold: Boolean = false): TextView = TextView(this).apply {
        text = s
        textSize = size
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private companion object {
        const val NOTIFICATION_PERMISSION = "android.permission.POST_NOTIFICATIONS"
    }
}
