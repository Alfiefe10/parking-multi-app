package com.alfiefe.parking.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import com.alfiefe.parking.R
import com.alfiefe.parking.model.Doubt
import com.alfiefe.parking.model.Parking
import com.alfiefe.parking.model.ParkingStatus
import com.alfiefe.parking.model.Place
import com.alfiefe.parking.model.Site
import java.util.Locale
import kotlin.math.roundToInt

/** «En Casa», «C/ Mayor 12» o lo que se sepa. */
fun Context.where(parking: Parking, site: Site?): String = when {
    site != null -> getString(R.string.at_site, site.name)
    parking.address != null -> parking.address!!
    parking.status == ParkingStatus.PROVISIONAL -> getString(R.string.measuring)
    parking.place == null -> getString(R.string.without_place)
    else -> getString(R.string.unknown_street)
}

fun Doubt.text(context: Context) = context.getString(
    when (this) {
        Doubt.NO_SIGNAL -> R.string.doubt_no_signal
        Doubt.WEAK_SIGNAL -> R.string.doubt_weak_signal
        Doubt.BLUETOOTH_OFF -> R.string.doubt_bluetooth_off
        Doubt.MOVING -> R.string.doubt_moving
        Doubt.SHORT_TRIP -> R.string.doubt_short_trip
    },
)

fun Context.clock(at: Long): String = DateUtils.formatDateTime(this, at, DateUtils.FORMAT_SHOW_TIME)

/** «hace 3 h», «ayer, 20:14»… */
fun Context.whenParked(at: Long, now: Long): String = if (now - at < DateUtils.MINUTE_IN_MILLIS * 60 * 12) {
    DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
} else {
    DateUtils.getRelativeDateTimeString(this, at, DateUtils.DAY_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0).toString()
}

fun Context.distanceText(metres: Double): String = if (metres < 1000) {
    // De diez en diez: el GPS no da para más.
    getString(R.string.metres, (metres / 10).roundToInt() * 10)
} else {
    getString(R.string.kilometres, String.format(Locale.getDefault(), "%.1f", metres / 1000))
}

/** Abre el punto en la app de mapas que tenga el usuario. */
fun mapIntent(place: Place, label: String): Intent {
    val point = String.format(Locale.ROOT, "%.6f,%.6f", place.lat, place.lon)
    return Intent(Intent.ACTION_VIEW, Uri.parse("geo:$point?q=$point(${Uri.encode(label)})"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

fun Context.goTo(place: Place, label: String) {
    try {
        startActivity(mapIntent(place, label))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.no_maps_app, Toast.LENGTH_LONG).show()
    }
}

fun Context.send(place: Place, label: String) {
    val point = String.format(Locale.ROOT, "%.6f,%.6f", place.lat, place.lon)
    val text = "$label\nhttps://www.google.com/maps/search/?api=1&query=$point"
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(intent, null))
}
