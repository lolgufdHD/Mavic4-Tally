package de.dronetally

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Startet den Tally-Dienst automatisch, sobald die Fernsteuerung hochgefahren ist
 * (und nach einem App-Update), wenn Autostart an und ein Server eingetragen ist.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            -> autoStart(context, "Boot/Update")
        }
    }

    companion object {
        /** Startet den Dienst, falls gewünscht. Gibt true zurück, wenn gestartet. */
        fun autoStart(context: Context, reason: String): Boolean {
            val prefs = try {
                Prefs(context)
            } catch (e: Exception) {
                return false // z.B. vor dem Entsperren nach LOCKED_BOOT_COMPLETED
            }
            if (!prefs.autostart || !prefs.isConfigured || TallyBus.serviceRunning) return false
            return try {
                TallyService.start(context)
                Log.i("DroneTally", "Autostart ($reason)")
                true
            } catch (e: Exception) {
                // Android kann Hintergrundstarts in Einzelfällen ablehnen
                Log.w("DroneTally", "Autostart ($reason) abgelehnt: ${e.message}")
                false
            }
        }
    }
}
