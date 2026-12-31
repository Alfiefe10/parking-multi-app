package com.alfiefe.parking.data

import com.alfiefe.parking.model.Car
import com.alfiefe.parking.model.CarLink
import com.alfiefe.parking.model.Meter
import com.alfiefe.parking.model.Parking
import com.alfiefe.parking.model.Place
import com.alfiefe.parking.model.Site
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

internal val json = Json { ignoreUnknownKeys = true }

private val linksSerializer = ListSerializer(CarLink.serializer())

internal fun CarRow.toModel() =
    Car(id, name, json.decodeFromString(linksSerializer, links), archived, createdAt, updatedAt)

internal fun Car.toRow() =
    CarRow(id, name, json.encodeToString(linksSerializer, links), archived, createdAt, updatedAt)

internal fun ParkingRow.toModel() = Parking(
    id = id,
    carId = carId,
    at = at,
    origin = origin,
    status = status,
    doubt = doubt,
    place = if (lat != null && lon != null) Place(lat, lon, accuracyM, placeAt ?: at) else null,
    address = address,
    level = level,
    note = note,
    photo = photo,
    meter = if (meterFrom != null && meterUntil != null) Meter(meterFrom, meterUntil) else null,
    leftAt = leftAt,
    updatedAt = updatedAt,
)

internal fun Parking.toRow() = ParkingRow(
    id = id,
    carId = carId,
    at = at,
    origin = origin,
    status = status,
    doubt = doubt,
    lat = place?.lat,
    lon = place?.lon,
    accuracyM = place?.accuracyM,
    placeAt = place?.at,
    address = address,
    level = level,
    note = note,
    photo = photo,
    meterFrom = meter?.from,
    meterUntil = meter?.until,
    leftAt = leftAt,
    updatedAt = updatedAt,
)

internal fun SiteRow.toModel() = Site(id, name, lat, lon, radiusM, updatedAt)

internal fun Site.toRow() = SiteRow(id, name, lat, lon, radiusM, updatedAt)
