package com.distractionmanager.manager.storage

import androidx.room.TransactionScope
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection

internal suspend fun <T> ManagerDatabase.writeTransaction(block: suspend TransactionScope<T>.() -> T): T =
    useWriterConnection { it.immediateTransaction(block) }
