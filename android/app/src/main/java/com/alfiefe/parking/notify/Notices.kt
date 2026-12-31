package com.alfiefe.parking.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.alfiefe.parking.R
import com.alfiefe.parking.app
import com.alfiefe.parking.data.Saved
import com.alfiefe.parking.model.Doubt
import com.alfiefe.parking.model.Origin
import com.alfiefe.parking.ui.MainActivity
import com.alfiefe.parking.ui.clock
import com.alfiefe.parking.ui.mapIntent
import com.alfiefe.parking.ui.text
import com.alfiefe.parking.ui.where
import kotlinx.coroutines.launch

class Notices(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun createChannels() = manager.createNotificationChannels(
        listOf(
            NotificationChannel(SAVED, context.getString(R.string.channel_saved), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(MEASURING, context.getString(R.string.channel_measuring), NotificationManager.IMPORTANCE_MIN),
        ),
    )

    fun measuring(): Notification = NotificationCompat.Builder(context, MEASURING)
        .setSmallIcon(R.drawable.ic_stat_parking)
        .setContentTitle(context.getString(R.string.notice_measuring))
        .setOngoing(true)
        .build()

    /**
     * Mudo, y se puede descartar sin que se borre nada. En un sitio propio no
     * avisa, salvo que haya dudas.
     *
     * @param update cambia el aviso que ya está; si se ha descartado, no vuelve
     */
    fun saved(saved: Saved, update: Boolean = false) {
        val (car, parking, site) = saved
        if (site != null && parking.doubt == null) return
        if (update && manager.activeNotifications.none { it.tag == parking.id }) return

        val builder = NotificationCompat.Builder(context, SAVED)
            .setSmallIcon(R.drawable.ic_stat_parking)
            .setContentTitle(context.getString(R.string.notice_title, car.name, context.where(parking, site)))
            .setContentText(parking.doubt?.text(context) ?: context.getString(R.string.notice_saved_at, context.clock(parking.at)))
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    parking.id.hashCode(),
                    Intent(context, MainActivity::class.java).putExtra(MainActivity.CAR_ID, car.id),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .setAutoCancel(true)
            .setSilent(true)

        val mustAsk = parking.doubt in listOf(Doubt.BLUETOOTH_OFF, Doubt.MOVING, Doubt.SHORT_TRIP)
        if (mustAsk && parking.origin != Origin.MANUAL) {
            builder.addAction(0, context.getString(R.string.yes_here), action(CONFIRM, parking.id))
            builder.addAction(0, context.getString(R.string.not_parked), action(REJECT, parking.id))
        } else {
            val reply = RemoteInput.Builder(NOTE).setLabel(context.getString(R.string.notice_details)).build()
            builder.addAction(
                NotificationCompat.Action.Builder(0, context.getString(R.string.notice_details), action(NOTE, parking.id, mutable = true))
                    .addRemoteInput(reply)
                    .build(),
            )
            parking.place?.let { place ->
                val go = PendingIntent.getActivity(
                    context,
                    parking.id.hashCode(),
                    mapIntent(place, car.name),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(0, context.getString(R.string.go), go)
            }
        }
        manager.notify(parking.id, 0, builder.build())
    }

    fun cancel(parkingId: String) = manager.cancel(parkingId, 0)

    private fun action(name: String, parkingId: String, mutable: Boolean = false) = PendingIntent.getBroadcast(
        context,
        parkingId.hashCode(),
        Intent(context, NoticeReceiver::class.java).setAction(name).putExtra(PARKING_ID, parkingId),
        PendingIntent.FLAG_UPDATE_CURRENT or if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val PARKING_ID = "parking"
        const val CONFIRM = "confirmar"
        const val REJECT = "rechazar"
        const val NOTE = "nota"
        private const val SAVED = "guardados"
        private const val MEASURING = "midiendo"
    }
}

/** Los botones del aviso. */
class NoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.app
        val id = intent.getStringExtra(Notices.PARKING_ID) ?: return
        val pending = goAsync()
        app.scope.launch {
            try {
                val now = System.currentTimeMillis()
                when (intent.action) {
                    Notices.CONFIRM -> app.parkings.confirm(id, now)
                    Notices.REJECT -> app.parkings.reject(id, now)
                    Notices.NOTE -> RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notices.NOTE)
                        ?.let { app.parkings.setNote(id, it.toString(), now) }
                }
                app.log.add("Desde el aviso: ${intent.action}")
                app.notices.cancel(id)
            } finally {
                pending.finish()
            }
        }
    }
}
