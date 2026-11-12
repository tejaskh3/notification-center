package com.distractionmanager.manager.storage

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File

@Database(
    entities = [
        DigestClockRecord::class,
        FocusRevisionRecord::class,
        InboxEntry::class,
        VipRuleRecord::class,
        GroupRuleRecord::class,
        DigestAttemptRecord::class,
        DigestAliasClaim::class,
        DigestItemClaim::class,
        ConfirmedInboxRemoval::class,
        UsageWindowRecord::class,
        UsageHourCoverageRecord::class,
        UsageAppHourRecord::class,
        UsageCheckpointRecord::class,
        UsageCheckpointActivityRecord::class,
        UsageDeviceDayRecord::class,
        DailyNotificationCountRecord::class,
        NotificationCountCheckpointRecord::class,
    ],
    version = 19,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4, spec = RebuildInboxSearch::class),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
    ],
)
internal abstract class ManagerDatabase : RoomDatabase() {
    abstract fun digestClockDao(): DigestClockDao

    abstract fun inboxDao(): InboxDao

    abstract fun vipRuleDao(): VipRuleDao

    abstract fun groupRuleDao(): GroupRuleDao

    abstract fun digestClaimDao(): DigestClaimDao

    abstract fun usageDao(): UsageDao

    abstract fun notificationCountDao(): NotificationCountDao

    companion object {
        fun open(
            context: Context,
            databaseFile: File = File(context.noBackupFilesDir, "distraction-manager.db"),
        ): ManagerDatabase = Room.databaseBuilder(context, ManagerDatabase::class.java, databaseFile.path).configure().build()

        fun inMemory(context: Context): ManagerDatabase =
            Room.inMemoryDatabaseBuilder(context, ManagerDatabase::class.java).configure().build()

        private fun RoomDatabase.Builder<ManagerDatabase>.configure(): RoomDatabase.Builder<ManagerDatabase> =
            setDriver(BundledSQLiteDriver())
                .addMigrations(MigrateInboxSearchToFts5, MigrateInboxGenerationIdentity)
                .addCallback(InboxStorageCallback)
    }
}

private object InboxStorageCallback : RoomDatabase.Callback() {
    override fun onCreate(connection: SQLiteConnection) {
        connection.createInboxSearch()
        connection.createInboxGenerationIdentity()
    }
}

internal class RebuildInboxSearch : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL(REBUILD_SEARCH)
    }

    override fun onPostMigrate(connection: SQLiteConnection) {
        connection.execSQL(REBUILD_SEARCH)
    }

    private companion object {
        const val REBUILD_SEARCH = "INSERT INTO inbox_search(inbox_search) VALUES('rebuild')"
    }
}
