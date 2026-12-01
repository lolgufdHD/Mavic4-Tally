package de.dronetally

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * Alternative zur Overlay-Freigabe: Als Bedienungshilfe darf die App einen Rahmen
 * über allen Apps zeichnen (TYPE_ACCESSIBILITY_OVERLAY). Sie liest dabei keine
 * Bildschirminhalte und reagiert auf keine Ereignisse.
 */
class TallyAccessibilityService : AccessibilityService() {

    private var renderer: OverlayRenderer? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        val r = OverlayRenderer(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, trusted = true)
        if (r.attach()) {
            renderer = r
            TallyBus.accessibilityActive = true
            TallyBus.renderersChanged()
        }
        // Bedienungshilfen startet Android beim Hochfahren selbst – zweiter Autostart-Weg
        BootReceiver.autoStart(this, "Bedienungshilfe")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        renderer?.detach()
        renderer = null
        if (TallyBus.accessibilityActive) {
            TallyBus.accessibilityActive = false
            TallyBus.renderersChanged()
        }
    }
}
