package com.alfiefe.parking.data

import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.Transaction
import androidx.room3.Upsert
import com.alfiefe.parking.model.Doubt
import com.alfiefe.parking.model.LinkKind
import com.alfiefe.parking.model.Origin
import com.alfiefe.parking.model.ParkingStatus
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "car")
data class CarRow(
    @PrimaryKey val id: String,
    val name: String,
    /** Lista de [com.alfiefe.parking.model.CarLink] en JSON: son una o dos por coche. */
    val links: String,
    val archived: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "parking", indices = [Index("carId", "at")])
data class ParkingRow(
    @PrimaryKey val id: String,
    val carId: String,
    val at: Long,
    val origin: Origin,
    val status: ParkingStatus,
    val doubt: Doubt?,
    val lat: Double?,
    val lon: Double?,
    val accuracyM: Double?,
    val placeAt: Long?,
    val address: String?,
    val level: String?,
    val note: String?,
    val photo: String?,
    val meterFrom: Long?,
    val meterUntil: Long?,
    val leftAt: Long?,
    val updatedAt: Long,
)

@Entity(tableName = "site")
data class SiteRow(
    @PrimaryKey val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Int,
    val updatedAt: Long,
)

/** Última conexión vista de cada enlace. Es de este aparato: no va en la copia. */
@Entity(tableName = "connection", primaryKeys = ["carId", "kind", "linkKey"])
data class ConnectionRow(
    val carId: String,
    val kind: LinkKind,
    val linkKey: String,
    /** Inicio del viaje. Un corte breve no lo cambia. */
    val since: Long,
    /** null mientras sigue conectado. */
    val until: Long?,
)

@Dao
interface ParkingDao {
    @Query("SELECT * FROM car ORDER BY createdAt")
    fun watchCars(): Flow<List<CarRow>>

    @Query("SELECT * FROM car ORDER BY createdAt")
    suspend fun cars(): List<CarRow>

    @Query("SELECT * FROM parking WHERE carId = :carId AND status != 'CANCELLED' ORDER BY at DESC")
    fun watchHistory(carId: String): Flow<List<ParkingRow>>

    @Query(
        "SELECT * FROM parking AS p WHERE status != 'CANCELLED' AND at = " +
            "(SELECT MAX(at) FROM parking WHERE carId = p.carId AND status != 'CANCELLED')",
    )
    fun watchLatest(): Flow<List<ParkingRow>>

    @Query("SELECT * FROM parking ORDER BY at")
    suspend fun parkings(): List<ParkingRow>

    @Query("SELECT * FROM parking WHERE id = :id")
    suspend fun parking(id: String): ParkingRow?

    @Query("SELECT * FROM parking WHERE carId = :carId AND status != 'CANCELLED' AND at < :before ORDER BY at DESC LIMIT 1")
    suspend fun lastBefore(carId: String, before: Long): ParkingRow?

    @Query("SELECT * FROM parking WHERE status = 'PROVISIONAL' AND at < :before")
    suspend fun unfinished(before: Long): List<ParkingRow>

    @Query("SELECT COUNT(*) FROM parking WHERE carId = :carId AND status != 'CANCELLED'")
    suspend fun count(carId: String): Int

    @Query("SELECT * FROM site ORDER BY name")
    fun watchSites(): Flow<List<SiteRow>>

    @Query("SELECT * FROM site")
    suspend fun sites(): List<SiteRow>

    @Query("SELECT * FROM connection")
    fun watchConnections(): Flow<List<ConnectionRow>>

    @Query("SELECT * FROM connection WHERE carId = :carId")
    suspend fun connections(carId: String): List<ConnectionRow>

    @Upsert suspend fun saveCars(rows: List<CarRow>)
    @Upsert suspend fun saveParkings(rows: List<ParkingRow>)
    @Upsert suspend fun saveSites(rows: List<SiteRow>)
    @Upsert suspend fun saveConnection(row: ConnectionRow)

    @Query("DELETE FROM car WHERE id = :id") suspend fun deleteCar(id: String)
    @Query("DELETE FROM parking WHERE carId = :carId") suspend fun deleteParkings(carId: String)
    @Query("DELETE FROM connection WHERE carId = :carId") suspend fun deleteConnections(carId: String)
    @Query("DELETE FROM site WHERE id = :id") suspend fun deleteSite(id: String)

    @Transaction
    suspend fun deleteEverythingOf(carId: String) {
        deleteParkings(carId)
        deleteConnections(carId)
        deleteCar(carId)
    }

    @Transaction
    suspend fun merge(moved: List<ParkingRow>, into: CarRow, fromId: String) {
        saveParkings(moved)
        saveCars(listOf(into))
        deleteConnections(fromId)
        deleteCar(fromId)
    }

    @Transaction
    suspend fun restore(cars: List<CarRow>, parkings: List<ParkingRow>, sites: List<SiteRow>) {
        saveCars(cars)
        saveParkings(parkings)
        saveSites(sites)
    }
}

@Database(
    entities = [CarRow::class, ParkingRow::class, SiteRow::class, ConnectionRow::class],
    version = 1,
)
@ConstructedBy(ParkingDatabaseConstructor::class)
abstract class ParkingDatabase : RoomDatabase() {
    abstract fun dao(): ParkingDao
}

// La implementación de cada sistema la genera Room.
@Suppress("KotlinNoActualForExpect")
expect object ParkingDatabaseConstructor : RoomDatabaseConstructor<ParkingDatabase> {
    override fun initialize(): ParkingDatabase
}
