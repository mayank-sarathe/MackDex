package io.github.mackdex.privileged

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.mackdex.R

/**
 * Lets the pairing code be typed in a notification, so the Settings pairing dialog can stay open
 * on screen (on a phone it closes the moment another app comes to the front).
 */
class PairingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // A second reply while one is still being worked on must not start a second pairing with the same code.
        if (!busy.compareAndSet(false, true)) return
        val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.toString()?.trim().orEmpty()
        // Pairing, connecting and starting the helper take longer than the ~10 s a broadcast may hold
        // goAsync(), and Android kills the app with an ANR if it is held longer. The work runs on its own
        // thread instead; the "Pairing..." notification shows the progress and the result.
        Thread {
            try {
                if (code.length != 6) { show(context, context.getString(R.string.pair_need_both), true); return@Thread }
                show(context, context.getString(R.string.pair_working), false)
                val port = AdbPairing.discoverPort(context, AdbPairing.PAIRING_SERVICE, 5_000)
                if (port == null) { show(context, context.getString(R.string.pair_no_port), true); return@Thread }
                val message = try {
                    if (!AdbPairing.pair(context, port, code)) context.getString(R.string.pair_failed)
                    else if (AdbShell.connectNow(context)) {
                        io.github.mackdex.engine.Engine.ensureStarted(context)
                        AdbShell.forgetOldPairings(context)
                        context.getString(R.string.pair_connected)
                    }
                    else context.getString(R.string.pair_paired_not_connected)
                } catch (e: AdbPairing.WrongCode) { context.getString(R.string.pair_wrong_code) }
                  catch (e: Exception) { context.getString(R.string.pair_failed) + " (" + e.javaClass.simpleName + ")" }
                show(context, message, false)
            } catch (e: Exception) { show(context, context.getString(R.string.pair_failed) + " (" + e.javaClass.simpleName + ")", false) }
            finally { busy.set(false) }
        }.start()
    }

    companion object {
        private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
        private const val CHANNEL = "pairing"
        private const val ID = 7301
        const val KEY_CODE = "code"
        private const val ACTION = "io.github.mackdex.PAIR"

        /** Posts the notification with the code box. The user opens the Settings pairing dialog, then types here. */
        fun showPrompt(context: Context) = show(context, context.getString(R.string.pair_notification_text), true)

        private fun show(context: Context, text: String, withInput: Boolean) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.pair_title), NotificationManager.IMPORTANCE_HIGH))
            val builder = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_settings)
                .setContentTitle(context.getString(R.string.pair_title))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setOnlyAlertOnce(true)
            if (withInput) {
                val reply = PendingIntent.getBroadcast(
                    context, 0, Intent(ACTION).setClass(context, PairingReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                val input = RemoteInput.Builder(KEY_CODE).setLabel(context.getString(R.string.pair_code_hint)).build()
                builder.addAction(Notification.Action.Builder(null, context.getString(R.string.pair_enter_code), reply).addRemoteInput(input).build())
                builder.setOngoing(true)
            }
            nm.notify(ID, builder.build())
        }
    }
}
