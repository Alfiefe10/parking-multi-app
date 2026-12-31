package com.alfiefe.parking.rules

import com.alfiefe.parking.model.Place
import com.alfiefe.parking.model.Site
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val EARTH_RADIUS_M = 6_371_000.0

private fun Double.toRadians() = this * PI / 180

fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dLat = (lat2 - lat1).toRadians()
    val dLon = (lon2 - lon1).toRadians()
    val a = sin(dLat / 2).pow(2) +
        cos(lat1.toRadians()) * cos(lat2.toRadians()) * sin(dLon / 2).pow(2)
    return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceAtMost(1.0)))
}

fun Place.distanceTo(other: Place) = distanceM(lat, lon, other.lat, other.lon)

/** Rumbo en grados desde el norte, de 0 a 360. */
fun Place.bearingTo(other: Place): Double {
    val dLon = (other.lon - lon).toRadians()
    val y = sin(dLon) * cos(other.lat.toRadians())
    val x = cos(lat.toRadians()) * sin(other.lat.toRadians()) -
        sin(lat.toRadians()) * cos(other.lat.toRadians()) * cos(dLon)
    return (atan2(y, x) * 180 / PI + 360) % 360
}

/** El sitio propio que contiene la posición; si se solapan, el más cercano. */
fun List<Site>.containing(place: Place): Site? =
    map { it to distanceM(it.lat, it.lon, place.lat, place.lon) }
        .filter { (site, distance) -> distance <= site.radiusM }
        .minByOrNull { (_, distance) -> distance }
        ?.first
