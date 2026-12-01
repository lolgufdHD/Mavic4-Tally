package de.dronetally

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.WindowManager

/** Hilfen rund um die Freigabe "Über anderen Apps einblenden". */
object OverlayPermission {

    fun canDraw(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 23) Settings.canDrawOverlays(ctx) else true

    @Suppress("DEPRECATION")
    fun appOverlayType(): Int =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

    /**
     * Öffnet die Freigabe-Seite direkt per Intent – das klappt oft auch dann,
     * wenn der Menüpunkt in DJIs Einstellungen ausgeblendet ist.
     */
    fun openOverlaySettings(activity: Activity): Boolean {
        val pkg = Uri.parse("package:" + activity.packageName)
        val candidates = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= 23) {
            candidates.add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
            candidates.add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
        candidates.add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
        return startFirst(activity, candidates)
    }

    fun openAccessibilitySettings(activity: Activity): Boolean =
        startFirst(activity, listOf(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))

    private fun startFirst(activity: Activity, intents: List<Intent>): Boolean {
        for (intent in intents) {
            try {
                activity.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        return false
    }
}
