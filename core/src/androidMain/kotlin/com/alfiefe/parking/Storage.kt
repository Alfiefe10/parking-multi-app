package com.alfiefe.parking

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.alfiefe.parking.data.Backup
import com.alfiefe.parking.data.ParkingDatabase
import com.alfiefe.parking.data.Parkings
import kotlinx.coroutines.Dispatchers
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

/** La base de datos en Android. Una por proceso. */
class Storage(context: Context, photos: File) {
    private val database =
        Room.databaseBuilder<ParkingDatabase>(context, context.getDatabasePath("parking.db").absolutePath)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()

    val parkings = Parkings(database.dao())
    val backup = Backup(database.dao(), FileSystem.SYSTEM, photos.toOkioPath())
}
