package de.dronetally

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Zeichnet den Tally-Rahmen als vier schmale Fenster an den Bildschirmrändern.
 * Die Fenster nehmen keine Eingaben an; Berührungen gehen an DJI Fly durch.
 *
 * @param trusted true für Bedienungshilfen-Overlays. Normale App-Overlays werden
 *  ab Android 12 auf max. 80 % Deckkraft begrenzt, sonst blockiert Android die
 *  Touch-Eingaben darunter.
 */
class OverlayRenderer(
    private val context: Context,
    private val windowType: Int,
    private val trusted: Boolean,
) : TallyBus.Listener {

    private companion object {
        const val TICK_MS = 100L
        const val FLASH_MS = 2400L
        const val FLAGS = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        const val TOP = 0
        const val BOTTOM = 1
        const val LEFT = 2
        const val RIGHT = 3
    }

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val views = ArrayList<View>()
    private val params = ArrayList<WindowManager.LayoutParams>()

    private var attached = false
    private var display: TallyDisplay = TallyDisplay.hidden()
    private var flashUntil = 0L

    private var layoutThickness = -1
    private var layoutWidth = -1
    private var layoutHeight = -1
    private var shownColor = 0
    private var shownVisible = false

    private val ticker = object : Runnable {
        override fun run() {
            render()
            if (attached) handler.postDelayed(this, TICK_MS)
        }
    }

    val isAttached: Boolean get() = attached

    fun attach(): Boolean {
        if (attached) return true
        val alpha = maxAlpha()
        val gravities = intArrayOf(
            Gravity.TOP or Gravity.LEFT,
            Gravity.BOTTOM or Gravity.LEFT,
            Gravity.TOP or Gravity.LEFT,
            Gravity.TOP or Gravity.RIGHT,
        )
        try {
            for (i in 0 until 4) {
                val v = View(context)
                v.visibility = View.INVISIBLE
                val lp = WindowManager.LayoutParams(1, 1, windowType, FLAGS, PixelFormat.TRANSLUCENT)
                lp.gravity = gravities[i]
                lp.alpha = alpha
                lp.title = "DroneTally"
                if (Build.VERSION.SDK_INT >= 28) {
                    lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                if (Build.VERSION.SDK_INT >= 30) {
                    lp.fitInsetsTypes = 0
                }
                wm.addView(v, lp)
                views.add(v)
                params.add(lp)
            }
        } catch (e: Exception) {
            detach()
            return false
        }
        attached = true
        layoutThickness = -1
        shownVisible = false
        display = TallyBus.effectiveDisplay()
        TallyBus.add(this)
        handler.post(ticker)
        return true
    }

    fun detach() {
        TallyBus.remove(this)
        handler.removeCallbacks(ticker)
        for (v in views) {
            try {
                wm.removeViewImmediate(v)
            } catch (_: Exception) {
            }
        }
        views.clear()
        params.clear()
        attached = false
    }

    override fun onDisplay(display: TallyDisplay) {
        this.display = display
        render()
    }

    override fun onFlash() {
        flashUntil = SystemClock.uptimeMillis() + FLASH_MS
        render()
    }

    private fun render() {
        if (!attached || views.size != 4) return
        val d = display
        val now = SystemClock.uptimeMillis()

        var visible = d.visible
        var color = d.color
        if (now < flashUntil) {
            // "Flash" aus Tally Arbiter: weiß blinken
            if ((now / 200) % 2 == 0L) {
                visible = true
                color = Color.WHITE
            }
        } else if (d.blink) {
            visible = d.visible && (now / 500) % 2 == 0L
        }

        val thicknessDp = if (d.thicknessDp > 0) d.thicknessDp else 12
        updateLayout(max(1, (thicknessDp * context.resources.displayMetrics.density).roundToInt()))

        if (visible != shownVisible || color != shownColor) {
            for (v in views) {
                v.setBackgroundColor(color)
                v.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            }
            shownVisible = visible
            shownColor = color
        }
    }

    /** Ränder so anordnen, dass sie sich in den Ecken nicht überlappen. */
    private fun updateLayout(t: Int) {
        val size = screenSize()
        val w = size.first
        val h = size.second
        if (t == layoutThickness && w == layoutWidth && h == layoutHeight) return
        layoutThickness = t
        layoutWidth = w
        layoutHeight = h

        params[TOP].apply { width = w; height = t; x = 0; y = 0 }
        params[BOTTOM].apply { width = w; height = t; x = 0; y = 0 }
        params[LEFT].apply { width = t; height = max(1, h - 2 * t); x = 0; y = t }
        params[RIGHT].apply { width = t; height = max(1, h - 2 * t); x = 0; y = t }
        for (i in 0 until 4) {
            try {
                wm.updateViewLayout(views[i], params[i])
            } catch (_: Exception) {
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            return Pair(b.width(), b.height())
        }
        val dm = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(dm)
        return Pair(dm.widthPixels, dm.heightPixels)
    }

    private fun maxAlpha(): Float {
        if (trusted || Build.VERSION.SDK_INT < 31) return 1f
        val im = context.getSystemService(Context.INPUT_SERVICE) as InputManager
        return min(0.8f, im.maximumObscuringOpacityForTouch)
    }
}
