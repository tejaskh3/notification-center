package com.distractionmanager.manager

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.Closeable

internal fun Context.spikePreferences() = getSharedPreferences("spike", Context.MODE_PRIVATE)

internal const val MODE_KEY = "mode"

internal class SpikeStore(
    context: Context,
) : SQLiteOpenHelper(context, "spike-inbox.db", null, 1),
    Closeable {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE inbox (trial_id INTEGER NOT NULL, posted_at INTEGER NOT NULL, PRIMARY KEY (trial_id, posted_at))")
    }

    override fun onUpgrade(
        db: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int,
    ) {
        error("Unexpected spike schema version")
    }

    fun save(
        trial: SyntheticTrial,
        rollback: Boolean,
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values =
                ContentValues().apply {
                    put("trial_id", trial.id)
                    put("posted_at", trial.postedAt)
                }
            val rowId = db.insertWithOnConflict("inbox", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            check(rowId != -1L) { "Trial was not saved" }
            check(!rollback) { "Injected save rollback" }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun recentIds(): List<Long> =
        readableDatabase.rawQuery("SELECT trial_id FROM inbox ORDER BY posted_at DESC LIMIT 20", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getLong(0))
            }
        }
}
