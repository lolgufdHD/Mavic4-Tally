package de.dronetally

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

/** Was der Rahmen gerade anzeigen soll. */
data class TallyDisplay(
    val visible: Boolean,
    val color: Int,
    val blink: Boolean,
    val thicknessDp: Int,
    val label: String,
) {
    companion object {
        fun hidden(label: String = "") = TallyDisplay(false, 0, false, 0, label)
    }
}

/**
 * Zentrale Drehscheibe im App-Prozess: Der TallyService schreibt hinein,
 * die Overlay-Renderer und die Einstellungsseite lesen.
 * Alle Benachrichtigungen laufen auf dem Main-Thread.
 */
object TallyBus {

    interface Listener {
        fun onDisplay(display: TallyDisplay) {}
        fun onFlash() {}
        fun onStatus(status: String) {}
        fun onRenderersChanged() {}
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()

    var display: TallyDisplay = TallyDisplay.hidden()
        private set
    var status: String = "Gestoppt"
        private set
    private var testDisplay: TallyDisplay? = null

    @Volatile var serviceRunning = false
    @Volatile var accessibilityActive = false
    @Volatile var serviceRendererAttached = false

    fun effectiveDisplay(): TallyDisplay = testDisplay ?: display

    fun add(listener: Listener) {
        listeners.add(listener)
    }

    fun remove(listener: Listener) {
        listeners.remove(listener)
    }

    fun setDisplay(d: TallyDisplay) = onMain {
        display = d
        notifyDisplay()
    }

    fun setStatus(s: String) = onMain {
        status = s
        for (l in listeners) l.onStatus(s)
    }

    fun flash() = onMain {
        for (l in listeners) l.onFlash()
    }

    /** Zeigt für [durationMs] eine Testanzeige, unabhängig vom echten Tally. */
    fun showTest(d: TallyDisplay, durationMs: Long) = onMain {
        testDisplay = d
        notifyDisplay()
        main.postDelayed({
            if (testDisplay === d) {
                testDisplay = null
                notifyDisplay()
            }
        }, durationMs)
    }

    fun renderersChanged() = onMain {
        for (l in listeners) l.onRenderersChanged()
    }

    private fun notifyDisplay() {
        val d = effectiveDisplay()
        for (l in listeners) l.onDisplay(d)
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}
