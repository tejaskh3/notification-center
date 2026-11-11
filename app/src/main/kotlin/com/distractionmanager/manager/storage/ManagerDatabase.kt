package com.distractionmanager.manager.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import java.io.File

@Database(
    entities = [DigestClockRecord::class, FocusRevisionRecord::class],
    version = 1,
)
internal abstract class ManagerDatabase : RoomDatabase() {
    abstract fun digestClockDao(): DigestClockDao

    companion object {
        fun open(context: Context): ManagerDatabase {
            val databaseFile = File(context.noBackupFilesDir, "distraction-manager.db")
            return Room.databaseBuilder(context, ManagerDatabase::class.java, databaseFile.path).build()
        }
    }
}
