package com.distractionmanager.manager.storage

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import java.io.File

@Database(
    entities = [
        DigestClockRecord::class,
        FocusRevisionRecord::class,
        InboxEntry::class,
        DigestAttemptRecord::class,
        DigestAliasClaim::class,
        DigestItemClaim::class,
    ],
    version = 3,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
internal abstract class ManagerDatabase : RoomDatabase() {
    abstract fun digestClockDao(): DigestClockDao

    abstract fun inboxDao(): InboxDao

    abstract fun digestClaimDao(): DigestClaimDao

    companion object {
        fun open(context: Context): ManagerDatabase {
            val databaseFile = File(context.noBackupFilesDir, "distraction-manager.db")
            return Room.databaseBuilder(context, ManagerDatabase::class.java, databaseFile.path).build()
        }
    }
}
