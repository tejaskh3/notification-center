package com.distractionmanager.manager.storage

import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteStatement

internal suspend fun <T> ManagerDatabase.fixtureQuery(
    sql: String,
    read: (SQLiteStatement) -> T,
): T = useWriterConnection { it.usePrepared(sql, read) }

internal suspend fun ManagerDatabase.fixtureExec(
    sql: String,
    vararg arguments: Long,
) {
    fixtureQuery(sql) { statement ->
        arguments.forEachIndexed { index, value -> statement.bindLong(index + 1, value) }
        statement.step()
    }
}
